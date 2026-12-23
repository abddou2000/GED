package com.ipt.ged.fichier.controle;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** §6.1.5 — type réel déterminé par le contenu (Apache Tika), jamais par l'extension. */
class DetecteurTypeReelTest {

    private final DetecteurTypeReel detecteur = new DetecteurTypeReel();

    private String type(byte[] contenu, String nom) {
        return detecteur.detecter(SourceFichier.de(contenu, nom));
    }

    @Test
    @DisplayName("Les douze formats de la liste par défaut sont reconnus par leur contenu")
    void formatsParDefaut() throws Exception {
        assertEquals("application/pdf", type(Echantillons.pdf(), "a"));
        assertEquals("image/tiff", type(Echantillons.image("tiff"), "a"));
        assertEquals("image/jpeg", type(Echantillons.image("jpeg"), "a"));
        assertEquals("image/png", type(Echantillons.image("png"), "a"));
        assertEquals("text/plain", type("Compte rendu de réunion\nPoint 1".getBytes(StandardCharsets.UTF_8), "a"));
        assertEquals("text/plain", type("code;libelle;montant\n1;Loyer;1200\n".getBytes(StandardCharsets.UTF_8), "a"));
        assertEquals(FormatsReconnus.DOCX, type(Echantillons.docx(), "a"));
        assertEquals(FormatsReconnus.XLSX, type(Echantillons.xlsx(), "a"));
        assertEquals(FormatsReconnus.PPTX, type(Echantillons.pptx(), "a"));
        assertEquals(FormatsReconnus.ODT, type(Echantillons.odf(FormatsReconnus.ODT), "a"));
        assertEquals(FormatsReconnus.ODS, type(Echantillons.odf(FormatsReconnus.ODS), "a"));
        assertEquals(FormatsReconnus.ODP, type(Echantillons.odf(FormatsReconnus.ODP), "a"));

        Set<String> admis = FormatsReconnus.typesAdmis(FormatsReconnus.PAR_DEFAUT);
        for (byte[] f : List.of(Echantillons.pdf(), Echantillons.image("png"), Echantillons.docx(),
                Echantillons.xlsx(), Echantillons.odf(FormatsReconnus.ODS))) {
            assertTrue(admis.contains(type(f, "x")));
        }
    }

    @Test
    @DisplayName("L'extension est ignorée : un exécutable nommé .pdf reste un exécutable")
    void extensionIgnoree() {
        String t = type(Echantillons.executable(), "facture.pdf");
        assertNotEquals("application/pdf", t);
        assertFalse(FormatsReconnus.typesAdmis(FormatsReconnus.PAR_DEFAUT).contains(t), t);
    }

    @Test
    @DisplayName("Un vrai PDF nommé .exe reste un PDF")
    void pdfMalNomme() throws Exception {
        assertEquals("application/pdf", type(Echantillons.pdf(), "setup.exe"));
    }

    @Test
    @DisplayName("Formats hors liste blanche détectés comme tels : HTML, archive, Word à macros")
    void horsListe() throws Exception {
        Set<String> admis = FormatsReconnus.typesAdmis(FormatsReconnus.PAR_DEFAUT);
        String html = type("<!DOCTYPE html><html><body><script>alert(1)</script></body></html>"
                .getBytes(StandardCharsets.UTF_8), "note.txt");
        assertEquals("text/html", html);
        assertFalse(admis.contains(html));
        String zip = type(Echantillons.zipQuelconque(), "rapport.docx");
        assertEquals("application/zip", zip);
        assertFalse(admis.contains(zip));
        String docm = type(Echantillons.docm(), "contrat.docx");
        assertEquals("application/vnd.ms-word.document.macroEnabled.12", docm);
        assertFalse(admis.contains(docm));
    }

    @Test
    @DisplayName("Liste blanche par type : extensions paramétrées traduites en types réels")
    void listeBlanche() {
        assertEquals(Set.of("application/pdf"), FormatsReconnus.typesAdmis(List.of("PDF")));
        assertTrue(FormatsReconnus.typesAdmis(List.of("csv")).contains("text/plain"));
        assertTrue(FormatsReconnus.typesAdmis(List.of("jpg")).contains("image/jpeg"));
        assertTrue(FormatsReconnus.typesAdmis(List.of("exe", "rar")).isEmpty(), "une extension inconnue n'ouvre rien");
    }

    @Test
    @DisplayName("Vidéos : la marque du conteneur distingue MP4, QuickTime, 3GPP, WebM et Matroska")
    void videos() {
        for (String marque : List.of("isom", "iso2", "mp41", "mp42", "avc1", "dash", "MSNV")) {
            assertEquals("video/mp4", type(Echantillons.mp4(marque), "x"), marque);
        }
        assertEquals("video/x-m4v", type(Echantillons.mp4("M4V "), "x"));
        assertEquals("video/quicktime", type(Echantillons.mp4("qt  "), "film.mp4"));
        assertEquals("video/3gpp", type(Echantillons.mp4("3gp5"), "x"));
        assertEquals("video/webm", type(Echantillons.ebml("webm"), "x"));
        assertEquals("video/x-matroska", type(Echantillons.ebml("matroska"), "film.webm"));
        assertEquals("image/heic", type(Echantillons.mp4("heic"), "photo.jpg"));
        assertEquals("image/heic", type(Echantillons.mp4("mif1"), "photo.jpg"));
        Set<String> videos = FormatsReconnus.typesAdmis(List.of("video"));
        assertFalse(videos.contains(type(Echantillons.mp4("M4A "), "son.mp4")), "un son n'est pas une vidéo");
        assertFalse(videos.contains(type(Echantillons.mp4("avif"), "x.mp4")), "une image AVIF n'est pas une vidéo");
    }

    @Test
    @DisplayName("Choix « Image », « Vidéo » et « ZIP » d'un type : tous leurs formats, et eux seuls")
    void choixGroupes() throws Exception {
        assertEquals(List.of("zip", "jpg", "jpeg", "png", "gif", "bmp", "tif", "tiff", "webp", "heic"),
                FormatsReconnus.extensions(List.of("ZIP", "image", "png")), "groupe développé, sans doublon");
        assertEquals(List.of("pdf", "docx"), FormatsReconnus.extensions(List.of("pdf", " DOCX ")), "le reste est inchangé");

        Set<String> images = FormatsReconnus.typesAdmis(List.of("image"));
        for (String f : List.of("jpeg", "png", "tiff", "gif", "bmp")) {
            assertTrue(images.contains(type(Echantillons.image(f), "x")), f);
        }
        assertFalse(images.contains(type(Echantillons.pdf(), "scan.jpg")));
        Set<String> videos = FormatsReconnus.typesAdmis(List.of("video"));
        assertTrue(videos.containsAll(List.of("video/mp4", "video/quicktime", "video/x-msvideo", "video/x-matroska",
                "video/webm", "video/x-ms-wmv", "video/mpeg", "video/3gpp")));
        assertTrue(videos.stream().allMatch(t -> t.startsWith("video/")));

        assertEquals(Set.of("application/zip"), FormatsReconnus.typesAdmis(List.of("zip")));
        assertEquals("application/zip", type(Echantillons.zipQuelconque(), "BID1.zip"));
        assertFalse(FormatsReconnus.typesAdmis(List.of("zip")).contains(type(Echantillons.docx(), "contrat.zip")),
                "un Word renommé en .zip reste un Word");
        assertFalse(FormatsReconnus.typesAdmis(List.of("zip")).contains(type(Echantillons.executable(), "BID1.zip")));
    }

    @Test
    @DisplayName("Rangé tel quel : seulement si le type ne reçoit que des ZIP, images ou vidéos")
    void rangesTelsQuels() {
        assertTrue(FormatsReconnus.rangesTelsQuels(List.of("zip")));
        assertTrue(FormatsReconnus.rangesTelsQuels(List.of("Image", "video", "zip")));
        assertFalse(FormatsReconnus.rangesTelsQuels(List.of("pdf", "image")), "les scans en image gardent leur lecture");
        assertFalse(FormatsReconnus.rangesTelsQuels(List.of("jpg", "png")), "types d'avant : inchangés");
        assertFalse(FormatsReconnus.rangesTelsQuels(List.of()), "aucun format fixé : liste par défaut");
    }
}
