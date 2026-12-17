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
    @DisplayName("Page scannée lue avec un doute : texte sûr transmis, la page native reste identique")
    void pageScanneeDouteuse() throws Exception {
        OcrEngine douteux = new OcrEngine() {
            @Override public String nom() { return "douteux"; }
            @Override public boolean disponible() { return true; }
            @Override public java.util.Set<String> languesInstallees() { return java.util.Set.of("fra"); }
            @Override public String reconnaitre(byte[] image, String langue, Duration delai) { return "Montant : 967 654,32"; }
            @Override public PageReconnue reconnaitreAvecConfiance(byte[] image, String langue, Duration delai, int seuil) {
                return new PageReconnue("Montant : 967 654,32", seuil > 0 ? "Montant : \uFFFD\uFFFD\uFFFD 654,32" : "Montant : 967 654,32");
            }
        };
        ExtracteurDocumentOcr ex = new ExtracteurDocumentOcr(douteux, new ExtracteurBureautique(), 72, 25, Duration.ofSeconds(60));
        byte[] pdf = Scans.pdf(List.of(blanc(), NATIVE + "2"));
        ExtracteurDocumentOcr.PagesLues l = ex.premieresPages(new ByteArrayInputStream(pdf), FormatsReconnus.PDF, "fra", 3,
                plusTard(), 90);
        assertEquals(List.of("Montant : 967 654,32", NATIVE + "2"), l.pages());
        assertEquals(List.of("Montant : \uFFFD\uFFFD\uFFFD 654,32", NATIVE + "2"), l.pagesSures());
        ExtracteurDocumentOcr.PagesLues sansSeuil = ex.premieresPages(new ByteArrayInputStream(pdf), FormatsReconnus.PDF,
                "fra", 3, plusTard());
        assertEquals(sansSeuil.pages(), sansSeuil.pagesSures(), "sans seuil : rien n'est masqué");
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
