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

    @Test
    @DisplayName("Premières et dernières pages : 2 premières + 2 dernières sur 7, pages du milieu vides à leur rang")
    void dernieresPages() throws Exception {
        byte[] pdf = Scans.pdf(List.of(NATIVE + "1", NATIVE + "2", NATIVE + "3", NATIVE + "4", NATIVE + "5",
                NATIVE + "6", NATIVE + "7"));
        ExtracteurDocumentOcr.PagesLues l = extracteur.pages(new ByteArrayInputStream(pdf), FormatsReconnus.PDF, "fra",
                2, 2, plusTard(), false, false);
        assertEquals(7, l.pages().size(), "la page 7 garde son rang");
        assertTrue(l.pages().get(1).endsWith("page 2"));
        assertEquals("", l.pages().get(2));
        assertEquals("", l.pages().get(4));
        assertTrue(l.pages().get(5).endsWith("page 6"));
        assertTrue(l.pages().get(6).endsWith("page 7"));
        assertTrue(l.tronque());
        assertEquals(List.of(0, 1, 2, 5, 6, 3, 4), ExtracteurDocumentOcr.ordreDeLecture(7, 5, 2),
                "trois premières, puis les dernières, puis le reste des premières");
        assertEquals(List.of(0, 1), ExtracteurDocumentOcr.ordreDeLecture(2, 3, 2), "document court : chaque page une fois");
    }

    @Test
    @DisplayName("Couche texte invisible d'un scanner : la page est reconnue à nouveau par la GED")
    void coucheCachee() throws Exception {
        byte[] pdf;
        try (org.apache.pdfbox.pdmodel.PDDocument doc = new org.apache.pdfbox.pdmodel.PDDocument();
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            org.apache.pdfbox.pdmodel.PDPage page = new org.apache.pdfbox.pdmodel.PDPage();
            doc.addPage(page);
            try (org.apache.pdfbox.pdmodel.PDPageContentStream cs = new org.apache.pdfbox.pdmodel.PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new org.apache.pdfbox.pdmodel.font.PDType1Font(
                        org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA), 12);
                cs.setRenderingMode(org.apache.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER);
                cs.newLineAtOffset(50, 700);
                cs.showText("MARCHE NO O2[MF/26 texte reconnu par le scanner, abime par endroits");
                cs.endText();
            }
            doc.save(out);
            pdf = out.toByteArray();
        }
        ExtracteurDocumentOcr.PagesLues sans = extracteur.pages(new ByteArrayInputStream(pdf), FormatsReconnus.PDF, "fra",
                3, 0, plusTard(), false, false);
        assertTrue(sans.pages().get(0).contains("O2[MF/26"), "option coupée : la couche du scanner sert");
        assertEquals(0, moteur.pages.get());
        ExtracteurDocumentOcr.PagesLues avec = extracteur.pages(new ByteArrayInputStream(pdf), FormatsReconnus.PDF, "fra",
                3, 0, plusTard(), false, true);
        assertEquals(1, moteur.pages.get(), "page reconnue par le moteur de la GED");
        assertEquals(TexteDocument.Provenance.OCR, avec.provenance());
    }

    @Test
    @DisplayName("Cadres et filets effacés avant l'OCR ; les lettres restent")
    void sansTraits() {
        BufferedImage page = new BufferedImage(400, 300, BufferedImage.TYPE_BYTE_GRAY);
        java.awt.Graphics2D g = page.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, 400, 300);
        g.setColor(java.awt.Color.BLACK);
        g.fillRect(20, 100, 360, 4);     // filet horizontal du cadre
        g.fillRect(20, 100, 4, 80);      // bord vertical du cadre
        g.fillRect(200, 130, 3, 12);     // jambage d'une lettre
        g.dispose();
        BufferedImage nette = ExtracteurDocumentOcr.sansTraits(page);
        assertEquals(255, nette.getRaster().getSample(200, 101, 0), "filet effacé");
        assertEquals(255, nette.getRaster().getSample(21, 150, 0), "bord vertical effacé");
        assertEquals(0, nette.getRaster().getSample(201, 135, 0), "lettre gardée");
        BufferedImage blanche = new BufferedImage(50, 50, BufferedImage.TYPE_BYTE_GRAY);
        java.awt.Graphics2D gb = blanche.createGraphics();
        gb.setColor(java.awt.Color.WHITE);
        gb.fillRect(0, 0, 50, 50);
        gb.dispose();
        assertSame(blanche, ExtracteurDocumentOcr.sansTraits(blanche), "sans trait : image rendue telle quelle");
    }

    @Test
    @DisplayName("Bandeau plein (titre en blanc sur noir) gardé pour l'OCR ; trait et ombre de bord effacés")
    void sansTraitsGardeLeBandeau() {
        BufferedImage page = new BufferedImage(800, 1000, BufferedImage.TYPE_BYTE_GRAY);
        java.awt.Graphics2D g = page.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, 800, 1000);
        g.setColor(java.awt.Color.BLACK);
        g.fillRect(100, 200, 600, 40);   // bandeau du titre
        g.fillRect(100, 400, 600, 5);    // filet
        g.fillRect(0, 960, 800, 40);     // ombre du scanner, au bord
        g.setColor(java.awt.Color.WHITE);
        for (int x = 300; x < 500; x += 20) g.fillRect(x, 212, 8, 16);   // lettres blanches
        g.dispose();
        java.awt.image.Raster nette = ExtracteurDocumentOcr.sansTraits(page).getRaster();
        assertEquals(0, nette.getSample(150, 203, 0), "haut du bandeau gardé");
        assertEquals(0, nette.getSample(312, 220, 0), "fond entre les lettres gardé");
        assertEquals(255, nette.getSample(303, 220, 0), "lettre blanche intacte");
        assertEquals(255, nette.getSample(300, 402, 0), "filet effacé");
        assertEquals(255, nette.getSample(300, 980, 0), "ombre de bord effacée");
    }

    @Test
    @DisplayName("Bandeau d'une page penchée gardé sur toute sa largeur")
    void sansTraitsGardeLeBandeauPenche() {
        BufferedImage page = new BufferedImage(800, 1000, BufferedImage.TYPE_BYTE_GRAY);
        java.awt.Graphics2D g = page.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, 800, 1000);
        g.setColor(java.awt.Color.BLACK);
        g.fillPolygon(new int[]{100, 700, 700, 100}, new int[]{200, 206, 246, 240}, 4);
        g.dispose();
        java.awt.image.Raster nette = ExtracteurDocumentOcr.sansTraits(page).getRaster();
        for (int x = 110; x < 690; x += 20) assertEquals(0, nette.getSample(x, 225, 0), "bandeau gardé en x = " + x);
    }
}
