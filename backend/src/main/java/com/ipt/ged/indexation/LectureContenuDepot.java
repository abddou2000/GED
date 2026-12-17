package com.ipt.ged.indexation;

import com.ipt.ged.fichier.CodesErreurFichier;
import com.ipt.ged.fichier.ErreurFichierException;
import com.ipt.ged.fichier.controle.ControleFichiers;
import com.ipt.ged.fichier.controle.ReglesDepot;
import com.ipt.ged.fichier.controle.SourceFichier;
import com.ipt.ged.ocr.moteur.EchecOcrException;
import com.ipt.ged.ocr.moteur.ExtracteurDocumentOcr;
import com.ipt.ged.ocr.moteur.LanguesOcr;
import com.ipt.ged.typedocument.TypeDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Lit les premières pages d'un fichier qui n'est pas encore déposé, pour y
 * chercher les repères des index (évolution MMED du 14/12/2026, demande 2).
 *
 * <ul>
 *   <li>inerte tant que {@code ged.indexation.lecture-contenu.actif} est faux
 *       (§ 4.3.3 du dossier d'analyse, accord écrit de MMED attendu) ;</li>
 *   <li>le fichier est contrôlé comme au dépôt <b>antivirus compris</b> avant
 *       d'être ouvert ; infecté, trop gros ou d'un format refusé : même refus que
 *       le dépôt. Antivirus injoignable : la lecture est sautée, le formulaire
 *       garde le nom du fichier ;</li>
 *   <li>rien n'est écrit sur disque : le fichier est lu en mémoire puis oublié ;</li>
 *   <li>lectures simultanées bornées, temps de lecture borné : un dépôt n'attend
 *       jamais plus que {@code delai-max}, et un serveur occupé saute la lecture.</li>
 * </ul>
 */
@Component
@EnableConfigurationProperties(ProprietesLectureContenu.class)
public class LectureContenuDepot {

    private static final Logger log = LoggerFactory.getLogger(LectureContenuDepot.class);

    /**
     * Contenu lu ; {@code pages} vide si rien n'a pu être lu ({@code detail} dit pourquoi).
     * {@code pagesSures} : même texte, chiffres douteux de la reconnaissance optique masqués.
     */
    public record ContenuLu(List<String> pages, boolean pagine, String provenance, String detail,
                            List<String> pagesSures) {
        public ContenuLu(List<String> pages, boolean pagine, String provenance, String detail) {
            this(pages, pagine, provenance, detail, pages);
        }

        public boolean exploitable() {
            return pages != null && pages.stream().anyMatch(p -> p != null && !p.isBlank());
        }

        /** Des chiffres ont été lus avec un doute : une valeur qui en dépend n'est pas proposée. */
        public boolean douteux() {
            return pagesSures != null && !pagesSures.equals(pages);
        }

        static ContenuLu aucun(String detail) {
            return new ContenuLu(List.of(), false, "AUCUNE", detail);
        }
    }

    private final ProprietesLectureContenu proprietes;
    private final ExtracteurDocumentOcr extracteur;
    private final LanguesOcr langues;
    private final ControleFichiers controle;
    private final Semaphore places;

    public LectureContenuDepot(ProprietesLectureContenu proprietes, ExtracteurDocumentOcr extracteur,
                               LanguesOcr langues, ControleFichiers controle) {
        this.proprietes = proprietes;
        this.extracteur = extracteur;
        this.langues = langues;
        this.controle = controle;
        this.places = new Semaphore(Math.max(1, proprietes.getSimultanees()), true);
    }

    public boolean actif() {
        return proprietes.isActif();
    }

    public int pagesMax() {
        return Math.max(1, proprietes.getPagesMax());
    }

    /**
     * Contrôle puis lit le fichier.
     *
     * @throws ErreurFichierException refus du fichier (infecté, taille, format) : le dépôt le refuserait aussi
     */
    public ContenuLu lire(MultipartFile fichier, TypeDocument type, ReglesDepot regles) {
        String typeMime;
        try {
            typeMime = controle.controler(SourceFichier.de(fichier), regles);
        } catch (ErreurFichierException e) {
            if (CodesErreurFichier.ANTIVIRUS_INDISPONIBLE.equals(e.code())) {
                return ContenuLu.aucun("Document non lu : l'antivirus ne répond pas. Les valeurs viennent du nom du fichier.");
            }
            throw e;
        }
        if (!ExtracteurDocumentOcr.gere(typeMime)) {
            return ContenuLu.aucun("Ce format ne contient pas de texte lisible : les valeurs viennent du nom du fichier.");
        }
        boolean place;
        try {
            place = places.tryAcquire(proprietes.getAttentePlace().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            place = false;
        }
        if (!place) {
            return ContenuLu.aucun("Document non lu : le serveur lit déjà d'autres documents. "
                    + "Les valeurs viennent du nom du fichier.");
        }
        try (InputStream contenu = fichier.getInputStream()) {
            ExtracteurDocumentOcr.PagesLues lues = extracteur.premieresPages(contenu, typeMime,
                    langues.pour(type.getCode()), pagesMax(), Instant.now().plus(proprietes.getDelaiMax()),
                    proprietes.getSeuilConfianceChiffres());
            String detail = lues.tronque() && lues.pagine()
                    ? "Lecture limitée aux " + lues.pages().size() + " premières pages sur " + lues.nbPagesDocument() + "."
                    : null;
            return new ContenuLu(lues.pages(), lues.pagine(), lues.provenance().name(), detail, lues.pagesSures());
        } catch (EchecOcrException e) {
            log.info("Lecture au dépôt impossible ({}) : {}", e.motif(), e.getMessage());
            return ContenuLu.aucun(switch (e.motif()) {
                case PROTEGE_PAR_MOT_DE_PASSE -> "Document protégé par mot de passe : il n'a pas pu être lu.";
                case DELAI_DEPASSE -> "Lecture du document trop longue : les valeurs viennent du nom du fichier.";
                case MOTEUR_INDISPONIBLE, LANGUE_NON_INSTALLEE ->
                        "Reconnaissance du texte indisponible : les valeurs viennent du nom du fichier.";
                default -> "Document illisible : les valeurs viennent du nom du fichier.";
            });
        } catch (IOException e) {
            return ContenuLu.aucun("Document illisible : les valeurs viennent du nom du fichier.");
        } finally {
            places.release();
        }
    }
}
