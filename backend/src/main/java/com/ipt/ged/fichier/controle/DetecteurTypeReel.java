package com.ipt.ged.fichier.controle;

import org.apache.tika.config.TikaConfig;
import org.apache.tika.detect.Detector;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.mime.MediaType;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Détermine le type réel d'un fichier par son contenu, avec Apache Tika
 * (§6.1.5).
 *
 * <p>Le nom du fichier n'est <b>pas</b> transmis à Tika : avec lui, Tika
 * départage les cas ambigus par l'extension, et un exécutable renommé en
 * {@code .pdf} passerait pour ce qu'il prétend être.
 *
 * <p>Le noyau de Tika reconnaît un paquet OOXML sans savoir s'il s'agit d'un
 * texte, d'un classeur ou d'une présentation (cette finesse est dans le module
 * d'analyse Microsoft, qui embarque une seconde copie de POI). La distinction
 * est faite ici en lisant {@code [Content_Types].xml}, la déclaration normative
 * du paquet (ECMA-376 partie 2) : c'est aussi elle qui révèle les variantes à
 * macros ({@code docm}, {@code xlsm}), refusées par défaut.
 *
 * <p>Même manque pour les vidéos : par la seule signature, Tika rend un MP4
 * comme QuickTime et ne distingue pas WebM de Matroska. La marque du conteneur
 * est lue ici, pour que l'aperçu soit servi sous un type que le navigateur lit.
 */
public class DetecteurTypeReel {

    private static final int ENTREES_ZIP_MAX = 64;
    private static final int CONTENT_TYPES_MAX = 512 * 1024;

    /** Type de la partie principale déclarée → type du document. L'ordre compte : macros d'abord. */
    private static final Map<String, String> PARTIES_PRINCIPALES = new java.util.LinkedHashMap<>();
    static {
        PARTIES_PRINCIPALES.put("application/vnd.ms-word.document.macroenabled.main+xml",
                "application/vnd.ms-word.document.macroEnabled.12");
        PARTIES_PRINCIPALES.put("application/vnd.ms-excel.sheet.macroenabled.main+xml",
                "application/vnd.ms-excel.sheet.macroEnabled.12");
        PARTIES_PRINCIPALES.put("application/vnd.ms-powerpoint.slideshow.macroenabled.main+xml",
                "application/vnd.ms-powerpoint.slideshow.macroEnabled.12");
        PARTIES_PRINCIPALES.put("application/vnd.ms-powerpoint.presentation.macroenabled.main+xml",
                "application/vnd.ms-powerpoint.presentation.macroEnabled.12");
        PARTIES_PRINCIPALES.put("application/vnd.openxmlformats-officedocument.wordprocessingml.template.main+xml",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.template");
        PARTIES_PRINCIPALES.put("application/vnd.openxmlformats-officedocument.spreadsheetml.template.main+xml",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.template");
        PARTIES_PRINCIPALES.put("application/vnd.openxmlformats-officedocument.presentationml.template.main+xml",
                "application/vnd.openxmlformats-officedocument.presentationml.template");
        PARTIES_PRINCIPALES.put("application/vnd.openxmlformats-officedocument.presentationml.slideshow.main+xml",
                "application/vnd.openxmlformats-officedocument.presentationml.slideshow");
        PARTIES_PRINCIPALES.put("application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml",
                FormatsReconnus.DOCX);
        PARTIES_PRINCIPALES.put("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml",
                FormatsReconnus.XLSX);
        PARTIES_PRINCIPALES.put("application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml",
                FormatsReconnus.PPTX);
    }

    private final Detector detecteur = TikaConfig.getDefaultConfig().getDetector();

    /** @return type MIME sans paramètres (ex. {@code application/pdf}). */
    public String detecter(SourceFichier source) {
        MediaType type;
        try (InputStream in = new BufferedInputStream(source.ouvrir())) {
            type = detecteur.detect(in, new Metadata());
        } catch (IOException e) {
            throw new UncheckedIOException("Lecture du fichier pour la détection de type impossible", e);
        }
        String base = type.getBaseType().toString();
        return switch (base) {
            case FormatsReconnus.ZIP, "application/x-tika-ooxml" -> affinerOoxml(source, base);
            case FormatsReconnus.QUICKTIME, FormatsReconnus.MP4, "application/mp4" -> affinerMp4(source, base);
            case "application/x-matroska", FormatsReconnus.MATROSKA, FormatsReconnus.WEBM -> affinerMatroska(source);
            case "image/heif" -> FormatsReconnus.HEIC;
            default -> base;
        };
    }

    /**
     * Famille MP4 (ISO/IEC 14496-12) : le bloc {@code ftyp}, en tête du fichier, porte la marque
     * du format. Un QuickTime d'avant 2005 n'en a pas : le type rendu par Tika reste.
     */
    private static String affinerMp4(SourceFichier source, String parDefaut) {
        String tete = tete(source, 12);
        if (tete.length() < 12 || !tete.startsWith("ftyp", 4)) return parDefaut;
        String marque = tete.substring(8, 12);
        if (marque.equals("qt  ")) return FormatsReconnus.QUICKTIME;
        if (marque.startsWith("M4V")) return FormatsReconnus.M4V;
        if (marque.startsWith("3g")) return FormatsReconnus.VIDEO_3GPP;
        if (MARQUES_HEIC.contains(marque)) return FormatsReconnus.HEIC;
        // Son seul (M4A, livre audio) et autres images (AVIF, RAW Canon) : ni vidéo ni image admise.
        if (marque.startsWith("M4A") || marque.startsWith("M4B") || marque.startsWith("M4P")) return "audio/mp4";
        if (marque.startsWith("avi") || marque.equals("crx ")) return "application/octet-stream";
        return FormatsReconnus.MP4;
    }

    private static final java.util.Set<String> MARQUES_HEIC =
            java.util.Set.of("heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1");

    /** Matroska et WebM ont le même conteneur (EBML) : le champ DocType, dans l'en-tête, les distingue. */
    private static String affinerMatroska(SourceFichier source) {
        return tete(source, 64).contains("webm") ? FormatsReconnus.WEBM : FormatsReconnus.MATROSKA;
    }

    private static String tete(SourceFichier source, int octets) {
        try (InputStream in = source.ouvrir()) {
            return new String(in.readNBytes(octets), StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new UncheckedIOException("Lecture du fichier pour la détection de type impossible", e);
        }
    }

    private static String affinerOoxml(SourceFichier source, String parDefaut) {
        try (ZipInputStream zip = new ZipInputStream(source.ouvrir())) {
            ZipEntry entree;
            int vues = 0;
            while ((entree = zip.getNextEntry()) != null && vues++ < ENTREES_ZIP_MAX) {
                if ("[Content_Types].xml".equals(entree.getName())) {
                    String declaration = new String(zip.readNBytes(CONTENT_TYPES_MAX), StandardCharsets.UTF_8)
                            .toLowerCase(java.util.Locale.ROOT);
                    for (Map.Entry<String, String> e : PARTIES_PRINCIPALES.entrySet()) {
                        if (declaration.contains("\"" + e.getKey() + "\"")) return e.getValue();
                    }
                    return parDefaut;
                }
            }
        } catch (IOException | IllegalArgumentException e) {
            // Archive malformée : elle n'est pas un document bureautique valide.
            return parDefaut;
        }
        return parDefaut;
    }
}
