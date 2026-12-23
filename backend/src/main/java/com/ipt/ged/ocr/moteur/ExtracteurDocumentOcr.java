package com.ipt.ged.ocr.moteur;

import com.ipt.ged.ocr.ExtracteurBureautique;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.sl.extractor.SlideShowExtractor;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParserFactory;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Chaîne de traitement d'un job OCR (§4.3.4), <b>page par page</b> et
 * <b>sans plafond de pages</b> :
 * <ol>
 *   <li>le fichier arrive déchiffré, en mémoire (jamais sur disque) ;</li>
 *   <li>PDF : pour chaque page, la couche texte PDFBox est retenue si elle
 *       dépasse un seuil de caractères ; sinon la page est rendue (200 dpi par défaut,
 *       {@code ged.ocr.chaine.dpi}) en niveaux de gris et reconnue par l'{@link OcrEngine} ;</li>
 *   <li>image : chaque page (TIFF multi-pages compris) est reconnue ;</li>
 *   <li>bureautique et texte : texte natif, sans OCR ;</li>
 *   <li>le texte est agrégé en une unité documentaire.</li>
 * </ol>
 * La mémoire reste bornée à une page rendue à la fois. Le PDF lui-même est tenu
 * en mémoire (jusqu'à 200 Mo, plafond de dépôt) et PDFBox est configuré pour ne
 * créer <b>aucun</b> fichier de travail.
 */
public class ExtracteurDocumentOcr {

    private static final Set<String> IMAGES = Set.of("image/png", "image/jpeg", "image/tiff", "image/bmp", "image/gif");
    private static final String PDF = "application/pdf";
    private static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String PPTX = "application/vnd.openxmlformats-officedocument.presentationml.presentation";
    private static final String OLE2 = "application/x-tika-msoffice";
    private static final String SEPARATEUR_PAGES = "\n\n";

    private final OcrEngine moteur;
    private final ExtracteurBureautique bureautique;
    private final int dpi;
    private final int seuilCaracteresParPage;
    private final Duration delaiParPage;

    public ExtracteurDocumentOcr(OcrEngine moteur, ExtracteurBureautique bureautique, int dpi,
                                 int seuilCaracteresParPage, Duration delaiParPage) {
        this.moteur = moteur;
        this.bureautique = bureautique;
        this.dpi = dpi;
        this.seuilCaracteresParPage = seuilCaracteresParPage;
        this.delaiParPage = delaiParPage;
    }

    /** Le type réel a-t-il un contenu textuel que la chaîne sait extraire ? */
    public static boolean gere(String typeMime) {
        if (typeMime == null) return false;
        String t = typeMime.toLowerCase(Locale.ROOT);
        return PDF.equals(t) || IMAGES.contains(t) || t.startsWith("text/") || DOCX.equals(t) || XLSX.equals(t)
                || PPTX.equals(t) || OLE2.equals(t) || "application/msword".equals(t)
                || "application/vnd.ms-excel".equals(t) || t.startsWith("application/vnd.oasis.opendocument.");
    }

    /** Appelé après chaque page : le worker y prolonge son bail sur le job. */
    @FunctionalInterface
    public interface SuiviPages {
        void pageTraitee(int page, int total);

        SuiviPages AUCUN = (p, t) -> { };
    }

    public TexteDocument extraire(InputStream contenu, String typeMime, String langue, SuiviPages suivi)
            throws EchecOcrException {
        String type = typeMime == null ? "" : typeMime.toLowerCase(Locale.ROOT);
        try {
            if (PDF.equals(type)) return pdf(contenu, langue, suivi);
            if (IMAGES.contains(type)) return images(contenu.readAllBytes(), langue, suivi);
            if (type.startsWith("text/")) return natif(texteBrut(contenu.readAllBytes()));
            if (DOCX.equals(type)) return natif(bureautique.lireFlux(contenu, "docx"));
            if (XLSX.equals(type)) return natif(bureautique.lireFlux(contenu, "xlsx"));
            if (PPTX.equals(type)) return natif(pptx(contenu));
            if ("application/msword".equals(type) || OLE2.equals(type)) return natif(bureautique.lireFlux(contenu, "doc"));
            if ("application/vnd.ms-excel".equals(type)) return natif(bureautique.lireFlux(contenu, "xls"));
            if (type.startsWith("application/vnd.oasis.opendocument.")) return natif(odf(contenu));
        } catch (EchecOcrException e) {
            throw e;
        } catch (Exception e) {
            throw new EchecOcrException(EchecOcrException.Motif.FICHIER_CORROMPU,
                    "lecture impossible (" + type + ") : " + e.getMessage(), e);
        }
        throw new EchecOcrException(EchecOcrException.Motif.FORMAT_NON_SUPPORTE, "format « " + typeMime + " »");
    }

    /* ---------- lecture au dépôt : premières pages, page par page ---------- */

    /**
     * Pages lues au dépôt.
     *
     * @param pages            texte de chaque page lue, dans l'ordre (page 1 en tête) ;
     * @param nbPagesDocument  pages du document ;
     * @param pagine           faux pour un format sans pages (texte, bureautique) : un seul bloc ;
     * @param tronque          le document compte d'autres pages, non lues (plafond ou échéance) ;
     * @param contreLectures   pour chaque page, sa contre-lecture : la même page reconnue une
     *                         seconde fois, à une autre résolution ; {@code null} pour une page
     *                         native (couche texte) ou non relue (échéance). Liste {@code null} :
     *                         aucune contre-lecture demandée.
     */
    public record PagesLues(List<String> pages, int nbPagesDocument, boolean pagine,
                            TexteDocument.Provenance provenance, boolean tronque, List<String> contreLectures) {
        public PagesLues(List<String> pages, int nbPagesDocument, boolean pagine,
                         TexteDocument.Provenance provenance, boolean tronque) {
            this(pages, nbPagesDocument, pagine, provenance, tronque, null);
        }
    }

    /**
     * Texte des premières pages d'un document, <b>page par page</b> : lecture des
     * valeurs d'index par repères au moment du dépôt (évolution MMED du
     * 14/12/2026, demande 2).
     *
     * <p>Même règle que la chaîne : couche texte de la page si elle en a une,
     * sinon reconnaissance optique. La lecture s'arrête à {@code maxPages} ou à
     * l'{@code echeance} : l'opérateur attend devant son formulaire et une page
     * scannée coûte quelques secondes. Une page qui échoue après la première
     * clôt la lecture sans perdre les pages déjà lues.</p>
     */
    public PagesLues premieresPages(InputStream contenu, String typeMime, String langue, int maxPages,
                                    Instant echeance) throws EchecOcrException {
        return premieresPages(contenu, typeMime, langue, maxPages, echeance, false);
    }

    /**
     * Idem ; avec {@code contreLecture}, chaque page scannée est reconnue une
     * seconde fois, rendue une fois et demie plus fine (300 points par pouce pour
     * 200) : {@link PagesLues#contreLectures()} (étape 3 des remarques MMED du
     * 16/12/2026). Un chiffre que l'OCR lit mal change d'une lecture à l'autre ;
     * un chiffre net se lit deux fois pareil.
     */
    public PagesLues premieresPages(InputStream contenu, String typeMime, String langue, int maxPages,
                                    Instant echeance, boolean contreLecture) throws EchecOcrException {
        return pages(contenu, typeMime, langue, maxPages, 0, echeance, contreLecture, false);
    }

    /**
     * Idem, avec aussi les {@code pagesFin} dernières pages d'un PDF (la
     * « Dernière page » d'un marché porte son numéro, son objet et son montant) ;
     * une page sautée entre les deux reste dans la liste, vide, pour que chaque
     * page garde son numéro. Avec {@code relireCoucheCachee}, une page scannée
     * dont la couche texte est invisible (texte reconnu par le scanner) est
     * reconnue à nouveau par la GED.
     */
    public PagesLues pages(InputStream contenu, String typeMime, String langue, int maxPages, int pagesFin,
                           Instant echeance, boolean contreLecture, boolean relireCoucheCachee)
            throws EchecOcrException {
        String type = typeMime == null ? "" : typeMime.toLowerCase(Locale.ROOT);
        int plafond = Math.max(1, maxPages);
        try {
            if (PDF.equals(type)) {
                return pdfPremieresPages(contenu, langue, plafond, Math.max(0, pagesFin), echeance, contreLecture,
                        relireCoucheCachee);
            }
            if (IMAGES.contains(type)) {
                return imagesPremieresPages(contenu.readAllBytes(), langue, plafond, echeance, contreLecture);
            }
        } catch (EchecOcrException e) {
            throw e;
        } catch (Exception e) {
            throw new EchecOcrException(EchecOcrException.Motif.FICHIER_CORROMPU,
                    "lecture impossible (" + type + ") : " + e.getMessage(), e);
        }
        // Texte natif (bureautique, texte brut) : pas de pagination fiable, un seul bloc.
        TexteDocument t = extraire(contenu, typeMime, langue, SuiviPages.AUCUN);
        return new PagesLues(List.of(t.texte()), t.nbPages(), false, t.provenance(), false);
    }

    /** Résolution de la contre-lecture : une fois et demie celle de la lecture. */
    private int dpiContreLecture() {
        return dpi * 3 / 2;
    }

    /**
     * Ordre de lecture : les trois premières pages, puis les dernières, puis le
     * reste des premières ; l'échéance coupe la fin de cette liste.
     */
    static List<Integer> ordreDeLecture(int total, int plafond, int pagesFin) {
        int aLire = Math.min(total, plafond);
        java.util.LinkedHashSet<Integer> ordre = new java.util.LinkedHashSet<>();
        for (int i = 0; i < Math.min(aLire, 3); i++) ordre.add(i);
        for (int i = Math.max(aLire, total - pagesFin); i < total; i++) ordre.add(i);
        for (int i = 3; i < aLire; i++) ordre.add(i);
        return new ArrayList<>(ordre);
    }

    private PagesLues pdfPremieresPages(InputStream contenu, String langue, int plafond, int pagesFin,
                                        Instant echeance, boolean contreLecture, boolean relireCoucheCachee)
            throws Exception {
        PDDocument doc;
        try {
            doc = Loader.loadPDF(new RandomAccessReadBuffer(contenu), "", null, null,
                    IOUtils.createMemoryOnlyStreamCache());
        } catch (InvalidPasswordException e) {
            throw new EchecOcrException(EchecOcrException.Motif.PROTEGE_PAR_MOT_DE_PASSE, "PDF protégé par mot de passe", e);
        } catch (IOException e) {
            throw new EchecOcrException(EchecOcrException.Motif.FICHIER_CORROMPU, "PDF illisible : " + e.getMessage(), e);
        }
        try (doc) {
            int total = doc.getNumberOfPages();
            List<Integer> ordre = ordreDeLecture(total, plafond, pagesFin);
            TexteSansGlyphesMuets stripper = new TexteSansGlyphesMuets();
            stripper.setSortByPosition(true);
            PDFRenderer rendu = new PDFRenderer(doc);
            java.util.Map<Integer, String> lues = new java.util.TreeMap<>(), relues = new java.util.HashMap<>();
            int natives = 0, ocr = 0;
            boolean interrompu = false;
            for (int i : ordre) {
                stripper.setStartPage(i + 1);
                stripper.setEndPage(i + 1);
                stripper.nouvellePage();
                String page = stripper.getText(doc);
                String relue = null;
                if (page != null && caracteresUtiles(page) >= seuilCaracteresParPage
                        && !(relireCoucheCachee && stripper.coucheCachee())) {
                    natives++;
                } else {
                    Duration reste = Duration.between(Instant.now(), echeance);
                    if (reste.isNegative() || reste.isZero()) { interrompu = true; break; }
                    try {
                        BufferedImage image = sansTraits(rendu.renderImageWithDPI(i, dpi, ImageType.GRAY));
                        page = moteur.reconnaitre(png(image), langue, plusCourt(reste, delaiParPage));
                    } catch (EchecOcrException e) {
                        if (lues.isEmpty()) throw e;
                        interrompu = true;
                        break;
                    }
                    ocr++;
                    int index = i;
                    if (contreLecture) relue = contreLecture(() -> png(sansTraits(rendu.renderImageWithDPI(
                            index, dpiContreLecture(), ImageType.GRAY))), langue, echeance);
                }
                lues.put(i, nettoyer(new StringBuilder(page == null ? "" : page)));
                relues.put(i, relue);
            }
            // Pages à leur rang : une page non lue entre les premières et les dernières reste vide.
            int derniere = lues.isEmpty() ? -1 : ((java.util.TreeMap<Integer, String>) lues).lastKey();
            List<String> pages = new ArrayList<>(), contre = new ArrayList<>();
            for (int i = 0; i <= derniere; i++) {
                pages.add(lues.getOrDefault(i, ""));
                contre.add(relues.get(i));
            }
            TexteDocument.Provenance p = ocr == 0 ? TexteDocument.Provenance.COUCHE_TEXTE
                    : natives == 0 ? TexteDocument.Provenance.OCR : TexteDocument.Provenance.MIXTE;
            return new PagesLues(pages, total, true, p, interrompu || lues.size() < total,
                    contreLecture ? contre : null);
        }
    }

    private PagesLues imagesPremieresPages(byte[] octets, String langue, int plafond, Instant echeance,
                                           boolean contreLecture) throws EchecOcrException, IOException {
        List<String> pages = new ArrayList<>(), contre = new ArrayList<>();
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(octets))) {
            Iterator<ImageReader> lecteurs = iis != null ? ImageIO.getImageReaders(iis) : null;
            int total = 1;
            ImageReader lecteur = lecteurs != null && lecteurs.hasNext() ? lecteurs.next() : null;
            try {
                if (lecteur != null) {
                    lecteur.setInput(iis);
                    total = Math.max(1, lecteur.getNumImages(true));
                }
                if (lecteur == null || total == 1) {
                    // Image simple, ou format que Java ne découpe pas : le moteur la lit d'un bloc.
                    Duration reste = plusCourt(Duration.between(Instant.now(), echeance), delaiParPage);
                    pages.add(nettoyer(new StringBuilder(texte(moteur.reconnaitre(octets, langue, reste)))));
                    contre.add(contreLecture && lecteur != null
                            ? contreLecture(() -> png(agrandie(lecteur.read(0))), langue, echeance) : null);
                    return new PagesLues(pages, 1, true, TexteDocument.Provenance.OCR, false,
                            contreLecture ? contre : null);
                }
                int aLire = Math.min(total, plafond);
                boolean interrompu = false;
                for (int i = 0; i < aLire; i++) {
                    Duration reste = Duration.between(Instant.now(), echeance);
                    if (reste.isNegative() || reste.isZero()) { interrompu = true; break; }
                    BufferedImage image = lecteur.read(i);
                    try {
                        pages.add(nettoyer(new StringBuilder(texte(moteur.reconnaitre(png(image), langue,
                                plusCourt(reste, delaiParPage))))));
                    } catch (EchecOcrException e) {
                        if (pages.isEmpty()) throw e;
                        interrompu = true;
                        break;
                    }
                    contre.add(contreLecture ? contreLecture(() -> png(agrandie(image)), langue, echeance) : null);
                }
                return new PagesLues(pages, total, true, TexteDocument.Provenance.OCR, interrompu || total > aLire,
                        contreLecture ? contre : null);
            } finally {
                if (lecteur != null) lecteur.dispose();
            }
        }
    }

    /** Image à reconnaître, préparée à la demande (rendu d'une page, agrandissement). */
    @FunctionalInterface
    private interface ImageAReconnaitre {
        byte[] octets() throws IOException;
    }

    /**
     * Seconde reconnaissance d'une page, dans le temps qui reste ; {@code null}
     * si l'échéance est passée ou si elle échoue : la page n'est alors pas
     * contre-lue, ses valeurs sont proposées comme avant.
     */
    private String contreLecture(ImageAReconnaitre image, String langue, Instant echeance) {
        Duration reste = Duration.between(Instant.now(), echeance);
        if (reste.isNegative() || reste.isZero()) return null;
        try {
            return nettoyer(new StringBuilder(texte(moteur.reconnaitre(image.octets(), langue,
                    plusCourt(reste, delaiParPage)))));
        } catch (EchecOcrException | IOException | RuntimeException e) {
            return null;
        }
    }

    /** Image agrandie une fois et demie (contre-lecture d'une image déposée telle quelle). */
    /**
     * Page sans ses longs traits : cadres et filets de tableau effacés avant la
     * reconnaissance. Un trait épais collé à une ligne de texte la fait écarter
     * par l'OCR avec lui (objet encadré d'une page de garde de marché). Un trait
     * est une suite de points sombres plus longue que le tiers de la largeur
     * (horizontal) ou que le seizième de la hauteur (vertical) ; une lettre n'en
     * a pas d'aussi longue. Un bandeau plein (titre en blanc sur noir :
     * « Ordre de Virement ») n'est pas un trait : trop épais, il est gardé, sauf
     * s'il touche le bord de la page (ombre du scanner).
     */
    static BufferedImage sansTraits(BufferedImage source) {
        int l = source.getWidth(), h = source.getHeight();
        BufferedImage page = new BufferedImage(l, h, BufferedImage.TYPE_BYTE_GRAY);
        java.awt.Graphics2D g = page.createGraphics();
        try {
            g.drawImage(source, 0, 0, null);
        } finally {
            g.dispose();
        }
        java.awt.image.WritableRaster r = page.getRaster();
        int[] gris = r.getPixels(0, 0, l, h, (int[]) null);
        boolean[] effacer = new boolean[l * h];
        int minH = Math.max(40, l / 3), minV = Math.max(40, h / 16);
        for (int y = 0; y < h; y++) {
            int debut = -1;
            for (int x = 0; x <= l; x++) {
                boolean sombre = x < l && gris[y * l + x] < SEUIL_SOMBRE;
                if (sombre && debut < 0) debut = x;
                if (!sombre && debut >= 0) {
                    if (x - debut >= minH) for (int i = debut; i < x; i++) effacer[y * l + i] = true;
                    debut = -1;
                }
            }
        }
        for (int x = 0; x < l; x++) {
            int debut = -1;
            for (int y = 0; y <= h; y++) {
                boolean sombre = y < h && gris[y * l + x] < SEUIL_SOMBRE;
                if (sombre && debut < 0) debut = y;
                if (!sombre && debut >= 0) {
                    if (y - debut >= minV) for (int i = debut; i < y; i++) effacer[i * l + x] = true;
                    debut = -1;
                }
            }
        }
        garderBandeaux(gris, effacer, l, h, minH);
        boolean change = false;
        for (int i = 0; i < effacer.length; i++) {
            if (effacer[i]) { gris[i] = 255; change = true; }
        }
        if (!change) return source;
        r.setPixels(0, 0, l, h, gris);
        return page;
    }

    /**
     * Retire des points à effacer ceux d'un bandeau plein : bande horizontale
     * plus épaisse qu'un trait, sombre sur la moitié au moins de sa largeur à
     * chaque ligne (les lettres blanches du titre la trouent sans la couper).
     */
    private static void garderBandeaux(int[] gris, boolean[] effacer, int l, int h, int minH) {
        int epaisseurTrait = Math.max(12, h / 120);
        for (int y = 0; y < h; y++) {
            int[] suite = plusLongueSuite(gris, y * l, l);
            if (suite[1] - suite[0] < minH) continue;
            int debut = suite[0], fin = suite[1], bas = y + 1;
            while (bas < h && moitieSombre(gris, bas * l, debut, fin)) {
                // Page penchée : la première ligne ne touche qu'une partie du bandeau, la suite l'élargit.
                suite = plusLongueSuite(gris, bas * l, l);
                if (suite[1] - suite[0] >= minH && suite[0] <= fin && suite[1] >= debut) {
                    debut = Math.min(debut, suite[0]);
                    fin = Math.max(fin, suite[1]);
                }
                bas++;
            }
            boolean auBord = y == 0 || bas == h || debut == 0 || fin == l;
            if (bas - y > epaisseurTrait && !auBord) {
                // Coins du bandeau d'une page penchée : ils débordent de l'étendue relevée.
                int marge = epaisseurTrait;
                for (int j = Math.max(0, y - marge); j < Math.min(h, bas + marge); j++) {
                    java.util.Arrays.fill(effacer, j * l + Math.max(0, debut - marge),
                            j * l + Math.min(l, fin + marge), false);
                }
            }
            y = bas - 1;
        }
    }

    /** Plus longue suite de points sombres d'une ligne : début inclus, fin exclue. */
    private static int[] plusLongueSuite(int[] gris, int ligne, int l) {
        int debut = 0, fin = 0;
        for (int x = 0, d = -1; x <= l; x++) {
            boolean sombre = x < l && gris[ligne + x] < SEUIL_SOMBRE;
            if (sombre && d < 0) d = x;
            if (!sombre && d >= 0) {
                if (x - d > fin - debut) { debut = d; fin = x; }
                d = -1;
            }
        }
        return new int[]{debut, fin};
    }

    private static boolean moitieSombre(int[] gris, int ligne, int debut, int fin) {
        int sombres = 0;
        for (int x = debut; x < fin; x++) if (gris[ligne + x] < SEUIL_SOMBRE) sombres++;
        return sombres * 2 >= fin - debut;
    }

    /** Niveau de gris sous lequel un point est sombre (trait ou encre). */
    private static final int SEUIL_SOMBRE = 128;

    private static BufferedImage agrandie(BufferedImage source) {
        int l = Math.max(1, source.getWidth() * 3 / 2), h = Math.max(1, source.getHeight() * 3 / 2);
        BufferedImage grande = new BufferedImage(l, h, BufferedImage.TYPE_BYTE_GRAY);
        java.awt.Graphics2D g = grande.createGraphics();
        try {
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(source, 0, 0, l, h, null);
        } finally {
            g.dispose();
        }
        return grande;
    }

    /**
     * Couche texte d'un PDF où un accent posé à part ne coupe plus le mot. Le
     * moteur d'impression d'un navigateur écrit souvent « É » comme « E » suivi
     * d'un accent combinant de largeur nulle : la lecture du PDF mesurait l'écart
     * depuis l'accent et y voyait un blanc (« MATÉ RIEL » pour « MATÉRIEL »).
     * Après un mot qui finit par un tel accent, le blanc n'est écrit que si le
     * mot suivant ne commence pas là où finit la lettre accentuée.
     */
    static final class TexteSansGlyphesMuets extends PDFTextStripper {
        /** Fin de la lettre qui porte l'accent final du dernier mot écrit ; NaN sinon. */
        private float finLettreAccentuee = Float.NaN;
        private boolean blancEnAttente;
        /** Glyphes de la page en cours : écrits invisibles (couche OCR d'un scanner) ou visibles. */
        private int invisibles, visibles;

        @Override
        protected void processTextPosition(org.apache.pdfbox.text.TextPosition texte) {
            if (getGraphicsState().getTextState().getRenderingMode()
                    == org.apache.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER) {
                invisibles++;
            } else {
                visibles++;
            }
            super.processTextPosition(texte);
        }

        void nouvellePage() {
            invisibles = 0;
            visibles = 0;
        }

        /**
         * La page n'a qu'une couche texte invisible posée sur une image : le texte
         * reconnu par le scanner, souvent abîmé (« MARCHE NO O4[MF/26 »).
         */
        boolean coucheCachee() {
            return invisibles > 0 && invisibles >= 4 * visibles;
        }

        @Override
        protected void writeString(String texte, List<org.apache.pdfbox.text.TextPosition> positions)
                throws IOException {
            if (blancEnAttente) {
                blancEnAttente = false;
                if (positions.isEmpty()
                        || Math.abs(positions.get(0).getXDirAdj() - finLettreAccentuee) > ECART_COLLE) {
                    super.writeWordSeparator();
                }
            }
            super.writeString(texte, positions);
            int n = positions.size();
            finLettreAccentuee = n >= 2 && accentMuet(positions.get(n - 1))
                    ? positions.get(n - 2).getXDirAdj() + positions.get(n - 2).getWidthDirAdj() : Float.NaN;
        }

        @Override
        protected void writeWordSeparator() throws IOException {
            if (Float.isNaN(finLettreAccentuee)) {
                super.writeWordSeparator();
            } else {
                blancEnAttente = true;
            }
        }

        @Override
        protected void writeLineSeparator() throws IOException {
            blancEnAttente = false;
            finLettreAccentuee = Float.NaN;
            super.writeLineSeparator();
        }

        /** Écart (en points) sous lequel deux glyphes se touchent. */
        private static final float ECART_COLLE = 0.5f;

        /** Glyphe de largeur nulle sans texte ou fait d'accents combinants. */
        private static boolean accentMuet(org.apache.pdfbox.text.TextPosition p) {
            String u = p.getUnicode();
            return p.getWidthDirAdj() < 0.01f && (u == null || u.isEmpty()
                    || u.codePoints().allMatch(c -> Character.getType(c) == Character.NON_SPACING_MARK));
        }
    }

    /** Le plus court des deux délais, et au moins une seconde. */
    private static Duration plusCourt(Duration a, Duration b) {
        Duration d = a.compareTo(b) <= 0 ? a : b;
        return d.compareTo(Duration.ofSeconds(1)) < 0 ? Duration.ofSeconds(1) : d;
    }

    private static String texte(String s) {
        return s == null ? "" : s;
    }


    /* ---------- PDF ---------- */

    private TexteDocument pdf(InputStream contenu, String langue, SuiviPages suivi) throws Exception {
        PDDocument doc;
        try {
            doc = Loader.loadPDF(new RandomAccessReadBuffer(contenu), "", null, null,
                    IOUtils.createMemoryOnlyStreamCache());
        } catch (InvalidPasswordException e) {
            throw new EchecOcrException(EchecOcrException.Motif.PROTEGE_PAR_MOT_DE_PASSE, "PDF protégé par mot de passe", e);
        } catch (IOException e) {
            throw new EchecOcrException(EchecOcrException.Motif.FICHIER_CORROMPU, "PDF illisible : " + e.getMessage(), e);
        }
        try (doc) {
            int total = doc.getNumberOfPages();
            PDFTextStripper stripper = new TexteSansGlyphesMuets();
            stripper.setSortByPosition(true);
            PDFRenderer rendu = new PDFRenderer(doc);
            StringBuilder texte = new StringBuilder();
            int natives = 0, ocr = 0;
            for (int i = 0; i < total; i++) {
                stripper.setStartPage(i + 1);
                stripper.setEndPage(i + 1);
                String page = stripper.getText(doc);
                if (page != null && caracteresUtiles(page) >= seuilCaracteresParPage) {
                    natives++;
                } else {
                    BufferedImage image = rendu.renderImageWithDPI(i, dpi, ImageType.GRAY);
                    page = moteur.reconnaitre(png(image), langue, delaiParPage);
                    ocr++;
                }
                ajouter(texte, page);
                suivi.pageTraitee(i + 1, total);
            }
            TexteDocument.Provenance p = ocr == 0 ? TexteDocument.Provenance.COUCHE_TEXTE
                    : natives == 0 ? TexteDocument.Provenance.OCR : TexteDocument.Provenance.MIXTE;
            return new TexteDocument(nettoyer(texte), total, natives, ocr, p);
        }
    }

    /** Caractères hors blancs : un en-tête vide ou quelques espaces ne font pas une couche texte. */
    private static int caracteresUtiles(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (!Character.isWhitespace(s.charAt(i))) n++;
        return n;
    }

    /* ---------- images ---------- */

    private TexteDocument images(byte[] octets, String langue, SuiviPages suivi) throws EchecOcrException, IOException {
        StringBuilder texte = new StringBuilder();
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(octets))) {
            Iterator<ImageReader> lecteurs = iis != null ? ImageIO.getImageReaders(iis) : null;
            if (lecteurs == null || !lecteurs.hasNext()) {
                // Format que Java ne découpe pas : le moteur le lit d'un bloc.
                ajouter(texte, moteur.reconnaitre(octets, langue, delaiParPage));
                suivi.pageTraitee(1, 1);
                return new TexteDocument(nettoyer(texte), 1, 0, 1, TexteDocument.Provenance.OCR);
            }
            ImageReader lecteur = lecteurs.next();
            try {
                lecteur.setInput(iis);
                int total = lecteur.getNumImages(true);
                if (total <= 1) {
                    ajouter(texte, moteur.reconnaitre(octets, langue, delaiParPage));
                    suivi.pageTraitee(1, 1);
                    return new TexteDocument(nettoyer(texte), 1, 0, 1, TexteDocument.Provenance.OCR);
                }
                for (int i = 0; i < total; i++) {
                    ajouter(texte, moteur.reconnaitre(png(lecteur.read(i)), langue, delaiParPage));
                    suivi.pageTraitee(i + 1, total);
                }
                return new TexteDocument(nettoyer(texte), total, 0, total, TexteDocument.Provenance.OCR);
            } finally {
                lecteur.dispose();
            }
        }
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    /* ---------- natifs ---------- */

    private static TexteDocument natif(String texte) {
        return new TexteDocument(nettoyer(new StringBuilder(texte == null ? "" : texte)), 1, 1, 0,
                TexteDocument.Provenance.NATIF);
    }

    /** UTF-8 strict, sinon Windows-1252 (fichiers texte historiques). */
    private static String texteBrut(byte[] octets) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(octets)).toString();
        } catch (CharacterCodingException e) {
            return new String(octets, java.nio.charset.Charset.forName("windows-1252"));
        }
    }

    private static String pptx(InputStream in) throws IOException {
        try (XMLSlideShow s = new XMLSlideShow(in);
             SlideShowExtractor<?, ?> ex = new SlideShowExtractor<>(s)) {
            return ex.getText();
        }
    }

    /** Texte de {@code content.xml} d'un paquet OpenDocument, un paragraphe par ligne. */
    private static String odf(InputStream in) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                if ("content.xml".equals(e.getName())) {
                    SAXParserFactory f = SAXParserFactory.newInstance();
                    f.setNamespaceAware(true);
                    // Pas d'entités externes : un document déposé ne doit pas
                    // faire lire un fichier du serveur (XXE).
                    f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
                    f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                    StringBuilder sb = new StringBuilder();
                    f.newSAXParser().parse(new NonFermant(zip), new DefaultHandler() {
                        @Override public void characters(char[] ch, int start, int length) {
                            sb.append(ch, start, length);
                        }
                        @Override public void endElement(String uri, String local, String q) {
                            if ("p".equals(local) || "h".equals(local)) sb.append('\n');
                        }
                        @Override public void startElement(String uri, String local, String q, Attributes a) {
                            if ("tab".equals(local) || "s".equals(local)) sb.append(' ');
                        }
                    });
                    return sb.toString();
                }
            }
        }
        throw new EchecOcrException(EchecOcrException.Motif.FICHIER_CORROMPU, "paquet OpenDocument sans content.xml");
    }

    /* ---------- agrégation ---------- */

    private static void ajouter(StringBuilder texte, String page) {
        if (page == null) return;
        String p = page.strip();
        if (p.isEmpty()) return;
        if (texte.length() > 0) texte.append(SEPARATEUR_PAGES);
        texte.append(p);
    }

    /**
     * PostgreSQL refuse le caractère nul dans un {@code text}, que certains PDF
     * et l'OCR produisent ; les autres caractères de contrôle ne portent aucun
     * sens pour la recherche.
     */
    static String nettoyer(StringBuilder texte) {
        StringBuilder sb = new StringBuilder(texte.length());
        for (int i = 0; i < texte.length(); i++) {
            char c = texte.charAt(i);
            if (c == '\n' || c == '\t' || c == '\r' || c >= 0x20) sb.append(c == '\r' ? '\n' : c);
        }
        return sb.toString().strip();
    }

    /** Le parseur SAX ferme son flux : l'archive doit rester ouverte. */
    private static final class NonFermant extends java.io.FilterInputStream {
        NonFermant(InputStream in) { super(in); }
        @Override public void close() { }
    }
}
