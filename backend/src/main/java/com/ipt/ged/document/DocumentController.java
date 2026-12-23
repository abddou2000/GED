package com.ipt.ged.document;

import com.ipt.ged.common.PageResponse;
import com.ipt.ged.document.dto.DocumentRequest;
import com.ipt.ged.document.dto.DocumentResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * API REST du dépôt de documents. Base : /api/v1/documents
 */
@RestController
@RequestMapping("/api/v1/documents")
public class DocumentController {

    private final DocumentService service;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    private final com.ipt.ged.document.recherche.RechercheMetadonnees recherche;
    private final com.ipt.ged.document.recherche.ExportIndexRecherche exportIndex;

    public DocumentController(DocumentService service, com.fasterxml.jackson.databind.ObjectMapper json,
                              com.ipt.ged.document.recherche.RechercheMetadonnees recherche,
                              com.ipt.ged.document.recherche.ExportIndexRecherche exportIndex) {
        this.service = service;
        this.json = json;
        this.recherche = recherche;
        this.exportIndex = exportIndex;
    }

    /**
     * Export Excel des index des documents trouvés (phase 5) : mêmes critères,
     * même tri et même périmètre autorisé que {@code POST /recherche}, sans
     * pagination ; 5 000 documents au plus.
     */
    @PostMapping("/recherche/export")
    public org.springframework.http.ResponseEntity<byte[]> exporterIndex(
            @RequestBody com.ipt.ged.document.recherche.RechercheMetadonnees.Requete requete,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir) {
        com.ipt.ged.document.recherche.ExportIndexRecherche.Export e = exportIndex.exporter(requete, sortBy, sortDir);
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        org.springframework.http.ContentDisposition.attachment()
                                .filename(e.nomFichier(), java.nio.charset.StandardCharsets.UTF_8).build().toString())
                .header("X-Nombre-Documents", String.valueOf(e.documents()))
                .header(org.springframework.http.HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                        "Content-Disposition, X-Nombre-Documents")
                .body(e.contenu());
    }

    /**
     * Recherche sur métadonnées (§12.7) : critères par index du plan, date du
     * document comme clé de tri prioritaire, périmètre autorisé seulement.
     * Tri choisi par {@code sortBy} / {@code sortDir}, comme la liste
     * (ANO-F-010) : dateDocument (défaut), name, createdAt.
     */
    @PostMapping("/recherche")
    public PageResponse<DocumentResponse> rechercher(
            @RequestBody com.ipt.ged.document.recherche.RechercheMetadonnees.Requete requete,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir) {
        return recherche.rechercher(requete, sortBy, sortDir);
    }

    @GetMapping
    public PageResponse<DocumentResponse> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) UUID workspaceId,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir,
            @RequestParam(defaultValue = "false") boolean echeanceDepassee,
            @RequestParam(defaultValue = "false") boolean sousDossiers,
            @RequestParam(required = false) UUID typeDocumentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDocumentDu,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDocumentAu,
            @RequestParam(required = false) UUID deposantUtilisateurId) {
        FiltresListe filtres = new FiltresListe(workspaceId, sousDossiers, typeDocumentId, dateDocumentDu,
                dateDocumentAu, deposantUtilisateurId, echeanceDepassee);
        return service.list(filtres, page, size, search, sortBy, sortDir);
    }

    @GetMapping("/trashed")
    public PageResponse<DocumentResponse> trashed(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir) {
        return service.trashed(page, size, search, sortBy, sortDir);
    }

    @GetMapping("/{id}")
    public DocumentResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    /* Le dépôt (POST /api/v1/documents) est servi par le paquet depot
       (DepotController) : dépôt en deux temps et métadonnées (§5.3, §12.11). */

    /**
     * 202 Accepted quand le contenu part à l'OCR (le document est reçu mais pas
     * encore interrogeable, état {@code EN_ATTENTE_OCR} dans la réponse),
     * 201 Created sinon (§4.3.4, §12.11).
     */
    static ResponseEntity<DocumentResponse> creation(DocumentResponse r) {
        HttpStatus statut = "EN_ATTENTE_OCR".equals(r.statutOcr()) ? HttpStatus.ACCEPTED : HttpStatus.CREATED;
        return ResponseEntity.status(statut).body(r);
    }

    /** Déplace le document dans un autre dossier : body { "noeudId": ... } (§12.5). */
    @PatchMapping("/{id}/emplacement")
    public DocumentResponse deplacer(@PathVariable UUID id, @RequestBody Map<String, UUID> body) {
        UUID noeudId = body.get("noeudId");
        if (noeudId == null) throw new IllegalArgumentException("L'espace de destination (noeudId) est obligatoire");
        return service.deplacer(id, noeudId);
    }

    /** Téléchargement d'une version quelconque, déchiffrée en flux (toutes sont conservées, §12.8). */
    @GetMapping("/{id}/versions/{versionId}/download")
    public ResponseEntity<Resource> telechargerVersion(@PathVariable UUID id, @PathVariable UUID versionId) {
        return servir(service.telechargerVersion(id, versionId));
    }

    /** Emplacements complémentaires visibles (§12.4). */
    @GetMapping("/{id}/rattachements")
    public List<DocumentResponse.Ref> rattachements(@PathVariable UUID id) {
        return service.rattachements(id);
    }

    /** Rattache le document à un espace supplémentaire : body { "noeudId": ... }. */
    @PostMapping("/{id}/rattachements")
    public ResponseEntity<DocumentResponse> rattacher(@PathVariable UUID id, @RequestBody Map<String, UUID> body) {
        UUID noeudId = body.get("noeudId");
        if (noeudId == null) throw new IllegalArgumentException("L'espace de rattachement (noeudId) est obligatoire");
        return ResponseEntity.status(HttpStatus.CREATED).body(service.rattacher(id, noeudId));
    }

    /** Retire un rattachement : le document et ses autres emplacements sont intacts. */
    @DeleteMapping("/{id}/rattachements/{noeudId}")
    public ResponseEntity<Void> detacher(@PathVariable UUID id, @PathVariable UUID noeudId) {
        service.detacher(id, noeudId);
        return ResponseEntity.noContent().build();
    }

    /** Personnes désignées d'un document confidentiel (§12.3). */
    @GetMapping("/{id}/designes")
    public List<DocumentResponse.Ref> designes(@PathVariable UUID id) {
        return service.designes(id);
    }

    /** Désigne une personne : body { "utilisateurId": ... }. */
    @PostMapping("/{id}/designes")
    public List<DocumentResponse.Ref> designer(@PathVariable UUID id, @RequestBody Map<String, UUID> body) {
        UUID utilisateurId = body.get("utilisateurId");
        if (utilisateurId == null) throw new IllegalArgumentException("La personne (utilisateurId) est obligatoire");
        return service.designer(id, utilisateurId);
    }

    @DeleteMapping("/{id}/designes/{utilisateurId}")
    public ResponseEntity<Void> retirerDesignation(@PathVariable UUID id, @PathVariable UUID utilisateurId) {
        service.retirerDesignation(id, utilisateurId);
        return ResponseEntity.noContent().build();
    }

    /** Modifie la fiche (nom, type, date, etiquettes, archivage). */
    @PutMapping("/{id}")
    public DocumentResponse update(@PathVariable UUID id, @RequestBody DocumentRequest req) {
        return service.update(id, req);
    }

    /** Verrouille ou libere le document. */
    @PatchMapping("/{id}/verrou")
    public DocumentResponse verrou(@PathVariable UUID id, @RequestParam boolean verrouille,
                                  @RequestParam(value = "motif", required = false) String motif) {
        return service.setVerrou(id, verrouille, motif);
    }

    /** Depose une nouvelle version du fichier. */
    @PostMapping(value = "/{id}/versions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentResponse> ajouterVersion(
            @PathVariable UUID id,
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "observation", required = false) String observation) {
        return creation(service.ajouterVersion(id, file, observation));
    }

    /** Rend une version anterieure courante. */
    @PatchMapping("/{id}/versions/{versionId}/default")
    public DocumentResponse restaurerVersion(@PathVariable UUID id, @PathVariable UUID versionId) {
        return service.restaurerVersion(id, versionId);
    }

    /**
     * Téléchargement de la version courante, déchiffrée à la volée en flux
     * (§6.1.2) : ni copie en clair sur disque, ni fichier entier en mémoire.
     */
    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> download(@PathVariable UUID id,
                                                          @RequestParam(defaultValue = "false") boolean original) {
        return servir(service.telecharger(id, original));
    }

    /**
     * Sert le fichier déchiffré en flux, <b>dans le fil de la requête</b>
     * ({@link InputStreamResource}, copié par morceaux sans être chargé en
     * mémoire ni écrit en clair sur disque).
     *
     * <p>Pas de {@code StreamingResponseBody} : son écriture, dans un autre fil,
     * engageait la réponse pendant que le filtre d'en-têtes de sécurité
     * ({@code HeaderWriterFilter}, qui écrit ses en-têtes à l'engagement de la
     * réponse ou en sortie de chaîne) les écrivait aussi dans le fil de la
     * requête : deux fils modifiaient la même table d'en-têtes
     * ({@code ConcurrentModificationException} observée en test, en-têtes
     * incohérents possibles en production).
     */
    public static ResponseEntity<Resource> servir(DocumentService.FichierTelecharge f) {
        ResponseEntity.BodyBuilder r = ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition(f.nom()))
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_OCTET_STREAM);
        if (f.taille() >= 0) r.contentLength(f.taille());
        return r.body(new InputStreamResource(f.flux()));
    }

    /**
     * En-tête {@code Content-Disposition} conforme à la RFC 6266/5987.
     *
     * <p>Le nom du document était injecté brut entre guillemets. Deux
     * conséquences observées :
     * <ul>
     *   <li>un guillemet ou une barre oblique inverse dans le nom refermait la
     *       chaîne et cassait l'en-tête ;</li>
     *   <li>un nom <b>accentué</b> le faisait disparaître complètement — la
     *       valeur d'un en-tête HTTP est de l'ISO-8859-1, un caractère hors de
     *       ce jeu rend l'en-tête invalide et le conteneur le laisse tomber
     *       silencieusement, le navigateur retombant sur l'identifiant d'URL.</li>
     * </ul>
     *
     * <p>La forme normalisée émet les deux paramètres : {@code filename} en
     * ASCII assaini pour les clients anciens, et {@code filename*} encodé en
     * UTF-8 pour tous les autres, qui le préfèrent quand les deux sont présents.
     */
    static String contentDisposition(String nom) {
        return "attachment; filename=\"" + asciiSecurise(nom) + "\"; filename*=UTF-8''" + rfc5987(nom);
    }

    /**
     * Repli ASCII : les caractères hors du jeu imprimable, ainsi que le
     * guillemet et la barre oblique inverse — qui délimitent et échappent la
     * valeur — sont remplacés par un souligné.
     */
    private static String asciiSecurise(String nom) {
        StringBuilder sb = new StringBuilder(nom.length());
        for (char c : nom.toCharArray()) {
            sb.append(c < 0x20 || c > 0x7E || c == '"' || c == '\\' ? '_' : c);
        }
        return sb.toString();
    }

    /** Encodage pourcent restreint aux {@code attr-char} de la RFC 5987. */
    private static String rfc5987(String nom) {
        StringBuilder sb = new StringBuilder();
        for (byte b : nom.getBytes(StandardCharsets.UTF_8)) {
            int v = b & 0xFF;
            boolean sur = (v >= 'a' && v <= 'z') || (v >= 'A' && v <= 'Z') || (v >= '0' && v <= '9')
                    || "!#$&+-.^_`|~".indexOf(v) >= 0;
            if (sur) {
                sb.append((char) v);
            } else {
                sb.append('%').append(String.format("%02X", v));
            }
        }
        return sb.toString();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.softDelete(id);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/restore")
    public ResponseEntity<Void> restore(@PathVariable UUID id) {
        service.restore(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/multiple-delete")
    public ResponseEntity<Void> multipleDelete(@RequestBody Map<String, List<UUID>> body) {
        service.multipleDelete(body.getOrDefault("ids", List.of()));
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/multiple-restore")
    public ResponseEntity<Void> multipleRestore(@RequestBody Map<String, List<UUID>> body) {
        service.multipleRestore(body.getOrDefault("ids", List.of()));
        return ResponseEntity.noContent().build();
    }
}
