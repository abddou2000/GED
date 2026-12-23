package com.ipt.ged.document;

import com.ipt.ged.autorisation.AccessPredicate;
import com.ipt.ged.autorisation.CodePermission;
import com.ipt.ged.autorisation.Confidentialite;
import com.ipt.ged.autorisation.ConflitAutorisationException;
import com.ipt.ged.autorisation.ControleAcces;
import com.ipt.ged.autorisation.evenement.AccesDocumentModifie;
import com.ipt.ged.common.ActeurCourant;
import com.ipt.ged.workspace.archivage.ArchivageNoeuds;
import com.ipt.ged.cycledevie.conservation.CopiesConservation;
import com.ipt.ged.depot.IssueIndexation;
import com.ipt.ged.indexation.ValidationPlan;
import com.ipt.ged.common.Limites;
import com.ipt.ged.common.PageResponse;
import com.ipt.ged.common.Tri;
import com.ipt.ged.document.dto.DocumentRequest;
import com.ipt.ged.document.dto.DocumentResponse;
import com.ipt.ged.document.evenement.Acteur;
import com.ipt.ged.document.evenement.DocumentConsulte;
import com.ipt.ged.document.evenement.DocumentDepose;
import com.ipt.ged.document.evenement.DocumentRestaure;
import com.ipt.ged.document.evenement.DocumentSupprime;
import com.ipt.ged.document.evenement.DocumentTelecharge;
import com.ipt.ged.document.evenement.MetadonneesModifiees;
import com.ipt.ged.document.evenement.VerrouModifie;
import com.ipt.ged.document.evenement.VersionAjoutee;
import com.ipt.ged.document.evenement.VersionRestauree;
import com.ipt.ged.fichier.Refus;
import com.ipt.ged.fichier.StockageChiffre;
import com.ipt.ged.fichier.controle.ControleFichiers;
import com.ipt.ged.fichier.controle.FormatsReconnus;
import com.ipt.ged.fichier.controle.SourceFichier;
import com.ipt.ged.ocr.file.EnfilageOcr;
import com.ipt.ged.ocr.file.StatutOcr;
import com.ipt.ged.employe.Employe;
import com.ipt.ged.employe.EmployeRepository;
import com.ipt.ged.etiquette.Etiquette;
import com.ipt.ged.etiquette.EtiquetteRepository;
import com.ipt.ged.workflow.circuit.ServiceCircuits;
import com.ipt.ged.typedocument.TypeDocument;
import com.ipt.ged.typedocument.TypeDocumentRepository;
import com.ipt.ged.identite.Utilisateur;
import com.ipt.ged.identite.UtilisateurRepository;
import com.ipt.ged.workspace.WorkSpace;
import com.ipt.ged.workspace.WorkSpaceRepository;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Logique métier du dépôt de documents.
 *
 * <p>Dépôt et nouvelle version (§6.1.5, §12.11 temps 1) : contrôles de la
 * fiche, puis chaîne de contrôle du fichier — taille, type réel (Tika),
 * antivirus — puis écriture chiffrée (AES-256-GCM, DEK propre, empreinte
 * SHA-256), fiche, version et job OCR <b>dans une seule transaction</b>. Tout
 * ce qui peut refuser passe avant l'écriture ; si la transaction échoue après,
 * le fichier chiffré et sa clé sont détruits.
 *
 * <p>Chaque opération publie son événement de domaine
 * ({@code com.ipt.ged.document.evenement}), source du journal d'audit.
 *
 * <h2>Droits (lot E3)</h2>
 * <p>Chaque chemin passe par le point d'application unique : les listes et
 * leurs totaux sont filtrés À LA SOURCE ({@link AccessPredicate#documents}),
 * chaque lecture ou écriture unitaire par {@link ControleAcces} — 404 pour un
 * document hors périmètre, 403 pour une permission manquante sur un document
 * visible. Consulter pour la fiche et le téléchargement ; Déposer sur le nœud
 * du type pour un dépôt ; Modifier pour la fiche, le verrou et les versions ;
 * Déplacer (et Déposer sur la destination) pour un changement de type qui
 * change l'emplacement principal ; Supprimer pour la corbeille. Écritures
 * refusées (409) sur un document verrouillé ou archivé par {@link GardeEcriture}.
 *
 * <h2>Modèle (lot E7) et workflow (lot E8)</h2>
 * <p>Versions numérotées et courante unique par {@code ServiceVersions} ;
 * objet, date, métadonnées JSON et version du plan par
 * {@code ServiceModeleDocument} ; circuit de validation figé au dépôt par
 * {@link ServiceCircuits}. <b>Une seule publication d'événement par action</b> :
 * les événements de {@code document.evenement} (lot stockage) pour le dépôt,
 * les versions, le verrou et la fiche ; {@code EvenementModeleDocument} pour
 * le seul déplacement explicite.
 */
@Service
public class DocumentService {

    /** Colonnes sur lesquelles le tri est accepte ; toute autre valeur est ignoree. */
    private static final Set<String> TRIS = Set.of(
            "id", "name", "extension", "sizeKo", "createdAt", "expirationDate",
            "workspace.name", "typeDocument.typeDeDocument", "echeanceConservation",
            // Date du document (socle commun, §4.2.3) : « les tris portent
            // prioritairement sur ce champ » (ANO-F-006).
            "dateDocument");

    /** Colonnes numeriques ou temporelles : triees telles quelles. */
    private static final Set<String> TRIS_NUM = Set.of("id", "sizeKo", "createdAt", "expirationDate",
            "echeanceConservation", "dateDocument");

    /**
     * Tri par défaut des listes de documents : la date du document, la plus
     * récente d'abord (§12.7 « clé de tri prioritaire », P-21), puis
     * l'identifiant (ANO-E7-004).
     */
    static final String TRI_PAR_DEFAUT = "dateDocument";

    private final UploadDocumentRepository repo;
    private final TypeDocumentRepository typeRepo;
    private final ServiceCircuits circuits;
    private final EtiquetteRepository etiquetteRepo;
    private final EmployeRepository employeRepo;
    private final DocumentVersionRepository versionRepo;
    private final ControleFichiers controleFichiers;
    private final StockageChiffre stockage;
    private final EnfilageOcr ocr;
    private final ApplicationEventPublisher evenements;
    private final ArchivageNoeuds archivageNoeuds;
    private final CopiesConservation copies;
    private final AccessPredicate droits;
    private final ControleAcces controle;
    private final GardeEcriture garde;
    private final DocumentRattachementRepository rattachements;
    private final DocumentConfidentielDesigneRepository designes;
    private final UtilisateurRepository utilisateurs;
    private final WorkSpaceRepository noeuds;
    private final com.ipt.ged.document.modele.ServiceModeleDocument modele;
    private final com.ipt.ged.document.version.ServiceVersions versions;
    private final com.ipt.ged.depot.source.ResolutionOrigineDepot origines;
    private final com.ipt.ged.fichier.integrite.LectureControlee lectures;
    /** Archivage d'un document restauré sous un dossier archivé (ANO-E7-006), résolu à l'usage. */
    private final org.springframework.beans.factory.ObjectProvider<com.ipt.ged.cycledevie.ArchivageService> archivage;

    public DocumentService(UploadDocumentRepository repo, TypeDocumentRepository typeRepo,
                           ServiceCircuits circuits,
                           EtiquetteRepository etiquetteRepo, EmployeRepository employeRepo,
                           DocumentVersionRepository versionRepo, ControleFichiers controleFichiers,
                           StockageChiffre stockage, EnfilageOcr ocr, ApplicationEventPublisher evenements,
                           ArchivageNoeuds archivageNoeuds, CopiesConservation copies,
                           AccessPredicate droits, ControleAcces controle, GardeEcriture garde,
                           DocumentRattachementRepository rattachements,
                           DocumentConfidentielDesigneRepository designes, UtilisateurRepository utilisateurs,
                           WorkSpaceRepository noeuds,
                           com.ipt.ged.document.modele.ServiceModeleDocument modele,
                           com.ipt.ged.document.version.ServiceVersions versions,
                           com.ipt.ged.depot.source.ResolutionOrigineDepot origines,
                           com.ipt.ged.fichier.integrite.LectureControlee lectures,
                           org.springframework.beans.factory.ObjectProvider<com.ipt.ged.cycledevie.ArchivageService>
                                   archivage) {
        this.archivage = archivage;
        this.repo = repo;
        this.typeRepo = typeRepo;
        this.circuits = circuits;
        this.modele = modele;
        this.versions = versions;
        this.etiquetteRepo = etiquetteRepo;
        this.employeRepo = employeRepo;
        this.versionRepo = versionRepo;
        this.controleFichiers = controleFichiers;
        this.stockage = stockage;
        this.ocr = ocr;
        this.evenements = evenements;
        this.archivageNoeuds = archivageNoeuds;
        this.copies = copies;
        this.droits = droits;
        this.controle = controle;
        this.garde = garde;
        this.rattachements = rattachements;
        this.designes = designes;
        this.utilisateurs = utilisateurs;
        this.noeuds = noeuds;
        this.origines = origines;
        this.lectures = lectures;
    }

    private static Authentication appelant() {
        return SecurityContextHolder.getContext().getAuthentication();
    }

    /**
     * Documents vivants visibles de l'appelant. Filtre par dossier : le document
     * figure dans chacun de ses emplacements (principal ou rattachement, §12.4).
     */
    @Transactional(readOnly = true)
    public PageResponse<DocumentResponse> list(int page, int size, String search, UUID workspaceId,
                                               String sortBy, String sortDir) {
        return list(new FiltresListe(workspaceId, false, null, null, null, null, false),
                page, size, search, sortBy, sortDir);
    }

    /** Même liste, restreinte par les {@link FiltresListe filtres} de l'écran Documents. */
    @Transactional(readOnly = true)
    public PageResponse<DocumentResponse> list(FiltresListe f, int page, int size, String search,
                                               String sortBy, String sortDir) {
        Pageable pageable = departage(Tri.pageable(page, size, sortBy, sortDir, TRIS, TRIS_NUM, TRI_PAR_DEFAUT));
        Specification<UploadDocument> spec = criteres(false, search)
                .and(droits.documents(appelant(), CodePermission.CONSULTER));
        if (f.noeudId() != null) spec = spec.and(f.sousDossiers() ? sousLeNoeud(f.noeudId()) : dansLeNoeud(f.noeudId()));
        if (f.typeDocumentId() != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("typeDocument").get("id"), f.typeDocumentId()));
        }
        if (f.du() != null) spec = spec.and((r, q, cb) -> cb.greaterThanOrEqualTo(r.get("dateDocument"), f.du()));
        if (f.au() != null) spec = spec.and((r, q, cb) -> cb.lessThanOrEqualTo(r.get("dateDocument"), f.au()));
        if (f.deposantUtilisateurId() != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("deposantUtilisateurId"), f.deposantUtilisateurId()));
        }
        if (f.echeanceDepassee()) {
            java.time.LocalDate jour = com.ipt.ged.document.conservation.Echeances.aujourdhui();
            spec = spec.and((r, q, cb) -> cb.lessThanOrEqualTo(r.get("echeanceConservation"), jour));
        }
        return pageDe(repo.findAll(spec, pageable));
    }

    @Transactional(readOnly = true)
    public PageResponse<DocumentResponse> trashed(int page, int size, String search,
                                                  String sortBy, String sortDir) {
        Pageable pageable = departage(Tri.pageable(page, size, sortBy, sortDir, TRIS, TRIS_NUM, TRI_PAR_DEFAUT));
        Specification<UploadDocument> spec = criteres(true, search)
                .and(droits.documents(appelant(), CodePermission.CONSULTER));
        return pageDe(repo.findAll(spec, pageable));
    }

    /**
     * Départage par identifiant : plusieurs documents partagent souvent la même
     * date (du document, d'expiration…). Sans second critère, PostgreSQL rend les
     * ex-aequo dans un ordre quelconque, et un document pouvait paraître sur deux
     * pages ou sur aucune.
     */
    private static Pageable departage(Pageable p) {
        if (p.getSort().getOrderFor("id") != null) return p;
        return org.springframework.data.domain.PageRequest.of(p.getPageNumber(), p.getPageSize(),
                p.getSort().and(org.springframework.data.domain.Sort.by(
                        org.springframework.data.domain.Sort.Direction.DESC, "id")));
    }

    private static Specification<UploadDocument> criteres(boolean supprimes, String search) {
        String motif = "%" + (search == null ? "" : search).toLowerCase() + "%";
        return (r, q, cb) -> cb.and(cb.equal(r.get("supprime"), supprimes), cb.like(cb.lower(r.get("name")), motif));
    }

    private static Specification<UploadDocument> dansLeNoeud(UUID noeudId) {
        return (r, q, cb) -> {
            Subquery<Integer> sq = q.subquery(Integer.class);
            Root<DocumentRattachement> rr = sq.from(DocumentRattachement.class);
            sq.select(cb.literal(1)).where(cb.equal(rr.get("document"), r), cb.equal(rr.get("noeud").get("id"), noeudId));
            return cb.or(cb.equal(r.get("workspace").get("id"), noeudId), cb.exists(sq));
        };
    }

    /**
     * Documents d'un dossier et de tous ses sous-dossiers (emplacement principal
     * ou rattachement), par préfixe du chemin matérialisé. Dossier inconnu : aucun
     * document. Les droits sont appliqués à part : un sous-dossier hors du
     * périmètre de l'appelant n'apporte rien.
     */
    private Specification<UploadDocument> sousLeNoeud(UUID noeudId) {
        String prefixe = noeuds.findById(noeudId).map(WorkSpace::getChemin).orElse(null);
        if (prefixe == null) return (r, q, cb) -> cb.disjunction();
        return (r, q, cb) -> {
            Subquery<Integer> sq = q.subquery(Integer.class);
            Root<DocumentRattachement> rr = sq.from(DocumentRattachement.class);
            sq.select(cb.literal(1)).where(cb.equal(rr.get("document"), r),
                    cb.like(rr.get("noeud").get("chemin"), prefixe + "%"));
            return cb.or(cb.like(r.get("workspace").get("chemin"), prefixe + "%"), cb.exists(sq));
        };
    }

    /**
     * Page de liste : emplacement affiché (§12.4, le principal s'il est
     * accessible à l'appelant, sinon son premier rattachement accessible) et
     * état OCR des versions courantes, en une requête (pas une par ligne).
     */
    public PageResponse<DocumentResponse> pageDe(Page<UploadDocument> page) {
        Set<UUID> accessibles = droits.noeudsAccessibles(appelant(), CodePermission.CONSULTER);
        Map<UUID, WorkSpace> affiche = new HashMap<>();
        for (UploadDocument d : page.getContent()) {
            if (d.getWorkspace() == null || accessibles.contains(d.getWorkspace().getId())) continue;
            rattachements.findByDocumentIdOrderByCreeLeAsc(d.getId()).stream()
                    .map(DocumentRattachement::getNoeud)
                    .filter(n -> accessibles.contains(n.getId()))
                    .findFirst().ifPresent(n -> affiche.put(d.getId(), n));
        }
        Map<UUID, UUID> courantes = new LinkedHashMap<>();
        page.getContent().forEach(d -> courante(d).ifPresent(v -> courantes.put(d.getId(), v.getId())));
        Map<UUID, StatutOcr> statuts = ocr.statuts(List.copyOf(courantes.values()));
        return PageResponse.of(page, d -> {
            UUID v = courantes.get(d.getId());
            StatutOcr st = v != null ? statuts.get(v) : null;
            return DocumentResponse.from(d, affiche.getOrDefault(d.getId(), d.getWorkspace()), null, null,
                    st != null ? st.name() : null);
        });
    }

    @Transactional(readOnly = true)
    public DocumentResponse get(UUID id) {
        controle.exigerLectureDocument(id);
        UploadDocument d = load(id);
        // Consultation de la fiche tracée après le contrôle d'accès (ANO-E4-001).
        evenements.publishEvent(new DocumentConsulte(id, versionCouranteId(d), Acteur.courant(), Instant.now()));
        return fiche(d, null);
    }

    /**
     * Fiche relue par le serveur pour sa propre réponse (après une écriture,
     * ou le dépôt en deux temps) : ce n'est pas une consultation, rien n'est tracé.
     */
    @Transactional(readOnly = true)
    public DocumentResponse relire(UUID id) {
        controle.exigerLectureDocument(id);
        return fiche(load(id), null);
    }

    /**
     * Fiche complète : permissions de l'appelant, emplacements complémentaires
     * visibles, état OCR de la version courante.
     *
     * @param statutConnu statut que l'appelant vient de fixer (évite de relire la file).
     */
    private DocumentResponse fiche(UploadDocument d, StatutOcr statutConnu) {
        Set<CodePermission> perms = droits.permissionsSurDocument(appelant(), d.getId());
        Set<UUID> visibles = droits.noeudsVisibles(appelant()).keySet();
        List<DocumentResponse.Ref> autres = rattachements.findByDocumentIdOrderByCreeLeAsc(d.getId()).stream()
                .map(DocumentRattachement::getNoeud)
                .filter(n -> visibles.contains(n.getId()))
                .map(n -> new DocumentResponse.Ref(n.getId(), n.getName()))
                .toList();
        return DocumentResponse.from(d, d.getWorkspace(), perms.stream().map(Enum::name).sorted().toList(), autres,
                statutOcr(d, statutConnu));
    }

    /** Réponse d'une écriture : fiche complète si l'appelant voit encore le document. */
    private DocumentResponse reponse(UploadDocument d) {
        return reponse(d, null);
    }

    private DocumentResponse reponse(UploadDocument d, StatutOcr statutConnu) {
        return controle.documentLisible(d.getId()) ? fiche(d, statutConnu)
                : DocumentResponse.from(d, statutOcr(d, statutConnu));
    }

    private String statutOcr(UploadDocument d, StatutOcr statutConnu) {
        StatutOcr st = statutConnu;
        if (st == null) {
            Optional<DocumentVersion> v = courante(d);
            if (v.isPresent()) st = ocr.statuts(List.of(v.get().getId())).get(v.get().getId());
        }
        return st != null ? st.name() : null;
    }

    /** Dépose un document : valide le fichier contre le type, le stocke, crée la fiche. */
    @Transactional
    public DocumentResponse upload(MultipartFile file, String name, UUID typeDocumentId,
                                   String expirationDate, UUID createdById, List<UUID> etiquetteIds) {
        return upload(file, name, typeDocumentId, expirationDate, createdById, etiquetteIds, null);
    }

    /**
     * Temps 1 du dépôt en deux temps (§12.11) : les métadonnées du plan, s'il y
     * en a, sont validées puis écrites au temps 2 par {@code DepotService}.
     */
    @Transactional
    public DocumentResponse upload(MultipartFile file, String name, UUID typeDocumentId,
                                   String expirationDate, UUID createdById, List<UUID> etiquetteIds,
                                   Confidentialite confidentialite) {
        return upload(file, name, typeDocumentId, expirationDate, createdById, etiquetteIds, confidentialite,
                null, null, null);
    }

    /**
     * @param confidentialite niveau choisi au dépôt ; absent = défaut du type (§12.3)
     * @param metadonnees     métadonnées JSON du plan (clé = code ou identifiant d'index), validées
     *                        contre la version en vigueur AVANT toute écriture (§12.7) ; {@code null}
     *                        pour le dépôt en deux temps, où elles passent par {@code MetadonneesDepot}
     *                        (une seule validation, jamais les deux)
     * @param objet           objet du document (socle commun)
     * @param dateDocument    date du document ; date de dépôt si absente
     */
    @Transactional
    public DocumentResponse upload(MultipartFile file, String name, UUID typeDocumentId,
                                   String expirationDate, UUID createdById, List<UUID> etiquetteIds,
                                   Confidentialite confidentialite, Map<String, ?> metadonnees,
                                   String objet, String dateDocument) {
        return upload(file, name, typeDocumentId, expirationDate, createdById, etiquetteIds, confidentialite,
                metadonnees, objet, dateDocument, null);
    }

    /**
     * @param emplacementId dossier où ranger le document. Type rattaché à un dossier : absent =
     *                      ce dossier ; sinon un dossier de son périmètre (le dossier du type et ses
     *                      sous-dossiers) ou du même espace d'échange (D12, ANO-F-016), 422
     *                      {@code EMPLACEMENT_HORS_ESPACE_ECHANGE} ailleurs. Type valable pour tous
     *                      les dossiers : obligatoire (422 {@code EMPLACEMENT_OBLIGATOIRE}), tout
     *                      dossier admis. Déposer est exigé sur ce dossier.
     */
    @Transactional
    public DocumentResponse upload(MultipartFile file, String name, UUID typeDocumentId,
                                   String expirationDate, UUID createdById, List<UUID> etiquetteIds,
                                   Confidentialite confidentialite, Map<String, ?> metadonnees,
                                   String objet, String dateDocument, UUID emplacementId) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Le fichier est obligatoire");
        }
        TypeDocument type = typeRepo.findById(typeDocumentId)
                .orElseThrow(() -> new EntityNotFoundException("Type de document introuvable : " + typeDocumentId));
        // Déposer s'exerce sur l'emplacement principal : le dossier du type, ou
        // le dossier choisi par le déposant dans le périmètre du type (évolution
        // du 14/12/2026 ; espace d'échange, D12).
        WorkSpace ws = emplacementDuDepot(type, emplacementId);
        controle.exigerSurNoeud(CodePermission.DEPOSER, ws.getId());
        ContraintesDepot.validerTypeVivant(type);
        refuserSiDossierArchive(ws);

        String original = file.getOriginalFilename() != null ? file.getOriginalFilename() : "document";
        String ext = extractExtension(original);

        /* TOUT ce qui peut échouer est vérifié AVANT d'écrire le fichier : le
           stockage n'est pas transactionnel. Les contrôles de la fiche d'abord,
           puis la chaîne de contrôle du fichier (taille, type réel, antivirus),
           qui n'écrit qu'en dernier. La compensation n'est qu'un filet. */
        String nomDocument = name != null && !name.isBlank() ? name.trim() : stripExtension(original);
        Limites.controler(nomDocument, "nom du document");
        LocalDate expiration = date(expirationDate, "date d'expiration");
        LocalDate dateDuDocument = date(dateDocument, "date du document");
        UploadDocument doc = new UploadDocument(nomDocument);
        // Version du plan en vigueur, objet, date et métadonnées JSON validées
        // AVANT l'écriture du fichier (§12.7).
        modele.appliquerAuDepot(doc, type, metadonnees, objet, dateDuDocument);

        ControleFichiers.Depot depot = deposerFichier(type, file);

        doc.setWorkspace(ws);
        doc.setTypeDocument(type);
        // Issue provisoire du temps 1 (§12.11) : seul le temps 2, dans sa propre
        // transaction, peut la faire passer à INDEXE ; son échec la laisse ici.
        doc.setStatutIndexation(ValidationPlan.aUnPlan(type) ? IssueIndexation.A_INDEXER : IssueIndexation.SANS_PLAN);
        doc.setFileName(original);
        doc.setExtension(ext);
        doc.setSizeKo(depot.stockage().tailleOctets() / 1024);
        doc.setExpirationDate(expiration);
        // Source et déposant enregistrés au temps 1 (T-040, §12.11).
        var origine = origines.courante();
        doc.setCanalDepot(origine.canal());
        doc.setApplicationId(origine.applicationId());
        doc.setDeposantUtilisateurId(origine.deposantUtilisateurId());
        doc.setDepotDelegue(origine.delegue());
        doc.setConfidentialite(confidentialite != null ? confidentialite
                : type.getConfidentialiteDefaut() != null ? type.getConfidentialiteDefaut() : Confidentialite.PUBLIC);
        if (createdById != null) {
            employeRepo.findById(createdById).ifPresent(doc::setCreatedBy);
        }
        appliquerEtiquettes(doc, etiquetteIds);
        UploadDocument saved = repo.save(doc);
        if (saved.getConfidentialite() == Confidentialite.CONFIDENTIEL) {
            designerDeposant(saved);
        }
        // Version initiale : sans elle, l'historique commencerait au deuxieme
        // depot et le fichier d'origine n'y figurerait jamais.
        // Numéro 1, auteur, courante (§12.8) ; reportée dans la collection en
        // mémoire pour que la réponse du dépôt la montre.
        DocumentVersion initiale = versions.verser(saved, version(saved, original, ext, depot, "Version initiale"));
        // Circuit de validation (§12.8) : la règle applicable (type, sinon nœud
        // le plus proche) est figée dans la transaction du dépôt.
        circuits.ouvrirAuDepot(saved);
        StatutOcr statut = enfilerOcr(saved, initiale).orElse(null);
        evenements.publishEvent(new DocumentDepose(saved.getId(), initiale.getId(), Acteur.courant(), Instant.now(),
                saved.getName(), type.getId(), ws.getId(), original, initiale.getCleFichierId(),
                initiale.getEmpreinte(), initiale.getTypeMime(), depot.stockage().tailleOctets(),
                statut != null ? statut.name() : null));
        return fiche(saved, statut);
    }

    /**
     * Modifie la fiche : nom, type, date d'expiration, etiquettes, archivage.
     * Le fichier n'est pas touche ici — le remplacer passe par une version.
     */
    @Transactional
    public DocumentResponse update(UUID id, DocumentRequest req) {
        controle.exigerSurDocument(CodePermission.MODIFIER, id);
        UploadDocument d = loadPourEcriture(id);
        garde.exigerModifiable(id);
        // Une seule trace pour toute la modification de la fiche : l'instantané
        // avant / après couvre nom, type, emplacement, objet, date, métadonnées.
        Map<String, Object> avant = instantane(d);
        if (req.name() != null && !req.name().isBlank()) {
            modele.renommer(d, req.name());
        }
        if (req.objet() != null) d.setObjet(com.ipt.ged.document.modele.ServiceModeleDocument.objetValide(req.objet()));
        if (req.dateDocument() != null) {
            LocalDate dd = date(req.dateDocument(), "date du document");
            if (dd != null) d.setDateDocument(dd);
        }
        boolean typeChange = req.typeDocumentId() != null && !req.typeDocumentId().equals(d.getTypeDocument().getId());
        if (req.metadonnees() != null && !typeChange) {
            modele.modifierMetadonnees(d, req.metadonnees());
        }
        if (typeChange) {
            TypeDocument type = typeRepo.findById(req.typeDocumentId())
                    .orElseThrow(() -> new EntityNotFoundException("Type de document introuvable : " + req.typeDocumentId()));
            ContraintesDepot.validerTypeVivant(type);
            refuserSiDossierArchive(type.getWorkspace());
            // Le document reste où il est si le nouveau type vaut pour tous les
            // dossiers ou s'il est déjà dans le dossier du type ou un de ses
            // sous-dossiers (évolution du 14/12/2026). Sinon, comme avant, il
            // rejoint le dossier du type.
            WorkSpace destination = com.ipt.ged.typedocument.PerimetreRangement
                    .destinationAuChangementDeType(type, d.getWorkspace());
            if (destination != null) {
                // Changer de type change l'emplacement principal : c'est un
                // déplacement (§12.5), Déplacer sur le document et Déposer sur
                // la destination. Les rattachements complémentaires restent.
                controle.exigerSurDocument(CodePermission.DEPLACER, id);
                controle.exigerSurNoeud(CodePermission.DEPOSER, destination.getId());
                modele.deplacer(d, destination);
            }
            // Métadonnées revalidées contre le plan du nouveau type.
            modele.changerType(d, type, req.metadonnees());
        }
        if (req.confidentialite() != null && req.confidentialite() != d.getConfidentialite()) {
            changerConfidentialite(d, req.confidentialite());
        }
        d.setExpirationDate(date(req.expirationDate(), "date d'expiration"));
        if (req.active() != null && req.active() != d.isActive()) {
            // Un document soumis à validation n'est rendu utilisable que par
            // son circuit (§12.8) : la fiche ne court-circuite pas le workflow.
            circuits.exigerHorsCircuit(id);
            d.setActive(req.active());
        }
        appliquerEtiquettes(d, req.etiquetteIds());
        UploadDocument saved = repo.save(d);
        publierModifications(saved, avant, instantane(saved));
        return reponse(saved);
    }

    @Transactional
    public DocumentResponse setVerrou(UUID id, boolean verrouille) {
        return setVerrou(id, verrouille, null);
    }

    /**
     * Pose ou lève le verrou (§12.8) : réservé à l'Administrateur (rôle de
     * portée globale), avec auteur, date et motif ; un seul événement
     * {@link VerrouModifie}. 404 hors périmètre, 409 sur un document archivé.
     */
    @Transactional
    public DocumentResponse setVerrou(UUID id, boolean verrouille, String motif) {
        controle.exigerLectureDocument(id);
        if (!controle.droits().rolesGlobaux().contains(com.ipt.ged.identite.Role.ADMINISTRATEUR)) {
            throw new com.ipt.ged.autorisation.PermissionRefuseeException(
                    "Le verrou d'un document est posé et levé par l'Administrateur.");
        }
        UploadDocument d = loadPourEcriture(id);
        refuserSiArchive(d, "verrouillage");
        boolean avant = d.isVerrouille();
        if (avant == verrouille) return reponse(d);
        String m = motif == null || motif.isBlank() ? null : motif.trim();
        if (m != null && m.length() > 500) throw new IllegalArgumentException("Motif limité à 500 caractères.");
        if (verrouille) d.verrouiller(ActeurCourant.utilisateurId(), m);
        else d.deverrouiller();
        UploadDocument saved = repo.save(d);
        evenements.publishEvent(new VerrouModifie(saved.getId(), versionCouranteId(saved), Acteur.courant(),
                Instant.now(), avant, verrouille, m));
        return reponse(saved);
    }

    /**
     * Déplace le document dans un autre dossier (§12.5) : Déplacer sur le
     * document, Déposer sur la destination ; refus si verrouillé, archivé, ou
     * destination archivée (Q7) ; audité avec origine et destination. Un
     * document engagé dans un circuit de validation reste déplaçable.
     *
     * <p><b>Espace d'échange</b> (D12, ANO-F-016) : entre deux dossiers d'un
     * même espace d'échange, ranger les documents relève du partage simple ;
     * Déposer sur le document (membre habilité de l'espace) remplace Déplacer.
     * Hors de ce cas, espaces métier compris, rien ne change.
     */
    @Transactional
    public DocumentResponse deplacer(UUID id, UUID destinationId) {
        WorkSpace cible = destinationId == null ? null : noeuds.findById(destinationId).orElse(null);
        boolean rangementEchange = cible != null && repo.findById(id)
                .map(doc -> memeEspaceEchange(doc.getWorkspace(), cible)).orElse(false);
        controle.exigerSurDocument(rangementEchange ? CodePermission.DEPOSER : CodePermission.DEPLACER, id);
        UploadDocument d = loadPourEcriture(id);
        garde.exigerModifiable(id);
        controle.exigerSurNoeud(CodePermission.DEPOSER, destinationId);
        WorkSpace destination = noeuds.findById(destinationId)
                .orElseThrow(() -> new EntityNotFoundException("Espace de travail introuvable : " + destinationId));
        if (destination.isSupprime()) {
            throw new IllegalArgumentException("Espace de travail en corbeille : déplacement impossible.");
        }
        refuserSiDossierArchive(destination);
        WorkSpace origine = d.getWorkspace();
        if (origine.getId().equals(destination.getId())) return reponse(d);
        modele.deplacer(d, destination);
        UploadDocument maj = repo.save(d);
        evenements.publishEvent(com.ipt.ged.document.modele.EvenementModeleDocument.succes(
                com.ipt.ged.document.modele.EvenementModeleDocument.DOCUMENT_DEPLACE, id,
                Map.of("noeudId", origine.getId(), "noeud", origine.getName()),
                Map.of("noeudId", destination.getId(), "noeud", destination.getName()), null,
                ActeurCourant.utilisateurId()));
        return reponse(maj);
    }

    /**
     * Depose une nouvelle version : le fichier precedent reste consultable.
     *
     * <p>Le document est verrouillé en base <b>avant</b> toute lecture des
     * versions. Deux dépôts simultanés lisaient auparavant la même « version
     * principale », la démotaient chacun puis promouvaient la leur : le document
     * finissait avec deux drapeaux à {@code true}, et toute lecture ultérieure
     * — y compris la simple consultation de la fiche — tombait en 500 sans
     * aucun moyen de réparation par l'API. Le verrou sérialise les deux
     * requêtes : la seconde reprend l'état laissé par la première.
     */
    @Transactional
    public DocumentResponse ajouterVersion(UUID id, MultipartFile file, String observation) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Le fichier est obligatoire");
        }
        controle.exigerSurDocument(CodePermission.MODIFIER, id);
        UploadDocument d = loadPourEcriture(id);
        refuserSiEnCorbeille(d, "nouvelle version");
        garde.exigerModifiable(id);
        TypeDocument type = d.getTypeDocument();
        String original = file.getOriginalFilename() != null ? file.getOriginalFilename() : "document";
        String ext = extractExtension(original);
        UUID precedente = versionCouranteId(d);

        ControleFichiers.Depot depot = deposerFichier(type, file);

        // D9 : numéro suivant, auteur, courante ; l'ancienne reste dans
        // l'historique en lecture seule (reportée en tête de la collection).
        DocumentVersion nouvelle = versions.verser(d, version(d, original, ext, depot, observation));

        // La fiche pointe toujours vers la version courante : sans cette mise a
        // jour, le telechargement servirait encore l'ancien fichier.
        d.setFileName(original);
        d.setExtension(ext);
        d.setSizeKo(depot.stockage().tailleOctets() / 1024);
        UploadDocument saved = repo.save(d);
        StatutOcr statut = enfilerOcr(saved, nouvelle).orElse(null);
        evenements.publishEvent(new VersionAjoutee(saved.getId(), nouvelle.getId(), Acteur.courant(), Instant.now(),
                precedente, original, observation, nouvelle.getCleFichierId(), nouvelle.getEmpreinte(),
                nouvelle.getTypeMime(), depot.stockage().tailleOctets(), statut != null ? statut.name() : null));
        return reponse(saved, statut);
    }

    /**
     * Rend une version anterieure courante. Elle repart à l'OCR : l'index plein
     * texte porte sur la version courante (§4.4).
     */
    @Transactional
    public DocumentResponse restaurerVersion(UUID documentId, UUID versionId) {
        controle.exigerSurDocument(CodePermission.MODIFIER, documentId);
        UploadDocument d = loadPourEcriture(documentId);
        refuserSiEnCorbeille(d, "restauration de version");
        garde.exigerModifiable(documentId);
        UUID precedente = versionCouranteId(d);
        // Q6 : désignation d'une version antérieure, sans effacer les intermédiaires.
        DocumentVersion cible = versions.designerCourante(d, versionId);
        d.setFileName(cible.getFileName());
        d.setExtension(cible.getExtension());
        d.setSizeKo(cible.getSizeKo());
        UploadDocument saved = repo.save(d);
        StatutOcr statut = Objects.equals(precedente, cible.getId()) ? null : enfilerOcr(saved, cible).orElse(null);
        evenements.publishEvent(new VersionRestauree(saved.getId(), cible.getId(), Acteur.courant(), Instant.now(),
                precedente, statut != null ? statut.name() : null));
        return reponse(saved, statut);
    }

    private void appliquerEtiquettes(UploadDocument d, List<UUID> ids) {
        if (ids == null) return;
        List<Etiquette> tags = ids.isEmpty() ? List.of() : etiquetteRepo.findAllById(ids);
        d.getEtiquettes().clear();
        d.getEtiquettes().addAll(tags);
    }

    /**
     * Ouvre le fichier de la version courante, déchiffré en flux, pour le
     * téléchargement. L'appelant ferme le flux.
     */
    @Transactional(readOnly = true)
    public FichierTelecharge telecharger(UUID id) {
        return telecharger(id, false);
    }

    /**
     * Pour un document archivé, la copie de conservation PDF/A est servie par
     * défaut (§6.1.4) ; {@code original} force l'original.
     */
    @Transactional(readOnly = true)
    public FichierTelecharge telecharger(UUID id, boolean original) {
        controle.exigerLectureDocument(id);
        UploadDocument d = load(id);
        DocumentVersion v = courante(d)
                .orElseThrow(() -> Refus.introuvable("aucune version pour le document " + id));
        if (v.getCleFichierId() == null) {
            // Version de l'ancien stockage en clair, pas encore reprise.
            throw Refus.introuvable("version " + v.getId() + " non reprise dans le stockage chiffré");
        }
        if (d.estArchive() && !original) {
            Optional<CopiesConservation.CopieValide> copie = copies.valide(v.getId());
            if (copie.isPresent()) {
                // Premier segment authentifié avant la réponse (ANO-E5-002).
                InputStream flux = lectures.ouvrir(copie.get().cleFichierId(), "copie de conservation du document " + id);
                evenements.publishEvent(new DocumentTelecharge(d.getId(), v.getId(), Acteur.courant(), Instant.now(),
                        "copie de conservation PDF/A de " + v.getFileName()));
                return new FichierTelecharge(d.getName() + ".pdf", copie.get().tailleOctets(), flux);
            }
        }
        InputStream flux = lectures.ouvrir(v.getCleFichierId(), "téléchargement du document " + id);
        String nom = d.getName() + (d.getExtension() != null && !d.getExtension().isBlank() ? "." + d.getExtension() : "");
        evenements.publishEvent(new DocumentTelecharge(d.getId(), v.getId(), Acteur.courant(), Instant.now(),
                v.getFileName()));
        return new FichierTelecharge(nom, v.getTailleOctets() != null ? v.getTailleOctets() : -1, flux);
    }

    /**
     * Téléchargement d'une version donnée du document (contrat d'API §5.3.1,
     * {@code GET /documents/{id}/contenu?version=}) ; sans version, la version
     * courante ({@link #telecharger(UUID, boolean)}). Une version d'un autre
     * document est « introuvable » (P5).
     */
    @Transactional(readOnly = true)
    public FichierTelecharge telechargerVersion(UUID id, UUID versionId) {
        if (versionId == null) return telecharger(id, false);
        controle.exigerLectureDocument(id);
        UploadDocument d = load(id);
        DocumentVersion v = d.getVersions().stream().filter(x -> versionId.equals(x.getId())).findFirst()
                .orElseThrow(() -> Refus.introuvable("version " + versionId));
        if (v.getCleFichierId() == null) {
            throw Refus.introuvable("version " + v.getId() + " non reprise dans le stockage chiffré");
        }
        // Toute version est téléchargeable (§12.8) : même lecture contrôlée que la courante.
        InputStream flux = lectures.ouvrir(v.getCleFichierId(), "téléchargement de la version " + v.getId());
        evenements.publishEvent(new DocumentTelecharge(d.getId(), v.getId(), Acteur.courant(), Instant.now(),
                v.getFileName()));
        return new FichierTelecharge(v.getFileName(), v.getTailleOctets() != null ? v.getTailleOctets() : -1, flux);
    }

    /** Fichier prêt à servir ; {@code taille} en octets, -1 si inconnue. */
    public record FichierTelecharge(String nom, long taille, InputStream flux) {
    }

    /**
     * Suppression depuis l'emplacement principal (§12.4) : le document entier
     * passe en corbeille et disparaît de TOUS ses emplacements. Refusée pour un
     * document archivé (§12.6).
     */
    @Transactional
    public void softDelete(UUID id) {
        controle.exigerSurDocument(CodePermission.SUPPRIMER, id);
        UploadDocument d = load(id);
        if (d.isSupprime()) return;
        refuserSiArchive(d, "suppression");
        garde.exigerModifiable(id);
        d.mettreEnCorbeille(ActeurCourant.employeId());
        publierSuppression(d);
    }

    /**
     * Restauration depuis la corbeille. Un document mis à la corbeille avant
     * l'archivage de son dossier (l'archivage ne prend que les documents
     * vivants) revient <b>archivé</b> si son emplacement principal l'est
     * désormais (ANO-E7-006, comme un dossier enfant restauré) : même
     * traitement qu'à l'archivage du dossier (empreinte vérifiée, copie de
     * conservation, archiviste du dossier), dans la transaction de la
     * restauration. S'il ne peut pas être archivé, rien n'est restauré (409).
     */
    @Transactional
    public void restore(UUID id) {
        controle.exigerSurDocument(CodePermission.SUPPRIMER, id);
        UploadDocument d = load(id);
        if (!d.isSupprime()) return;
        d.restaurer();
        publierRestauration(d);
        archiverSiDossierArchive(d);
    }

    /** ANO-E7-006 : un document ne revient jamais actif sous un dossier archivé. */
    private void archiverSiDossierArchive(UploadDocument d) {
        WorkSpace ws = d.getWorkspace();
        repo.flush();
        if (ws == null || d.estArchive()
                || archivageNoeuds.statut(ws.getId()) != com.ipt.ged.common.StatutConservation.ARCHIVE) {
            return;
        }
        com.ipt.ged.cycledevie.ArchivageService service = archivage.getObject();
        com.ipt.ged.cycledevie.ArchivageService.Preparation p = service.preparer(d.getId());
        if (p.refus() != null) {
            throw new com.ipt.ged.cycledevie.ErreurCycleDeVie(org.springframework.http.HttpStatus.CONFLICT,
                    com.ipt.ged.cycledevie.ErreurCycleDeVie.DOSSIER_ARCHIVE,
                    "Dossier archivé « " + ws.getName() + " » : le document ne peut pas y revenir archivé ("
                            + p.refus().motif() + ") ; restauration annulée.");
        }
        UUID archiviste = archivisteDuDossier(ws.getId());
        com.ipt.ged.cycledevie.ArchivageService.Resultat r;
        try {
            r = service.appliquer(p, Acteur.courant(), archiviste, null);
        } catch (RuntimeException e) {
            service.abandonner(p);
            throw e;
        }
        if (r.issue() != com.ipt.ged.cycledevie.ArchivageService.Issue.ARCHIVE
                && r.issue() != com.ipt.ged.cycledevie.ArchivageService.Issue.ANOMALIE) {
            service.abandonner(p);
            throw new com.ipt.ged.cycledevie.ErreurCycleDeVie(org.springframework.http.HttpStatus.CONFLICT,
                    com.ipt.ged.cycledevie.ErreurCycleDeVie.DOSSIER_ARCHIVE,
                    "Dossier archivé « " + ws.getName() + " » : archivage du document restauré impossible ("
                            + r.motif() + ") ; restauration annulée.");
        }
    }

    /** Archiviste du dossier (drapeau posé sur toute la sous-arborescence, même auteur). */
    private UUID archivisteDuDossier(UUID noeudId) {
        return noeuds.findById(noeudId).map(WorkSpace::getArchivePar).orElse(null);
    }

    /** Tout ou rien : un seul document refusé (404 / 403 / 409) et rien n'est supprimé. */
    @Transactional
    public void multipleDelete(List<UUID> ids) {
        List<UploadDocument> cibles = repo.findByIdInAndSupprimeFalse(ids);
        cibles.forEach(d -> controle.exigerSurDocument(CodePermission.SUPPRIMER, d.getId()));
        cibles.forEach(d -> refuserSiArchive(d, "suppression"));
        cibles.forEach(d -> garde.exigerModifiable(d.getId()));
        cibles.forEach(d -> {
            d.mettreEnCorbeille(ActeurCourant.employeId());
            publierSuppression(d);
        });
    }

    @Transactional
    public void multipleRestore(List<UUID> ids) {
        List<UploadDocument> cibles = repo.findByIdInAndSupprimeTrue(ids);
        cibles.forEach(d -> controle.exigerSurDocument(CodePermission.SUPPRIMER, d.getId()));
        cibles.forEach(d -> {
            d.restaurer();
            publierRestauration(d);
            archiverSiDossierArchive(d);
        });
    }

    private void publierSuppression(UploadDocument d) {
        evenements.publishEvent(new DocumentSupprime(d.getId(), versionCouranteId(d), Acteur.courant(),
                Instant.now(), d.getName()));
    }

    private void publierRestauration(UploadDocument d) {
        evenements.publishEvent(new DocumentRestaure(d.getId(), versionCouranteId(d), Acteur.courant(),
                Instant.now(), d.getName()));
    }

    /* ---------- rattachements (§12.4) ---------- */

    /** Emplacements complémentaires visibles de l'appelant. */
    @Transactional(readOnly = true)
    public List<DocumentResponse.Ref> rattachements(UUID documentId) {
        controle.exigerLectureDocument(documentId);
        return fiche(load(documentId), null).rattachements();
    }

    /**
     * Rattache le document à un nœud supplémentaire : écriture sur l'origine
     * (Modifier sur le document) et sur la destination (Déposer sur le nœud).
     * Aucun fichier n'est copié ; le rattachement au nœud principal est refusé.
     */
    @Transactional
    public DocumentResponse rattacher(UUID documentId, UUID noeudId) {
        controle.exigerSurDocument(CodePermission.MODIFIER, documentId);
        UploadDocument d = loadPourEcriture(documentId);
        // Document verrouillé ou archivé : aucun nouvel emplacement (ANO-E7-002).
        garde.exigerModifiable(documentId);
        controle.exigerSurNoeud(CodePermission.DEPOSER, noeudId);
        WorkSpace noeud = noeuds.findById(noeudId)
                .orElseThrow(() -> new EntityNotFoundException("Espace de travail introuvable : " + noeudId));
        if (noeud.isSupprime()) {
            throw new IllegalArgumentException("Espace de travail en corbeille : rattachement impossible.");
        }
        refuserSiDossierArchive(noeud);
        if (d.getWorkspace().getId().equals(noeudId)) {
            throw new IllegalArgumentException("Le document est déjà rangé dans cet espace (emplacement principal).");
        }
        if (rattachements.existsByDocumentIdAndNoeudId(documentId, noeudId)) {
            throw new com.ipt.ged.autorisation.ConflitAutorisationException("Le document est déjà rattaché à cet espace.");
        }
        rattachements.save(new DocumentRattachement(d, noeud, ActeurCourant.utilisateurId()));
        publierAcces(AccesDocumentModifie.RATTACHEMENT_AJOUTE, documentId, noeudId, null, null);
        return fiche(d, null);
    }

    /**
     * Suppression depuis un rattachement (§12.4) : seule la ligne de
     * rattachement disparaît, sans effet sur le document ni sur ses autres
     * emplacements.
     */
    @Transactional
    public void detacher(UUID documentId, UUID noeudId) {
        controle.exigerSurDocument(CodePermission.MODIFIER, documentId);
        loadPourEcriture(documentId);
        garde.exigerModifiable(documentId);
        DocumentRattachement r = rattachements.findByDocumentIdAndNoeudId(documentId, noeudId)
                .orElseThrow(() -> new EntityNotFoundException("Rattachement introuvable"));
        controle.exigerSurNoeud(CodePermission.DEPOSER, noeudId);
        rattachements.delete(r);
        publierAcces(AccesDocumentModifie.RATTACHEMENT_RETIRE, documentId, noeudId, null, null);
    }

    /* ---------- confidentialité (§12.3) ---------- */

    /** Personnes désignées d'un document (visible des personnes qui voient le document). */
    @Transactional(readOnly = true)
    public List<DocumentResponse.Ref> designes(UUID documentId) {
        controle.exigerLectureDocument(documentId);
        List<UUID> ids = designes.findByDocumentIdOrderByCreeLeAsc(documentId).stream()
                .map(DocumentConfidentielDesigne::getUtilisateurId).toList();
        Map<UUID, Utilisateur> parId = new HashMap<>();
        utilisateurs.findAllById(ids).forEach(u -> parId.put(u.getId(), u));
        List<DocumentResponse.Ref> l = new ArrayList<>();
        for (UUID id : ids) {
            Utilisateur u = parId.get(id);
            if (u != null) l.add(new DocumentResponse.Ref(id, u.getEmploye().getFullName()));
        }
        return l;
    }

    /**
     * Désigne une personne : l'Administrateur ou toute personne qui voit le
     * document. Effet immédiat, audité.
     */
    @Transactional
    public List<DocumentResponse.Ref> designer(UUID documentId, UUID utilisateurId) {
        controle.exigerLectureDocument(documentId);
        loadPourEcriture(documentId);
        garde.exigerModifiable(documentId);
        if (!utilisateurs.existsById(utilisateurId)) {
            throw new EntityNotFoundException("Identité introuvable : " + utilisateurId);
        }
        if (!designes.existsByDocumentIdAndUtilisateurId(documentId, utilisateurId)) {
            designes.save(new DocumentConfidentielDesigne(documentId, utilisateurId, ActeurCourant.utilisateurId()));
            publierAcces(AccesDocumentModifie.DESIGNATION_AJOUTEE, documentId, utilisateurId, null, null);
        }
        return designes(documentId);
    }

    /** Retire une désignation : effet immédiat (la décision relit la table à chaque accès). */
    @Transactional
    public void retirerDesignation(UUID documentId, UUID utilisateurId) {
        controle.exigerLectureDocument(documentId);
        loadPourEcriture(documentId);
        garde.exigerModifiable(documentId);
        DocumentConfidentielDesigne x = designes.findByDocumentIdAndUtilisateurId(documentId, utilisateurId)
                .orElseThrow(() -> new EntityNotFoundException("Désignation introuvable"));
        designes.delete(x);
        publierAcces(AccesDocumentModifie.DESIGNATION_RETIREE, documentId, utilisateurId, null, null);
    }

    /**
     * Change le niveau (Modifier, déjà vérifié). Passer en CONFIDENTIEL désigne
     * le déposant s'il ne l'est pas : faute de quoi il perdrait l'accès à son
     * propre dépôt (§12.3).
     */
    private void changerConfidentialite(UploadDocument d, Confidentialite niveau) {
        Confidentialite avant = d.getConfidentialite();
        d.setConfidentialite(niveau);
        if (niveau == Confidentialite.CONFIDENTIEL) designerDeposant(d);
        publierAcces(AccesDocumentModifie.CONFIDENTIALITE_MODIFIEE, d.getId(), null, avant.name(), niveau.name());
    }

    /** Le déposant d'un document confidentiel est désigné par défaut (§12.3). */
    private void designerDeposant(UploadDocument d) {
        if (d.getCreatedBy() == null) return;
        utilisateurs.findByEmployeId(d.getCreatedBy().getId()).ifPresent(u -> {
            if (!designes.existsByDocumentIdAndUtilisateurId(d.getId(), u.getId())) {
                designes.save(new DocumentConfidentielDesigne(d.getId(), u.getId(), ActeurCourant.utilisateurId()));
                publierAcces(AccesDocumentModifie.DESIGNATION_AJOUTEE, d.getId(), u.getId(), null, null);
            }
        });
    }

    private void publierAcces(String type, UUID documentId, UUID cible, String avant, String apres) {
        evenements.publishEvent(new AccesDocumentModifie(type, documentId, cible, avant, apres,
                ActeurCourant.utilisateurId(), Instant.now()));
    }

    /* ---------- privé ---------- */

    private UploadDocument load(UUID id) {
        return repo.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Document introuvable : " + id));
    }

    /** Chargement verrouillé, pour toute opération qui écrit sur le document. */
    private UploadDocument loadPourEcriture(UUID id) {
        UploadDocument d = repo.findByIdPourEcriture(id)
                .orElseThrow(() -> new EntityNotFoundException("Document introuvable : " + id));
        refuserSiEnCorbeille(d, "modification");
        return d;
    }

    /**
     * Règle de la corbeille : <b>la fiche reste lisible, toute écriture est
     * refusée</b>.
     *
     * <p>Fermer aussi la lecture rendrait la corbeille inutilisable : l'écran
     * « éléments supprimés » liste ces documents et doit pouvoir les décrire
     * avant qu'on décide de les restaurer ou de les purger. En revanche rien
     * n'y est modifiable — renommer, verrouiller, verser une version ou signer
     * un document que l'utilisateur croit supprimé produit une trace que
     * personne ne relira.
     */
    private static void refuserSiEnCorbeille(UploadDocument d, String operation) {
        if (d.isSupprime()) {
            throw new IllegalArgumentException("Document en corbeille : " + operation
                    + " impossible. Restaurez-le d'abord.");
        }
    }

    /**
     * Document archivé (§12.6) : lecture seule totale pour tous les rôles —
     * fiche, index, versions, verrou, suppression. Seul le désarchivage y fait
     * exception. Doublé en base pour les versions (déclencheur).
     */
    static void refuserSiArchive(UploadDocument d, String operation) {
        if (d.estArchive()) {
            // Même code et même format que GardeEcriture (lot modèle).
            throw new ConflitAutorisationException(GardeEcriture.DOCUMENT_ARCHIVE,
                    "Document archivé : " + operation + " impossible (lecture seule). Désarchivez-le d'abord.");
        }
    }

    /** Dossier archivé (D10) : aucun dépôt ni rangement (revue client, question Q7). */
    /**
     * Emplacement principal d'un dépôt : le dossier du type, ou un dossier du
     * même espace d'échange (D12, ANO-F-016). Dans un espace métier, le
     * document va toujours dans le dossier de son type.
     */
    private WorkSpace emplacementDuDepot(TypeDocument type, UUID emplacementId) {
        WorkSpace duType = type.getWorkspace();
        if (emplacementId == null) {
            if (duType == null) {
                throw new com.ipt.ged.common.erreur.RegleMetierException(EMPLACEMENT_OBLIGATOIRE,
                        "Le type « " + type.getTypeDeDocument() + " » vaut pour tous les dossiers : "
                                + "choisissez le dossier où ranger le document.");
            }
            return duType;
        }
        if (duType != null && emplacementId.equals(duType.getId())) return duType;
        WorkSpace cible = noeuds.findById(emplacementId)
                .orElseThrow(() -> new EntityNotFoundException("Dossier introuvable : " + emplacementId));
        // Droits d'abord : un dossier hors périmètre reste introuvable (404).
        controle.exigerSurNoeud(CodePermission.DEPOSER, cible.getId());
        if (cible.isSupprime()) {
            throw new IllegalArgumentException("Dossier en corbeille : dépôt impossible.");
        }
        if (!com.ipt.ged.typedocument.PerimetreRangement.admet(type, cible)) {
            // Code inchangé pour les applications déjà branchées sur l'API.
            throw new com.ipt.ged.common.erreur.RegleMetierException(EMPLACEMENT_HORS_ESPACE_ECHANGE,
                    "Ce dossier est hors du périmètre du type : le document va dans le dossier du type, l'un de "
                            + "ses sous-dossiers ou un dossier du même espace d'échange.");
        }
        return cible;
    }

    /** Code du refus d'un emplacement de dépôt hors du périmètre du type (nom historique, D12). */
    public static final String EMPLACEMENT_HORS_ESPACE_ECHANGE = "EMPLACEMENT_HORS_ESPACE_ECHANGE";

    /** Code du refus d'un dépôt sans dossier pour un type valable pour tous les dossiers. */
    public static final String EMPLACEMENT_OBLIGATOIRE = "EMPLACEMENT_OBLIGATOIRE";

    /**
     * Deux nœuds du même espace d'échange (D12) : même espace racine, d'usage
     * ECHANGE. L'usage d'un dossier est celui de son espace ; il est lu sur
     * l'espace, dont la valeur en mémoire est toujours exacte.
     */
    static boolean memeEspaceEchange(WorkSpace a, WorkSpace b) {
        return com.ipt.ged.typedocument.PerimetreRangement.memeEspaceEchange(a, b);
    }

    private void refuserSiDossierArchive(WorkSpace ws) {
        if (ws == null) return;
        // Le contrat lit la base : ce que la transaction a créé doit y être.
        repo.flush();
        if (archivageNoeuds.statut(ws.getId()) == com.ipt.ged.common.StatutConservation.ARCHIVE) {
            throw new com.ipt.ged.cycledevie.ErreurCycleDeVie(org.springframework.http.HttpStatus.CONFLICT,
                    com.ipt.ged.cycledevie.ErreurCycleDeVie.DOSSIER_ARCHIVE,
                    "Dossier archivé « " + ws.getName() + " » : aucun dépôt n'y est accepté.");
        }
    }

    /**
     * Analyse une date ISO en refusant proprement ce qui n'en est pas une.
     *
     * <p>{@code LocalDate.parse} lève une {@code DateTimeParseException}, qui
     * n'est pas une {@code IllegalArgumentException} : elle traversait le
     * gestionnaire d'erreurs et sortait en 500 pour une simple faute de saisie.
     */
    private static LocalDate date(String valeur, String champ) {
        if (valeur == null || valeur.isBlank()) return null;
        try {
            return LocalDate.parse(valeur.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Le champ « " + champ
                    + " » attend une date au format AAAA-MM-JJ (reçu : « " + valeur.trim() + " »).");
        }
    }

    /**
     * Chaîne de contrôle et écriture chiffrée du fichier (§6.1.5) : taille et
     * formats du type documentaire, type réel, antivirus en échec fermé, puis
     * écriture. Refus : 413, 415, 422 {@code FICHIER_INFECTE}, 503.
     */
    private ControleFichiers.Depot deposerFichier(TypeDocument type, MultipartFile file) {
        ControleFichiers.Depot depot = controleFichiers.deposer(SourceFichier.de(file),
                controleFichiers.regles(type.getTailleMaxMo(), type.formatsAutorises()));
        detruireSiTransactionAnnulee(depot.stockage().id());
        return depot;
    }

    private static DocumentVersion version(UploadDocument doc, String nomFichier, String ext,
                                           ControleFichiers.Depot depot, String observation) {
        DocumentVersion v = new DocumentVersion(doc, nomFichier, ext, depot.stockage().tailleOctets() / 1024,
                observation, true);
        v.setCleFichierId(depot.stockage().id());
        v.setEmpreinte(depot.stockage().empreinte());
        v.setTypeMime(depot.typeMime());
        v.setTailleOctets(depot.stockage().tailleOctets());
        return v;
    }

    private Optional<StatutOcr> enfilerOcr(UploadDocument d, DocumentVersion v) {
        if (!ocr.actif()) return Optional.empty();
        // ZIP, photos, vidéos : rangés tels quels, sans lecture du contenu (remarque MMED du 23/12/2026).
        if (d.getTypeDocument() != null && FormatsReconnus.rangesTelsQuels(d.getTypeDocument().formatsAutorises())) {
            return Optional.empty();
        }
        // Le job est écrit en JDBC, avec clés étrangères vers la fiche et la
        // version : elles doivent être en base (même transaction) avant lui.
        versionRepo.flush();
        return ocr.enfiler(d.getId(), v.getId(), v.getCleFichierId(), v.getTypeMime(),
                d.getTypeDocument() != null ? d.getTypeDocument().getCode() : null);
    }

    /** Version courante : la principale, sinon la plus récente (état hérité abîmé toléré). */
    private static Optional<DocumentVersion> courante(UploadDocument d) {
        try {
            List<DocumentVersion> versions = d.getVersions();
            return versions.stream().filter(DocumentVersion::isPrincipale).findFirst()
                    .or(() -> versions.stream().max(Comparator.comparing(DocumentVersion::getId)));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private static UUID versionCouranteId(UploadDocument d) {
        return courante(d).map(DocumentVersion::getId).orElse(null);
    }

    /** Champs de la fiche suivis par l'audit, en valeurs simples. */
    private static Map<String, Object> instantane(UploadDocument d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nom", d.getName());
        m.put("typeDocumentId", d.getTypeDocument() != null ? d.getTypeDocument().getId() : null);
        m.put("workspaceId", d.getWorkspace() != null ? d.getWorkspace().getId() : null);
        m.put("dateExpiration", d.getExpirationDate() != null ? d.getExpirationDate().toString() : null);
        m.put("actif", d.isActive());
        m.put("etiquetteIds", d.getEtiquettes().stream().map(Etiquette::getId).sorted().toList());
        // Socle commun et métadonnées du plan (lot E7).
        m.put("objet", d.getObjet());
        m.put("dateDocument", d.getDateDocument() != null ? d.getDateDocument().toString() : null);
        m.put("metadonnees", new java.util.TreeMap<>(d.getMetadonnees()));
        return m;
    }

    private void publierModifications(UploadDocument d, Map<String, Object> avant, Map<String, Object> apres) {
        Map<String, Object> av = new LinkedHashMap<>();
        Map<String, Object> ap = new LinkedHashMap<>();
        avant.forEach((cle, valeur) -> {
            if (!Objects.equals(valeur, apres.get(cle))) {
                av.put(cle, valeur);
                ap.put(cle, apres.get(cle));
            }
        });
        if (av.keySet().equals(Set.of("nom"))) {
            // Renommage seul : tracé sous son propre code (§12.5, P-20).
            evenements.publishEvent(com.ipt.ged.document.modele.EvenementModeleDocument.succes(
                    com.ipt.ged.document.modele.EvenementModeleDocument.DOCUMENT_RENOMME, d.getId(), av, ap, null,
                    ActeurCourant.utilisateurId()));
        } else if (!av.isEmpty()) {
            evenements.publishEvent(new MetadonneesModifiees(d.getId(), versionCouranteId(d), Acteur.courant(),
                    Instant.now(), av, ap));
        }
    }

    /**
     * Détruit le fichier chiffré et sa clé si la transaction en cours est
     * annulée : le stockage n'est pas transactionnel, et un fichier que plus
     * rien ne référence ne doit pas survivre à la fiche qui n'existera pas.
     */
    private void detruireSiTransactionAnnulee(UUID fichierId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    stockage.detruire(fichierId);
                }
            }
        });
    }

    private static String extractExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return (dot >= 0 && dot < filename.length() - 1) ? filename.substring(dot + 1) : "";
    }

    private static String stripExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }
}
