package com.ipt.ged.fichier.controle;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Correspondance entre les formats tels que l'administrateur les paramètre
 * sur un type documentaire ({@code pdf}, {@code docx}…) et les types réels
 * (MIME) que la détection par le contenu sait reconnaître.
 *
 * <p>La liste blanche reste exprimée en extensions côté écran — c'est ce que
 * l'administrateur connaît — mais la décision porte toujours sur le type réel.
 */
public final class FormatsReconnus {

    private FormatsReconnus() {}

    public static final String PDF = "application/pdf";
    public static final String TEXTE = "text/plain";
    public static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    public static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    public static final String PPTX = "application/vnd.openxmlformats-officedocument.presentationml.presentation";
    public static final String ODT = "application/vnd.oasis.opendocument.text";
    public static final String ODS = "application/vnd.oasis.opendocument.spreadsheet";
    public static final String ODP = "application/vnd.oasis.opendocument.presentation";
    /** Conteneur OLE2 générique (doc, xls, ppt) : tika-core ne descend pas plus finement. */
    public static final String OLE2 = "application/x-tika-msoffice";
    public static final String ZIP = "application/zip";
    public static final String TIFF = "image/tiff";
    public static final String WEBP = "image/webp";
    public static final String HEIC = "image/heic";
    public static final String MP4 = "video/mp4";
    public static final String M4V = "video/x-m4v";
    public static final String QUICKTIME = "video/quicktime";
    public static final String VIDEO_3GPP = "video/3gpp";
    public static final String WEBM = "video/webm";
    public static final String MATROSKA = "video/x-matroska";

    /**
     * Liste blanche par défaut du dossier technique (§6.1.5) : PDF, TIFF, JPEG,
     * PNG, texte brut, CSV, DOCX, XLSX, PPTX, ODT, ODS, ODP.
     */
    public static final List<String> PAR_DEFAUT = List.of(
            "pdf", "tiff", "jpeg", "png", "txt", "csv", "docx", "xlsx", "pptx", "odt", "ods", "odp");

    /**
     * Choix groupés d'un type documentaire (remarque MMED du 23/12/2026) : l'administrateur
     * coche « Image » ou « Vidéo », pas une extension après l'autre.
     */
    private static final Map<String, List<String>> GROUPES = Map.of(
            "image", List.of("jpg", "jpeg", "png", "gif", "bmp", "tif", "tiff", "webp", "heic"),
            "video", List.of("mp4", "m4v", "mov", "avi", "mkv", "webm", "wmv", "mpg", "mpeg", "3gp"));

    /** Formats rangés tels quels : aucun texte à reconnaître, aucun index à en tirer. */
    private static final Set<String> TELS_QUELS = Set.of("zip", "image", "video");

    private static final Map<String, Set<String>> PAR_EXTENSION = Map.ofEntries(
            Map.entry("pdf", Set.of(PDF)),
            Map.entry("tif", Set.of("image/tiff")),
            Map.entry("tiff", Set.of("image/tiff")),
            Map.entry("jpg", Set.of("image/jpeg")),
            Map.entry("jpeg", Set.of("image/jpeg")),
            Map.entry("png", Set.of("image/png")),
            Map.entry("gif", Set.of("image/gif")),
            Map.entry("bmp", Set.of("image/bmp")),
            // Un CSV n'a pas de signature : par le contenu, c'est du texte brut.
            Map.entry("txt", Set.of(TEXTE)),
            Map.entry("csv", Set.of(TEXTE, "text/csv")),
            Map.entry("docx", Set.of(DOCX)),
            Map.entry("xlsx", Set.of(XLSX)),
            Map.entry("pptx", Set.of(PPTX)),
            Map.entry("odt", Set.of(ODT)),
            Map.entry("ods", Set.of(ODS)),
            Map.entry("odp", Set.of(ODP)),
            Map.entry("doc", Set.of("application/msword", OLE2)),
            Map.entry("xls", Set.of("application/vnd.ms-excel", OLE2)),
            Map.entry("ppt", Set.of("application/vnd.ms-powerpoint", OLE2)),
            Map.entry("rtf", Set.of("application/rtf")),
            Map.entry("webp", Set.of(WEBP)),
            Map.entry("heic", Set.of(HEIC)),
            Map.entry("zip", Set.of(ZIP)),
            Map.entry("mp4", Set.of(MP4, M4V)),
            Map.entry("m4v", Set.of(M4V, MP4)),
            Map.entry("mov", Set.of(QUICKTIME)),
            Map.entry("avi", Set.of("video/x-msvideo")),
            Map.entry("mkv", Set.of(MATROSKA)),
            Map.entry("webm", Set.of(WEBM)),
            Map.entry("wmv", Set.of("video/x-ms-wmv", "video/x-ms-asf")),
            Map.entry("mpg", Set.of("video/mpeg")),
            Map.entry("mpeg", Set.of("video/mpeg")),
            Map.entry("3gp", Set.of(VIDEO_3GPP)));

    /** Formats paramétrés, en extensions : {@code image} et {@code video} sont remplacés par les leurs. */
    public static List<String> extensions(Collection<String> formats) {
        Set<String> l = new LinkedHashSet<>();
        for (String f : formats) {
            String cle = f.trim().toLowerCase(Locale.ROOT);
            l.addAll(GROUPES.getOrDefault(cle, List.of(cle)));
        }
        return List.copyOf(l);
    }

    /**
     * Le type documentaire ne reçoit-il que des fichiers à ranger tels quels (ZIP, images,
     * vidéos) ? La GED n'en lit alors pas le contenu : ni reconnaissance du texte, ni
     * proposition d'index (remarque MMED du 23/12/2026 : dossiers des concurrents en ZIP,
     * photos et vidéos de la communication). Un type qui accepte aussi des PDF garde la
     * lecture de ses scans en image.
     */
    public static boolean rangesTelsQuels(Collection<String> formats) {
        return !formats.isEmpty() && formats.stream().allMatch(f -> TELS_QUELS.contains(f.trim().toLowerCase(Locale.ROOT)));
    }

    /**
     * Types réels admis pour une liste d'extensions paramétrées. Une extension
     * inconnue n'ouvre rien : elle ne peut pas élargir la liste blanche à un
     * type que la plateforme ne sait pas reconnaître.
     */
    public static Set<String> typesAdmis(Collection<String> extensions) {
        Set<String> types = new LinkedHashSet<>();
        for (String e : extensions(extensions)) {
            Set<String> t = PAR_EXTENSION.get(e);
            if (t != null) types.addAll(t);
        }
        return types;
    }

    public static boolean connue(String extension) {
        return extension != null && PAR_EXTENSION.containsKey(extension.trim().toLowerCase(Locale.ROOT));
    }

    /** Formats prévisualisés après conversion en PDF : bureautique, et TIFF, que les navigateurs n'affichent pas. */
    public static boolean convertiEnPdf(String typeMime) {
        return Set.of(DOCX, XLSX, PPTX, ODT, ODS, ODP, OLE2, "application/msword", "application/vnd.ms-excel",
                "application/vnd.ms-powerpoint", "application/rtf", TIFF).contains(typeMime);
    }

    /** Extension à donner au fichier temporaire soumis à LibreOffice, qui s'en sert pour choisir son filtre. */
    public static String extensionPour(String typeMime) {
        return switch (typeMime) {
            case DOCX -> "docx";
            case XLSX -> "xlsx";
            case PPTX -> "pptx";
            case ODT -> "odt";
            case ODS -> "ods";
            case ODP -> "odp";
            case "application/msword", OLE2 -> "doc";
            case "application/vnd.ms-excel" -> "xls";
            case "application/vnd.ms-powerpoint" -> "ppt";
            case "application/rtf" -> "rtf";
            case TIFF -> "tiff";
            default -> "bin";
        };
    }
}
