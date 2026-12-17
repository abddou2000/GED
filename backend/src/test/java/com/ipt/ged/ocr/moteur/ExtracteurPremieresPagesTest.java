package com.ipt.ged.ocr.moteur;

import com.ipt.ged.fichier.controle.FormatsReconnus;
import com.ipt.ged.ocr.ExtracteurBureautique;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Lecture au dépôt des premières pages, page par page (évolution MMED du
 * 14/12/2026, demande 2) : plafond de pages, échéance, numéros de page gardés.
 */
class ExtracteurPremieresPagesTest {

    private final ExtracteurDocumentOcrTest.MoteurFactice moteur = new ExtracteurDocumentOcrTest.MoteurFactice();
    private final ExtracteurDocumentOcr extracteur =
            new ExtracteurDocumentOcr(moteur, new ExtracteurBureautique(), 72, 25, Duration.ofSeconds(60));

    private static final String NATIVE = "Page native : decompte provisoire du marche numero 12/2025, page ";

    private static BufferedImage blanc() {
        return new BufferedImage(200, 280, BufferedImage.TYPE_BYTE_GRAY);
    }

    private ExtracteurDocumentOcr.PagesLues lire(byte[] contenu, String type, int max, Instant echeance) throws Exception {
        return extracteur.premieresPages(new ByteArrayInputStream(contenu), type, "fra", max, echeance);
    }

    private static Instant plusTard() {
        return Instant.now().plusSeconds(60);
    }

    @Test
    @DisplayName("PDF de 5 pages, plafond 3 : trois pages lues dans l'ordre, document signalé tronqué")
    void plafondDePages() throws Exception {
        byte[] pdf = Scans.pdf(List.of(NATIVE + "1", NATIVE + "2", NATIVE + "3", NATIVE + "4", NATIVE + "5"));
        ExtracteurDocumentOcr.PagesLues l = lire(pdf, FormatsReconnus.PDF, 3, plusTard());
        assertEquals(3, l.pages().size());
        assertTrue(l.pages().get(0).endsWith("page 1"));
        assertTrue(l.pages().get(2).endsWith("page 3"));
        assertEquals(5, l.nbPagesDocument());
        assertTrue(l.pagine());
        assertTrue(l.tronque());
        assertEquals(TexteDocument.Provenance.COUCHE_TEXTE, l.provenance());
        assertEquals(0, moteur.pages.get(), "couche texte : aucun appel au moteur OCR");
    }

    @Test
    @DisplayName("Page scannée : reconnue par le moteur ; son rang est gardé (page vide comprise)")
    void pageScannee() throws Exception {
        byte[] pdf = Scans.pdf(List.of(blanc(), NATIVE + "2"));
        ExtracteurDocumentOcr.PagesLues l = lire(pdf, FormatsReconnus.PDF, 3, plusTard());
        assertEquals(List.of("texte reconnu page 1", NATIVE + "2"), l.pages());
        assertEquals(TexteDocument.Provenance.MIXTE, l.provenance());
        assertFalse(l.tronque());
    }

    @Test
    @DisplayName("Contre-lecture : la page scannée est reconnue une seconde fois, plus finement ; la page native non")
    void contreLecture() throws Exception {
        java.util.List<Integer> largeurs = new java.util.ArrayList<>();
        OcrEngine deuxLectures = new OcrEngine() {
            @Override public String nom() { return "deux lectures"; }
            @Override public boolean disponible() { return true; }
            @Override public java.util.Set<String> languesInstallees() { return java.util.Set.of("fra"); }
            @Override public String reconnaitre(byte[] image, String langue, Duration delai) throws EchecOcrException {
                try {
                    largeurs.add(javax.imageio.ImageIO.read(new ByteArrayInputStream(image)).getWidth());
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
                return largeurs.size() == 1 ? "Montant : 967 654,32" : "Montant : 987 654,32";
            }
        };
        ExtracteurDocumentOcr ex = new ExtracteurDocumentOcr(deuxLectures, new ExtracteurBureautique(), 72, 25,
                Duration.ofSeconds(60));
        byte[] pdf = Scans.pdf(List.of(blanc(), NATIVE + "2"));
        ExtracteurDocumentOcr.PagesLues l = ex.premieresPages(new ByteArrayInputStream(pdf), FormatsReconnus.PDF, "fra", 3,
                plusTard(), true);
        assertEquals(List.of("Montant : 967 654,32", NATIVE + "2"), l.pages());
        assertEquals(java.util.Arrays.asList("Montant : 987 654,32", null), l.contreLectures(),
                "page scannée relue, page native sans contre-lecture");
        assertEquals(2, largeurs.size());
        assertEquals(largeurs.get(0) * 3 / 2, largeurs.get(1), 2, "contre-lecture une fois et demie plus fine");

        largeurs.clear();
        ExtracteurDocumentOcr.PagesLues simple = ex.premieresPages(new ByteArrayInputStream(pdf), FormatsReconnus.PDF,
                "fra", 3, plusTard());
        assertNull(simple.contreLectures(), "sans contre-lecture demandée : une seule reconnaissance");
        assertEquals(1, largeurs.size());
    }

    @Test
    @DisplayName("PDF imprimé depuis un navigateur : un glyphe muet après « É » ne coupe plus le mot (« MATÉ RIEL »)")
    void glypheMuet() throws Exception {
        byte[] pdf;
        try (var in = getClass().getResourceAsStream("/ocr/glyphe-muet.pdf")) {
            pdf = in.readAllBytes();
        }
        String page = lire(pdf, FormatsReconnus.PDF, 1, plusTard()).pages().get(0);
        assertTrue(page.contains("ACQUISITION DE MATÉRIEL INFORMATIQUE"), page);
        assertTrue(page.contains("SOCIÉTÉ DÉMO GÉNIE CIVIL"), page);
        String complet = extracteur.extraire(new ByteArrayInputStream(pdf), FormatsReconnus.PDF, "fra",
                ExtracteurDocumentOcr.SuiviPages.AUCUN).texte();
        assertTrue(complet.contains("MATÉRIEL"), "recherche plein texte : même lecture");
    }

    @Test
    @DisplayName("Échéance passée : aucune reconnaissance lancée, les pages natives déjà lues restent")
    void echeance() throws Exception {
        byte[] pdf = Scans.pdf(List.of(NATIVE + "1", blanc(), NATIVE + "3"));
        ExtracteurDocumentOcr.PagesLues l = lire(pdf, FormatsReconnus.PDF, 3, Instant.now().minusSeconds(1));
        assertEquals(List.of(NATIVE + "1"), l.pages());
        assertTrue(l.tronque());
        assertEquals(0, moteur.pages.get());
    }

    @Test
    @DisplayName("Texte brut : un seul bloc, sans pagination")
    void texteSansPages() throws Exception {
        ExtracteurDocumentOcr.PagesLues l = lire("Marché n° 12/2025".getBytes(StandardCharsets.UTF_8),
                "text/plain", 3, plusTard());
        assertEquals(List.of("Marché n° 12/2025"), l.pages());
        assertFalse(l.pagine());
    }

    @Test
    @DisplayName("PDF illisible : échec explicite, comme dans la chaîne OCR")
    void pdfIllisible() {
        EchecOcrException e = assertThrows(EchecOcrException.class,
                () -> lire("pas un pdf".getBytes(StandardCharsets.UTF_8), FormatsReconnus.PDF, 3, plusTard()));
        assertEquals(EchecOcrException.Motif.FICHIER_CORROMPU, e.motif());
    }
}
