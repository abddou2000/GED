package com.ipt.ged.indexation;

import com.ipt.ged.index.IndexFieldType;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lecture d'une valeur d'index dans le texte d'un document, à partir des
 * <b>repères</b> de l'index (évolution MMED du 14/12/2026, demande 2).
 *
 * <p>Un repère est le libellé qui précède la valeur dans la pièce : « Marché n° »,
 * « N° de marché », « Décompte provisoire n° », « Date du décompte »…</p>
 * <ul>
 *   <li>le repère est cherché sans tenir compte des majuscules, des accents ni
 *       des espaces ; « n° », « nº », « N ° » et « No » s'équivalent ;</li>
 *   <li>le repère peut courir sur deux lignes (« AVIS D'APPEL D'OFFRES
 *       OUVERT » / « N°07/… ») ;</li>
 *   <li>la valeur est ce qui <b>suit</b> le repère sur la même ligne, après
 *       « : », « - », des espaces ou un trait de tableau lu par l'OCR (« | ») ;
 *       si la ligne s'arrête au repère (cellule de tableau), la ligne suivante
 *       est lue à condition de ne porter que la valeur : sous un en-tête de
 *       colonne « Montant TTC », la ligne « 1 Prestation … 54 000,00 » n'est
 *       pas une valeur ; un texte libre n'y est lu que s'il s'ouvre par un
 *       guillemet ; un texte entre guillemets (« … ») est lu jusqu'au guillemet
 *       fermant, même sur plusieurs lignes ; un montant écrit en lettres est lu
 *       dans les chiffres entre parenthèses qui le suivent (« Cent Mille Dirhams
 *       (100.000,00 DH) ») ; un montant coupé en fin de ligne à son espace de
 *       milliers (« 744 » / « 000,80 DH ») est recollé ;</li>
 *   <li>un repère qui tombe au milieu d'une phrase (« l'objet du marché. Ces
 *       modifications… ») ne donne rien : une valeur ne commence pas par un
 *       point ni une virgule ;</li>
 *   <li>elle est lue selon la nature de l'index : date (« 30/11/2026 »,
 *       « 2026-11-30 », « 30 novembre 2026 »), nombre (« 184 500,00 DH » donne
 *       184500), valeur d'une liste, oui / non, texte : après un repère de
 *       numéro (« n° », « réf. »), un identifiant qui contient un chiffre (ses
 *       segments « /… » compris : « 07/AOO/MARCHICA MED/2026 ») ; sinon la
 *       suite de la ligne jusqu'à un grand blanc ;</li>
 *   <li>dates en lettres : jour de la semaine admis (« Le Lundi 26 janvier
 *       2015 ») et mois mal écrit ou mal lu par l'OCR reconnu s'il ne ressemble
 *       qu'à un seul mois, à une lettre près (« Javier », « ao t ») ; sous un
 *       repère qui finit sa ligne, une date qui OUVRE la ligne suivante est lue
 *       (« SEANCE PUBLIQUE » / « Le Lundi 26 Janvier 2015 à 10h00, … ») ;</li>
 *   <li>repère spécial {@value #REPERE_ANNEE} : une année seule sur sa ligne
 *       (« 2014 » sous le titre d'un règlement de consultation), pour un index
 *       de nature nombre ou texte ;</li>
 *   <li>chaque valeur passe le contrôle de l'index ; refusée, la recherche
 *       continue (occurrence suivante, puis repère suivant) ;</li>
 *   <li>rien de sûr : {@code null}. La GED ne devine jamais — une écriture
 *       ambiguë (« 184.500 ») reste à saisir.</li>
 * </ul>
 */
public final class LectureReperes {

    /**
     * Lecture vérifiée par la contre-lecture d'un scan : {@code douteuse} si la
     * valeur ne se retrouve pas dans la seconde reconnaissance de sa page.
     */
    public record LectureVerifiee(ValeurLue lue, boolean douteuse) {}

    /**
     * Comme {@link #chercher}, puis contrôle par la contre-lecture de la page où
     * la valeur a été lue (étape 3 des remarques MMED du 16/12/2026). La même
     * recherche y est refaite : même valeur (aux majuscules, accents et
     * ponctuation près), elle est sûre ; autre valeur, elle est douteuse. Repère
     * illisible dans la contre-lecture : la valeur doit s'y retrouver telle
     * quelle (ses chiffres pour un nombre ou une date). Page native ou non relue
     * ({@code null}) : aucun contrôle.
     */
    public static LectureVerifiee chercherVerifiee(IndexFieldType nature, List<String> reperes, List<String> pages,
                                                   List<String> contreLectures, List<String> options,
                                                   Predicate<String> acceptee) {
        if (reperes == null) return new LectureVerifiee(null, false);
        // Repère après repère, comme chercher : la contre-lecture est relue avec le
        // repère qui a donné la valeur, pas avec un autre trouvé ailleurs dans la page.
        for (String repere : reperes) {
            List<String> ceRepere = java.util.Collections.singletonList(repere);
            ValeurLue lue = chercher(nature, ceRepere, pages, options, acceptee);
            if (lue == null) continue;
            if (contreLectures == null || lue.page() > contreLectures.size()) return new LectureVerifiee(lue, false);
            String contre = contreLectures.get(lue.page() - 1);
            if (contre == null) return new LectureVerifiee(lue, false);
            ValeurLue relue = chercher(nature, ceRepere, List.of(contre), options, acceptee);
            if (relue != null) {
                String a = replie(lue.valeur()), b = replie(relue.valeur());
                if (a.equals(b)) return new LectureVerifiee(lue, false);
                if (nature == IndexFieldType.TEXTE) {
                    // Numéro : « 07/AO0/MF/25 » et « 07/AO/MF/25 » ne diffèrent que par des O
                    // collés aux lettres ; les chiffres sont les mêmes.
                    if (sansOLettres(a).equals(sansOLettres(b))) return new LectureVerifiee(lue, false);
                    // Texte sur plusieurs lignes : la lecture plus fine a lu une ligne de plus.
                    if (b.length() > a.length() && b.startsWith(a) && a.length() >= 12) {
                        return new LectureVerifiee(new ValeurLue(relue.valeur(), lue.page()), false);
                    }
                }
                return new LectureVerifiee(lue, true);
            }
            return new LectureVerifiee(lue, !seRetrouve(nature, lue.valeur(), contre));
        }
        return new LectureVerifiee(null, false);
    }

    /**
     * La valeur se lit-elle dans le texte ? Comparaison repliée (sans casse,
     * accents, espaces ni ponctuation ; O et 0 confondus) ; un nombre ou une
     * date par ses seuls chiffres, dans l'ordre où la pièce les écrit.
     */
    static boolean seRetrouve(IndexFieldType nature, String valeur, String texte) {
        String chiffres = O_CHIFFRE.matcher(comparable(compatible(texte))).replaceAll("0").replaceAll("\\D", "");
        return switch (nature) {
            case NOMBRE -> chiffres.contains(valeur.replaceAll("\\D", ""));
            case DATE -> {
                String[] amj = valeur.split("-");
                if (amj.length != 3) yield false;
                String a = amj[0], m2 = amj[1], j2 = amj[2];
                String m1 = String.valueOf(Integer.parseInt(m2)), j1 = String.valueOf(Integer.parseInt(j2));
                yield List.of(j2 + m2 + a, j1 + m1 + a, j2 + m1 + a, j1 + m2 + a, a + m2 + j2, j2 + a, j1 + a)
                        .stream().anyMatch(chiffres::contains);
            }
            case TEXTE -> replie(texte).contains(replie(valeur));
            case LISTE, BOOLEEN -> true;
        };
    }

    /** Forme repliée sans les 0 (O) collés à une lettre : « 07a00mm25 » et « 07a0mm25 » s'équivalent. */
    private static String sansOLettres(String replie) {
        return replie.replaceAll("(?<=[a-z])0+|0+(?=[a-z])", "");
    }

    /** Lettre o seule collée à un chiffre (« 2 446 o47 ») : un zéro mal lu ; pas le o d'un mot (« 15 octobre »). */
    private static final Pattern O_CHIFFRE = Pattern.compile(
            "(?<![a-z])o(?=[\\s.,]?\\d)|(?<=\\d[\\s.,]?)o(?![a-z])");

    /** Forme repliée : minuscules sans accents, lettres et chiffres seuls, « o » lu « 0 ». */
    static String replie(String s) {
        return comparable(compatible(s)).replaceAll("[^a-z0-9]", "").replace('o', '0');
    }

    public record ValeurLue(String valeur, int page) {
    }

    /** Longueur maximale d'un texte libre lu après un repère (objet d'un marché compris). */
    static final int TEXTE_MAX = 250;

    /** Séparateurs entre repère et valeur ; « | », « ¦ », « [ », « ] » : traits de tableau lus par l'OCR. */
    private static final Pattern SEPARATEURS_EN_TETE = Pattern.compile("^[\\s:=\\-–—|¦\\[\\]]+");
    private static final Pattern GRAND_BLANC = Pattern.compile("\\s{3,}|\\t");
    /** Ponctuation et restes de guillemets en fin de valeur (l'OCR lit parfois « » » comme « > »). */
    private static final Pattern PONCTUATION_FINALE = Pattern.compile("[\\s.,;:)\\]\\[|¦>»\"”]+$");
    private static final Pattern GUILLEMETS_EN_TETE = Pattern.compile("^[\\s«<\"“]+");
    private static final Pattern MARQUE_NUMERO = Pattern.compile(
            "(?:\\bn\\s*°|\\bno\\.?|\\bnum(?:ero)?\\.?|\\bref(?:erence)?\\.?|\\bn\\s*°\\s*de\\s+ref(?:erence)?\\.?|رقم)$");

    private static final Pattern DATE_JJ_MM_AAAA = Pattern.compile(
            "^(\\d{1,2})\\s*[/.\\-]\\s*(\\d{1,2})\\s*[/.\\-]\\s*(\\d{4})(?!\\d)");
    private static final Pattern DATE_AAAA_MM_JJ = Pattern.compile("^(\\d{4})[/.\\-](\\d{1,2})[/.\\-](\\d{1,2})(?!\\d)");
    private static final Pattern DATE_EN_LETTRES = Pattern.compile(
            "^(?:le\\s+)?(?:(?:lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche|[\\u0621-\\u064A]{4,9})\\s+)?"
                    + "(\\d{1,2})(?:er)?\\s+"
                    + "([a-z]{2,9}(?:\\s[a-z]{1,6})?|[\\u0621-\\u064A]{3,7})\\s+(\\d{4})(?!\\d)");
    /** Repère spécial : une année seule sur sa ligne. */
    static final String REPERE_ANNEE = "[année]";
    private static final Pattern ANNEE_SEULE = Pattern.compile("^\\s*((?:19|20)\\d{2})[\\s.,;:]*$");
    private static final Map<String, Integer> MOIS = Map.ofEntries(
            Map.entry("janvier", 1), Map.entry("fevrier", 2), Map.entry("mars", 3), Map.entry("avril", 4),
            Map.entry("mai", 5), Map.entry("juin", 6), Map.entry("juillet", 7), Map.entry("aout", 8),
            Map.entry("septembre", 9), Map.entry("octobre", 10), Map.entry("novembre", 11), Map.entry("decembre", 12),
            // Mois en arabe, noms du Maroc et du Machrek, hamza retirée comme le fait la comparaison.
            Map.entry("يناير", 1), Map.entry("فبراير", 2), Map.entry("مارس", 3), Map.entry("ابريل", 4),
            Map.entry("ماي", 5), Map.entry("مايو", 5), Map.entry("يونيو", 6), Map.entry("يونيه", 6),
            Map.entry("يوليوز", 7), Map.entry("يوليو", 7), Map.entry("غشت", 8), Map.entry("اغسطس", 8),
            Map.entry("شتنبر", 9), Map.entry("سبتمبر", 9), Map.entry("اكتوبر", 10), Map.entry("نونبر", 11),
            Map.entry("نوفمبر", 11), Map.entry("دجنبر", 12), Map.entry("ديسمبر", 12));

    /**
     * Nombre en tête : milliers groupés par des espaces (« 184 500,00 »), par des
     * points avec virgule décimale (« 1.250,50 ») ou l'inverse (« 1,250.50 »),
     * plusieurs groupes sans décimales (« 1.234.567 »), ou chiffres collés.
     */
    private static final Pattern NOMBRE = Pattern.compile("^[+-]?(?:"
            + "\\d{1,3}(?:[ \\u00A0\\u202F]\\d{3}(?!\\d))+(?:[.,]\\d+)?"
            + "|\\d{1,3}(?:\\.\\d{3}(?!\\d))+,\\d+"
            + "|\\d{1,3}(?:,\\d{3}(?!\\d))+\\.\\d+"
            + "|\\d{1,3}(?:\\.\\d{3}(?!\\d)){2,}"
            + "|\\d{1,3}(?:,\\d{3}(?!\\d)){2,}"
            + "|\\d+(?:[.,]\\d+)?)");

    /** Montant en lettres suivi de ses chiffres entre parenthèses, au plus une ligne plus bas, sans chiffre avant. */
    private static final Pattern NOMBRE_ENTRE_PARENTHESES = Pattern.compile(
            "^[^\\d()\\n]{0,80}(?:\\n[^\\d()\\n]{0,80})?\\(\\s*([0-9][0-9 .,\\u00A0\\u202F]*)");
    /**
     * Ce qui peut suivre un nombre seul sur sa ligne : unité, monnaie, ponctuation,
     * trait de tableau. « OH », « OM », « DM » : « DH » mal lu par l'OCR d'un scan.
     */
    private static final Pattern UNITES_SEULES = Pattern.compile(
            "(?i)^(?:\\s|[.,;:)\\]|¦»]|dhs?|oh|om|dm|mad|dirhams?|ttc|ht|eur|€|%)*$");
    /**
     * Décimales détachées par une espace, telles que les rendent l'OCR d'un scan ou
     * l'espacement d'un PDF (remarque MMED du 16/12/2026 : « 2 446 047,2 5 » était
     * lu 2446047.2) : séparateur détaché (« , 25 », « ,2 5 », « ,25 » précédé d'une
     * espace) ou dernier chiffre détaché (« 5 » après « ,2 »). Recollées seulement
     * si la suite est vide, une monnaie ou une ponctuation : « 12,5 3 lots » reste 12.5.
     */
    private static final Pattern DECIMALES_DETACHEES = Pattern.compile(
            "^(?:[ \\u00A0\\u202F]?([.,])[ \\u00A0\\u202F]?(\\d)[ \\u00A0\\u202F]?(\\d)|[ \\u00A0\\u202F](\\d))"
            + "(?=[ \\u00A0\\u202F]*(?:$|\\n|[|()\\[\\].;:]|(?i:dhs?|oh|om|dm|mad|dirhams?|ttc|ht|eur|€)(?!\\p{L})))");
    /**
     * Nombre de tête où l'OCR d'un scan a pu lire la lettre O pour un zéro
     * (« 2 446 O47,25 », « 1 OOO OOO,OO ») : commence par un chiffre ; un O n'en
     * fait partie que s'il n'est pas suivi d'une autre lettre (« 2 Octobre » : non).
     */
    private static final Pattern TETE_CHIFFREE = Pattern.compile(
            "^[+-]?\\d(?:[\\d \\u00A0\\u202F.,]|[Oo](?![\\p{L}&&[^Oo]]))*");
    /**
     * Montant d'un scan dont l'OCR a perdu la première espace de milliers :
     * « 1234 567,89 » pour « 1 234 567,89 ». Reconnu seulement avec des groupes de
     * trois chiffres derrière, deux décimales et rien d'autre qu'une monnaie ou une
     * ponctuation après : « 2026 150 » ou « 1234 567 lots » restent tels quels.
     */
    private static final Pattern MILLIERS_COLLES = Pattern.compile(
            "^(\\d{4,6})((?:[ \\u00A0\\u202F]\\d{3})+[.,]\\d{2})"
            + "(?=[ \\u00A0\\u202F]*(?:$|\\n|[|()\\[\\].;:]|(?i:dhs?|oh|om|dm|mad|dirhams?|ttc|ht|eur|€)(?!\\p{L})))");
    /** Suite d'un montant coupé en fin de ligne : un groupe de trois chiffres en tête de la ligne suivante. */
    private static final Pattern GROUPE_EN_TETE = Pattern.compile(
            "^\\d{3}(?:[ \\u00A0\\u202F]\\d{3})*(?:[.,]\\d{1,2})?(?![\\d.,/])");
    private static final String GUILLEMETS_OUVRANTS = "«\"“";
    private static final String GUILLEMETS_FERMANTS = "»\"”";
    /** Longueur maximale d'un texte entre guillemets. */
    private static final int CITATION_MAX = 400;

    private LectureReperes() {
    }

    /**
     * Cherche la valeur d'un index dans les pages, repère après repère.
     *
     * @param nature   nature de l'index (texte, nombre, date, liste, booléen)
     * @param reperes  repères de l'index, dans leur ordre de priorité
     * @param pages    texte de chaque page, page 1 en tête
     * @param options  valeurs permises d'un index de nature liste
     * @param acceptee contrôle de l'index (le même que pour une saisie)
     * @return la première valeur acceptée, ou {@code null}
     */
    public static ValeurLue chercher(IndexFieldType nature, List<String> reperes, List<String> pages,
                                     List<String> options, Predicate<String> acceptee) {
        if (reperes == null || pages == null) return null;
        for (String repere : reperes) {
            if (estRepereAnnee(repere)) {
                ValeurLue annee = annee(nature, pages, acceptee);
                if (annee != null) return annee;
                continue;
            }
            boolean dessous = estRepereDessous(repere);
            String libelle = dessous ? sansMarqueDessous(repere) : repere;
            Pattern motif = motifDuRepere(libelle);
            if (motif == null) continue;
            boolean numero = MARQUE_NUMERO.matcher(versCle(libelle)).find();
            for (int p = 0; p < pages.size(); p++) {
                // Page entière : un repère peut courir sur deux lignes. Le texte
                // comparable a la même longueur, ses positions valent dans la page.
                String page = compatible(pages.get(p)).replace("\r", "");
                Matcher m = motif.matcher(comparable(page));
                while (m.find()) {
                    String reste = page.substring(m.end());
                    int finLigne = reste.indexOf('\n');
                    String suite = SEPARATEURS_EN_TETE.matcher(finLigne < 0 ? reste : reste.substring(0, finLigne))
                            .replaceFirst("");
                    String apres = SEPARATEURS_EN_TETE.matcher(reste).replaceFirst("");
                    String valeur;
                    if (dessous) {
                        // « Préfixe [dessous] » : la valeur est sous la ligne du préfixe,
                        // le reste de cette ligne est ignoré (numéro de la page de garde).
                        valeur = suite.isBlank() || seuleSurLaLigne(IndexFieldType.TEXTE, suite, true)
                                ? sous(nature, reste, options, numero) : null;
                    } else if (!suite.isBlank()) {
                        valeur = lire(nature, suite, apres, options, numero);
                    } else {
                        String suivante = ligneSuivante(reste);
                        if (suivante == null) {
                            valeur = null;
                        } else if (nature == IndexFieldType.DATE) {
                            // Une date seule, ou une date EN LETTRES qui ouvre la ligne suivante
                            // (« Le Lundi 26 Janvier 2015 à 10h00, … ») ; une date en chiffres
                            // suivie de texte est une ligne de tableau (« 12/03/2026 Livraison… »).
                            valeur = seuleSurLaLigne(nature, suivante, false)
                                    || DATE_EN_LETTRES.matcher(comparable(suivante.strip())).find()
                                    ? date(suivante) : null;
                        } else if (nature != IndexFieldType.TEXTE || numero) {
                            // Cellule de tableau : la valeur est SEULE à la ligne suivante.
                            // Sous un en-tête de colonne, la ligne suivante est une ligne du
                            // tableau (« 1 Prestation … 54 000,00 ») : rien n'y est lu.
                            valeur = seuleSurLaLigne(nature, suivante, numero)
                                    ? lire(nature, suivante, apres, options, numero) : null;
                        } else {
                            // Texte libre : seulement une citation « … » ouverte à la ligne suivante.
                            valeur = citation(suivante, apres);
                        }
                    }
                    if (valeur != null && acceptee.test(valeur)) return new ValeurLue(valeur, p + 1);
                }
            }
        }
        return null;
    }

    /** « [année] », « [Annee] »… : le repère spécial de l'année seule sur sa ligne. */
    static boolean estRepereAnnee(String repere) {
        return repere != null && versCle(repere).equals(versCle(REPERE_ANNEE));
    }

    /** Première année seule sur sa ligne, page après page ; nature nombre ou texte seulement. */
    private static ValeurLue annee(IndexFieldType nature, List<String> pages, Predicate<String> acceptee) {
        if (nature != IndexFieldType.NOMBRE && nature != IndexFieldType.TEXTE) return null;
        for (int p = 0; p < pages.size(); p++) {
            for (String ligne : compatible(pages.get(p)).split("\\R")) {
                Matcher m = ANNEE_SEULE.matcher(ligne);
                if (m.matches() && acceptee.test(m.group(1))) return new ValeurLue(m.group(1), p + 1);
            }
        }
        return null;
    }

    /* ---------------- repère ---------------- */

    /**
     * Motif d'un repère sur le texte {@link #comparable rendu comparable} : mots
     * séparés par des espaces quelconques, « ° » qui peut être lu « o », et pas
     * de lettre collée avant ni après (« Montant » ne se trouve pas dans
     * « Remontant », « N° de marché » pas dans « N° de marchés »).
     */
    static Pattern motifDuRepere(String repere) {
        String cle = versCle(repere).replaceAll("[\\s:]+$", "").strip();
        if (cle.isEmpty()) return null;
        // Un seul mot suivi de deux-points (« Objet : ») : un libellé, pas le mot pris
        // dans un titre (« OBJET DU MARCHE ») ou un en-tête de tableau (« Réf. et objet »).
        boolean libelleSeul = versCle(repere).endsWith(":") && !cle.contains(" ");
        StringBuilder rx = new StringBuilder("(?<![\\p{L}\\p{N}])");
        String[] mots = cle.split("\\s+");
        for (int i = 0; i < mots.length; i++) {
            if (i > 0) rx.append("\\s*");
            StringBuilder mot = new StringBuilder();
            char[] lettres = mots[i].toCharArray();
            for (int j = 0; j < lettres.length; j++) {
                char c = lettres[j];
                boolean dernier = i == mots.length - 1 && j == lettres.length - 1;
                // « n° » final : « N°AAD/… » est un numéro collé ; « no » doit finir un mot (« Notre »).
                if (c == '°') mot.append(dernier ? "\\s*(?:°|o(?![\\p{L}]))" : "\\s*[°o]");
                else mot.append(Pattern.quote(String.valueOf(c)));
            }
            rx.append(mot);
        }
        char fin = cle.charAt(cle.length() - 1);
        if (Character.isLetterOrDigit(fin)) rx.append("(?![\\p{L}])");
        if (libelleSeul) rx.append("(?=[ \\t]*[:;])");
        return Pattern.compile(rx.toString());
    }

    /** Repère réduit à sa forme de comparaison, espaces multiples ramenés à un. */
    private static String versCle(String repere) {
        return comparable(compatible(repere)).replaceAll("\\s+", " ").strip();
    }

    /**
     * Forme de compatibilité (NFKC) : les ligatures des PDF (« ﬁ » de
     * « Bénéﬁciaire ») redeviennent des lettres, « Nº » devient « No », les
     * formes de présentation arabes leurs lettres de base. Appliquée au texte
     * AVANT la recherche : la valeur lue en garde le bénéfice.
     */
    static String compatible(String s) {
        // Marques de sens d'écriture posées par l'OCR autour d'un texte arabe : retirées.
        return s == null ? "" : BIDI.matcher(Normalizer.normalize(s, Normalizer.Form.NFKC)).replaceAll("");
    }

    private static final Pattern BIDI = Pattern.compile("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\u061C]");

    /**
     * Texte comparable, <b>de même longueur</b> que l'original (les positions
     * trouvées valent dans les deux) : sans accents, en minuscules, « º » et
     * « ˚ » lus « ° », apostrophes et espaces insécables unifiés.
     */
    static String comparable(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            char base = c;
            if (c > 0x7F) {
                String d = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
                if (!d.isEmpty() && Character.isLetter(d.charAt(0))) base = d.charAt(0);
            }
            base = switch (base) {
                case 'º', '˚' -> '°';
                case '’', 'ʼ', '‘', '`' -> '\'';
                case ' ', ' ' -> ' ';
                default -> Character.toLowerCase(base);
            };
            sb.append(base);
        }
        return sb.toString();
    }

    /** Première ligne non vide après celle du repère (deux au plus). */
    private static String ligneSuivante(String reste) {
        String[] lignes = reste.split("\n", -1);
        for (int i = 1; i < lignes.length && i <= 2; i++) {
            if (!lignes[i].isBlank()) return SEPARATEURS_EN_TETE.matcher(lignes[i]).replaceFirst("");
        }
        return null;
    }

    /* ---------------- valeur ---------------- */

    /**
     * @param suite  fin de la ligne du repère (ou ligne suivante)
     * @param apres  tout le texte qui suit le repère : guillemets et parenthèses peuvent passer à la ligne
     */
    static String lire(IndexFieldType nature, String suite, String apres, List<String> options, boolean numero) {
        String s = suite.strip();
        if (s.isEmpty()) return null;
        return switch (nature) {
            case DATE -> date(s);
            case NOMBRE -> {
                String n = nombre(s);
                if (n == null) yield nombreEntreParentheses(apres);
                String recolle = nombreCoupe(s, apres);
                yield recolle != null ? recolle : n;
            }
            case LISTE -> option(s, options);
            case BOOLEEN -> booleen(s);
            case TEXTE -> numero ? identifiant(s) : citationOuTexte(s, apres);
        };
    }

    /* ---------------- valeur sous le préfixe, texte sur plusieurs lignes ---------------- */

    /** Marque d'un repère dont la valeur est SOUS sa ligne : « MARCHE N° [dessous] ». */
    static final String MARQUE_DESSOUS = "[dessous]";

    static boolean estRepereDessous(String repere) {
        return repere != null && versCle(repere).endsWith(MARQUE_DESSOUS);
    }

    private static String sansMarqueDessous(String repere) {
        String r = repere.strip();
        int i = r.toLowerCase(java.util.Locale.ROOT).lastIndexOf("[dessous]");
        return i < 0 ? r : r.substring(0, i).strip();
    }

    /**
     * Valeur placée sous la ligne du préfixe (page de garde d'un marché :
     * « MARCHE N° 04/MF/26 » puis l'objet sur une à quatre lignes, puis
     * « PROVINCE DE DEMO »). Texte : les lignes qui suivent, jusqu'à une ligne
     * d'arrêt ; autre nature : la première ligne non vide. Sous un titre qui
     * n'est pas lui-même un numéro (« Ordre de Virement »), une ligne qui
     * s'ouvre sur une référence (« 345/OV/DEMO/2026 Nador, le 12/03/2026 »)
     * donne cette référence seule.
     *
     * @param numero le préfixe se termine par une marque de numéro (« MARCHE N° »)
     */
    static String sous(IndexFieldType nature, String reste, List<String> options, boolean numero) {
        String[] lignes = reste.split("\n", -1);
        int i = 1;
        // Lignes vides et débris de numérisation (moins de quatre lettres : « es », « * ») sautés.
        while (i < lignes.length && i <= 4 && lignes[i].codePoints().filter(Character::isLetter).count() < 4
                && (numero || reference(lignes[i]) == null)) i++;
        if (i >= lignes.length || lignes[i].isBlank()) return null;
        String premiere = SEPARATEURS_EN_TETE.matcher(lignes[i]).replaceFirst("").strip();
        if (nature != IndexFieldType.TEXTE) return lire(nature, premiere, premiere, options, false);
        if (!numero) {
            String reference = reference(premiere);
            if (reference != null) return reference;
        }
        // Sous un numéro de page de garde : un titre en majuscules, pas la suite d'une
        // phrase (« MED/2025 est réceptionnée… ») ni la ligne du numéro elle-même.
        if (ligneDArret(premiere) || !enMajuscules(premiere)
                || premierMot(premiere).chars().anyMatch(Character::isDigit)) return null;
        StringBuilder suite = new StringBuilder();
        for (int j = i + 1; j < lignes.length; j++) suite.append(lignes[j]).append('\n');
        return texteSurLignes(premiere, suite.toString(), true);
    }

    /**
     * Référence complète qui ouvre une ligne : au moins deux barres et une lettre
     * (« 345/OV/DEMO/2026 »). Ni une date (« 12/03/2026 »), ni la fin coupée d'un
     * numéro dans une phrase (« MED/2025 est réceptionnée… »).
     */
    private static String reference(String ligne) {
        String id = identifiant(SEPARATEURS_EN_TETE.matcher(ligne).replaceFirst(""));
        if (id == null || id.chars().filter(c -> c == '/').count() < 2) return null;
        return id.chars().anyMatch(Character::isLetter) ? id : null;
    }

    /**
     * Texte libre qui continue sur les lignes suivantes : l'objet d'un marché
     * (« ENTRETIEN DES ESPACES VERTS ET DES » / « ALLEES DU PARC
     * FICTIF DES DUNES »). Une ligne en majuscules continue une valeur en
     * majuscules ; une ligne qui commence par une minuscule continue une phrase
     * jusqu'à son point. Arrêt : ligne vide, colonne (grand blanc), libellé
     * (« Montant du marché : »), titre ou ligne d'arrêt (« PROVINCE DE DEMO »,
     * « ARTICLE 2 », année seule), quatre lignes au plus.
     */
    static String texteSurLignes(String premiere, String suivantes, boolean sousPrefixe) {
        String t = texte(premiere);
        if (t == null) return null;
        boolean coupee = GRAND_BLANC.matcher(premiere.strip()).find()
                || CLAUSE.matcher(comparable(compatible(premiere))).find();
        if (coupee || t.endsWith(".") || suivantes == null) return t;
        boolean majuscules = enMajuscules(t);
        StringBuilder v = new StringBuilder(t);
        String[] lignes = suivantes.split("\n", -1);
        int ajoutees = 0;
        for (int i = sousPrefixe ? 0 : 1; i < lignes.length && ajoutees < 4; i++) {
            // Débris en tête de ligne (trait de cadre « | », « ° », « ; ») retirés.
            String l = DEBRIS_EN_TETE.matcher(lignes[i].strip()).replaceFirst("");
            if (l.isEmpty() || GRAND_BLANC.matcher(l).find() || ligneDArret(l)) break;
            if (majuscules) {
                if (!enMajuscules(l)) break;
            } else if (!Character.isLowerCase(l.codePointAt(0))) {
                break;
            }
            int point = majuscules ? -1 : l.indexOf('.');
            v.append(' ').append(point >= 0 ? l.substring(0, point) : l);
            ajoutees++;
            if (point >= 0) break;
        }
        String r = texte(v.toString());
        return r == null ? t : r;
    }

    private static final Pattern DEBRIS_EN_TETE = Pattern.compile("^[^\\p{L}\\p{N}«\"“'’(]+");

    /** Lettres majuscules à 80 % au moins (quatre lettres au moins). */
    private static boolean enMajuscules(String s) {
        long lettres = s.codePoints().filter(Character::isLetter).count();
        long maj = s.codePoints().filter(Character::isUpperCase).count();
        return lettres >= 4 && maj * 5 >= lettres * 4;
    }

    /** Ligne qui n'appartient pas à une valeur : titre, libellé, province, année seule. */
    private static final Pattern ARRET = Pattern.compile(
            "^(?:[-–—\\s]*province\\b|article\\b|chapitre\\b|sommaire\\b|montant\\b|derniere page|page\\s*\\d"
            + "|reglement de (?:la )?consultation|cahier des|marche\\s*n|appel d.offres|n\\s*°|\\(?\\s*cps\\b|\\(?\\s*rc\\b"
            + "|(?:19|20)\\d{2}\\s*$|\\d{1,2}\\s*/\\s*\\d{1,3}\\s*$)");

    private static boolean ligneDArret(String ligne) {
        String c = comparable(compatible(ligne)).strip();
        if (ARRET.matcher(c).find()) return true;
        int deuxPoints = c.indexOf(':');
        return deuxPoints > 0 && deuxPoints < 40;
    }

    /** « Cent Mille Dirhams (100.000,00 DH) » : les chiffres entre parenthèses, si aucun chiffre ne les précède. */
    static String nombreEntreParentheses(String apres) {
        Matcher m = NOMBRE_ENTRE_PARENTHESES.matcher(apres == null ? "" : apres);
        return m.find() ? nombre(m.group(1).strip()) : null;
    }

    /** Texte entre guillemets, jusqu'au guillemet fermant (lignes jointes) ; sinon {@link #texte}. */
    static String citationOuTexte(String s, String apres) {
        String cite = citation(s, apres);
        if (cite != null) return cite;
        int finLigne = apres == null ? -1 : apres.indexOf('\n');
        return texteSurLignes(s, finLigne < 0 ? null : apres.substring(finLigne + 1), true);
    }

    /** Citation ouverte en tête de {@code s} et fermée dans {@code apres}, sinon {@code null}. */
    static String citation(String s, String apres) {
        String t = s == null ? "" : s.strip();
        if (t.isEmpty() || apres == null) return null;
        int type = GUILLEMETS_OUVRANTS.indexOf(t.charAt(0));
        if (type < 0) return null;
        int debut = apres.indexOf(t.charAt(0));
        int fin = debut < 0 ? -1 : apres.indexOf(GUILLEMETS_FERMANTS.charAt(type), debut + 1);
        if (fin <= debut || fin - debut > CITATION_MAX) return null;
        String cite = apres.substring(debut + 1, fin).replaceAll("\\s+", " ").strip();
        cite = PONCTUATION_FINALE.matcher(GUILLEMETS_EN_TETE.matcher(cite).replaceFirst("")).replaceFirst("");
        return cite.isEmpty() ? null : borne(cite);
    }

    /**
     * La ligne ne porte que la valeur (cellule de tableau sous son libellé) : un
     * nombre et son unité, une date, un identifiant ; une liste ou un oui / non
     * se lisent en tête de ligne comme avant.
     */
    static boolean seuleSurLaLigne(IndexFieldType nature, String ligne, boolean numero) {
        String t = ligne.strip();
        return switch (nature) {
            case NOMBRE -> {
                if (NOMBRE_ENTRE_PARENTHESES.matcher(t).find()) yield true;   // « (100.000,00 DH) »
                t = chiffres(t);
                Matcher m = NOMBRE.matcher(t);
                yield m.find() && UNITES_SEULES.matcher(t.substring(m.end())).matches();
            }
            case DATE -> {
                String c = comparable(t);
                for (Pattern p : List.of(DATE_JJ_MM_AAAA, DATE_AAAA_MM_JJ, DATE_EN_LETTRES)) {
                    Matcher m = p.matcher(c);
                    if (m.find()) yield PONCTUATION_FINALE.matcher(c.substring(m.end())).replaceFirst("").isBlank();
                }
                yield false;
            }
            case TEXTE -> {
                if (!numero) yield false;
                // Le numéro occupe toute la ligne : autant de mots lus que de mots écrits
                // (le numéro lu peut être corrigé : « 07/AO0/MF/25 » donne « 07/AOO/MF/25 »).
                String id = identifiant(t);
                yield id != null && id.split(" ").length
                        == PONCTUATION_FINALE.matcher(t).replaceFirst("").strip().split("\\s+").length;
            }
            case LISTE, BOOLEEN -> true;
        };
    }

    /**
     * Montant coupé en fin de ligne à son espace de milliers : « 744 » termine la
     * ligne, « 000,80 DH TTC » ouvre la suivante. Recollé seulement si la ligne
     * suivante commence par un groupe de trois chiffres.
     */
    static String nombreCoupe(String s, String apres) {
        String t = s.strip();
        Matcher m = NOMBRE.matcher(t);
        if (apres == null || !m.find() || !t.substring(m.end()).isBlank()) return null;
        int i = apres.indexOf(t);
        int finLigne = i < 0 ? -1 : apres.indexOf('\n', i + t.length());
        if (finLigne < 0) return null;
        String suivante = apres.substring(finLigne + 1);
        int fin = suivante.indexOf('\n');
        suivante = (fin < 0 ? suivante : suivante.substring(0, fin)).strip();
        if (GROUPE_EN_TETE.matcher(suivante).find()) return nombre(t + " " + suivante);
        // « 2 446 047,2 » en fin de ligne, « 5 DH » en tête de la suivante
        String joint = t + " " + suivante;
        return t.matches(".*\\d[.,]\\d") && !chiffres(joint).equals(joint) ? nombre(joint) : null;
    }

    /** Chiffres d'un scan ou d'un PDF remis d'aplomb : O lu pour un zéro, décimales détachées recollées. */
    static String chiffres(String s) {
        String t = s;
        Matcher o = TETE_CHIFFREE.matcher(t);
        if (o.find() && o.group().matches(".*[Oo].*")) t = o.group().replaceAll("[Oo]", "0") + t.substring(o.end());
        Matcher c = MILLIERS_COLLES.matcher(t);
        if (c.find()) {                                   // « 1234 567,89 » : « 1 234 567,89 »
            String tete = c.group(1);
            StringBuilder groupes = new StringBuilder(tete);
            for (int i = tete.length() - 3; i > 0; i -= 3) groupes.insert(i, ' ');
            t = groupes + c.group(2) + t.substring(c.end());
        }
        Matcher m = NOMBRE.matcher(t);
        if (!m.find()) return t;
        String brut = m.group();
        String reste = t.substring(m.end());
        Matcher d = DECIMALES_DETACHEES.matcher(reste);
        if (!d.find()) return t;
        if (d.group(4) != null) {                         // « …,2 5 » : le dernier chiffre détaché
            return brut.matches(".*\\d[.,]\\d") ? brut + d.group(4) + reste.substring(d.end()) : t;
        }
        if (brut.matches(".*[.,]\\d{1,2}")) return t;    // décimales déjà lues
        return brut + d.group(1) + d.group(2) + d.group(3) + reste.substring(d.end());
    }

    /** Date en tête de la suite, en AAAA-MM-JJ ; une date impossible (31/02) n'est pas lue. */
    static String date(String s) {
        String c = comparable(s);
        Matcher m = DATE_JJ_MM_AAAA.matcher(c);
        if (m.find()) return iso(m.group(3), m.group(2), m.group(1));
        m = DATE_AAAA_MM_JJ.matcher(c);
        if (m.find()) return iso(m.group(1), m.group(2), m.group(3));
        m = DATE_EN_LETTRES.matcher(c);
        if (m.find()) {
            Integer mois = mois(m.group(2));
            if (mois != null) return iso(m.group(3), String.valueOf(mois), m.group(1));
        }
        return null;
    }

    /**
     * Mois écrit en lettres, sans accent : exact, ou à une lettre près d'un seul
     * mois (« javier », « septembe ») ; un mot coupé par l'OCR est recollé
     * (« ao t »). Deux mois aussi proches l'un que l'autre : rien (on ne devine pas).
     */
    static Integer mois(String mot) {
        String m = mot.replace(" ", "");
        if (MOIS.containsKey(m)) return MOIS.get(m);
        // Mot entier : 4 lettres au moins ; mot recollé (« ao t ») : 3.
        if (m.length() < (mot.contains(" ") ? 3 : 4)) return null;
        Integer trouve = null;
        for (Map.Entry<String, Integer> e : MOIS.entrySet()) {
            if (distance(m, e.getKey()) <= 1) {
                if (trouve != null) return null;
                trouve = e.getValue();
            }
        }
        return trouve;
    }

    /** Distance d'édition (insertion, suppression, substitution). */
    private static int distance(String a, String b) {
        int[] prec = new int[b.length() + 1], cour = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prec[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cour[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int sub = prec[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
                cour[j] = Math.min(sub, Math.min(prec[j] + 1, cour[j - 1] + 1));
            }
            int[] t = prec; prec = cour; cour = t;
        }
        return prec[b.length()];
    }

    private static String iso(String annee, String mois, String jour) {
        try {
            return LocalDate.of(Integer.parseInt(annee), Integer.parseInt(mois), Integer.parseInt(jour)).toString();
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
    }

    /**
     * Nombre en tête de la suite, écrit sans séparateur de milliers, point
     * décimal, décimales nulles retirées : « 184 500,00 DH » donne 184500,
     * « 1.250,50 » donne 1250.50. Refus : nombre collé à « / » ou « - » suivis
     * d'un chiffre (« 12/2025 » n'est pas un nombre), séparateur unique suivi
     * de trois chiffres (« 184.500 » : milliers ou décimales ? on ne devine pas).
     * Les chiffres d'un scan ou d'un PDF sont d'abord remis d'aplomb ({@link #chiffres}).
     */
    static String nombre(String s) {
        s = chiffres(s);
        Matcher m = NOMBRE.matcher(s);
        if (!m.find()) return null;
        String brut = m.group();
        String reste = s.substring(m.end());
        if (reste.matches("^(?:[/\\-.,]\\d|\\d).*")) return null;
        String signe = brut.startsWith("-") ? "-" : "";
        String n = brut.replaceAll("^[+-]", "");
        boolean espaces = n.matches(".*[ \\u00A0\\u202F].*");
        n = n.replaceAll("[ \\u00A0\\u202F]", "");
        int points = n.length() - n.replace(".", "").length();
        int virgules = n.length() - n.replace(",", "").length();
        String entier, decimales = "";
        if (points > 0 && virgules > 0) {
            char dec = n.lastIndexOf(',') > n.lastIndexOf('.') ? ',' : '.';
            char mil = dec == ',' ? '.' : ',';
            n = n.replace(String.valueOf(mil), "");
            int i = n.indexOf(dec);
            entier = n.substring(0, i);
            decimales = n.substring(i + 1);
        } else if (points + virgules > 1) {
            entier = n.replaceAll("[.,]", "");           // 1.234.567 ou 1,234,567 : milliers
        } else if (points + virgules == 1) {
            int i = Math.max(n.indexOf('.'), n.indexOf(','));
            String apres = n.substring(i + 1);
            if (!espaces && apres.length() == 3) return null; // 184.500 / 184,500 : ambigu
            entier = n.substring(0, i);
            decimales = apres;
        } else {
            entier = n;
        }
        if (entier.isEmpty()) return null;
        String resultat = signe + entier;
        if (!decimales.isEmpty() && !decimales.matches("0+")) resultat += "." + decimales;
        return resultat;
    }

    /** Valeur de la liste écrite en tête de la suite (la plus longue d'abord : « Clos » ≠ « Clos partiel »). */
    static String option(String s, List<String> options) {
        if (options == null) return null;
        String c = comparable(s);
        List<String> triees = new ArrayList<>(options);
        triees.sort(Comparator.comparingInt(String::length).reversed());
        for (String o : triees) {
            String co = comparable(o.strip());
            if (co.isEmpty() || !c.startsWith(co)) continue;
            if (c.length() == co.length() || !Character.isLetterOrDigit(c.charAt(co.length()))) return o.strip();
        }
        return null;
    }

    static String booleen(String s) {
        String mot = premierMot(comparable(s));
        return switch (mot) {
            case "oui", "vrai" -> "oui";
            case "non", "faux" -> "non";
            default -> null;
        };
    }

    /**
     * Après un repère de numéro : un identifiant qui contient un chiffre (« 12/2025 »,
     * « BC-2026-0418 ») et dont le premier mot porte un chiffre ou une barre ; les
     * mots suivants qui portent une barre en font partie
     * (« 07/AOO/MARCHICA MED/2026 »), un mot sans barre l'arrête (« 12/2025 du … »).
     */
    static String identifiant(String s) {
        String[] mots = barres(s.strip()).split(" ", -1);
        // Un identifiant commence au repère : « N° de facture » lu « N°defacture FT-917/2026 »
        // ne donne pas « defacture FT-917/2026 ».
        if (mots[0].chars().noneMatch(c -> Character.isDigit(c) || c == '/')) return null;
        StringBuilder id = new StringBuilder(mots[0]);
        for (int i = 1; i < mots.length && !mots[i].isEmpty() && mots[i].contains("/"); i++) {
            id.append(' ').append(mots[i]);
        }
        String r = PONCTUATION_FINALE.matcher(id.toString()).replaceFirst("");
        // Un numéro porte une barre, un tiret ou deux chiffres : « 0e » lu dans une ligne abîmée n'en est pas un.
        if (r.length() < 2 || !(r.contains("/") || r.contains("-") || r.chars().filter(Character::isDigit).count() >= 2)) {
            return null;
        }
        return r.chars().anyMatch(Character::isDigit) ? anneeDetachee(premierSegment(zerosEtO(r))) : null;
    }

    /**
     * Numéro à barres dont la dernière barre est tombée à la lecture : « 07/AOO/MF26 »
     * est « 07/AOO/MF/26 » (lettres puis année sur deux chiffres, en fin de numéro).
     */
    private static String anneeDetachee(String id) {
        return id.contains("/") ? id.replaceFirst("(?<=/)(\\p{Lu}{2,})(\\d{2})$", "$1/$2") : id;
    }

    /**
     * Crochet, barre verticale ou accolade lus par l'OCR à la place d'une barre
     * oblique entre deux segments d'un numéro : « 04[MF/26 » est « 04/MF/26 ».
     */
    private static String barres(String s) {
        return s.replaceAll("(?<=[\\p{L}\\p{N}])[\\[\\]|{}](?=[\\p{L}\\p{N}])", "/");
    }

    /**
     * Premier segment d'un numéro de marché ou d'appel d'offres : un nombre.
     * O, I et l y sont des chiffres mal lus (« OI/SOCIETE FICTIVE/2019 » : « 01/… »).
     */
    static String premierSegment(String id) {
        Matcher m = Pattern.compile("^([0-9OoIl]{1,4})(?=/)").matcher(id);
        if (!m.find() || m.group(1).chars().noneMatch(c -> c == '0' || c == 'O' || c == 'o' || Character.isDigit(c))) {
            return id;
        }
        String n = m.group(1).replaceAll("[Oo]", "0").replaceAll("[Il]", "1");
        return n + id.substring(m.end());
    }

    /** Segment d'identifiant : lettres et chiffres entre deux séparateurs (« / », « - », espace…). */
    private static final Pattern SEGMENT = Pattern.compile("[\\p{L}\\p{N}]+");

    /**
     * Lettre O et chiffre 0 que l'OCR d'un scan confond dans un identifiant
     * (remarque MMED du 16/12/2026 : erreurs sur les valeurs à « / ») : un
     * segment en majuscules dont les seuls chiffres sont des 0 est un mot
     * (« AO0 », « A00 » : « AOO », appel d'offres ouvert) ; un segment de
     * chiffres dont les seules lettres sont des O est un nombre (« 2O26 » :
     * « 2026 »). Les autres segments restent tels quels (« CT », « 059 », « B2 »).
     */
    static String zerosEtO(String id) {
        Matcher m = SEGMENT.matcher(id);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String seg = m.group();
            String lettres = seg.replaceAll("\\P{L}", ""), chiffres = seg.replaceAll("\\P{N}", "");
            if (!lettres.isEmpty() && !chiffres.isEmpty()) {
                if (chiffres.matches("0+") && lettres.equals(lettres.toUpperCase(java.util.Locale.ROOT))) {
                    seg = seg.replace('0', 'O').replaceAll("O{3,}", "OO");
                } else if (lettres.matches("[Oo]+")) {
                    seg = seg.replaceAll("[Oo]", "0");
                }
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(seg));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * Texte libre : la suite de la ligne jusqu'à un grand blanc (colonne suivante),
     * bornée. Une suite qui commence par un point ou une virgule n'est pas une
     * valeur : le repère est tombé au milieu d'une phrase (« l'objet du marché. Ces… »).
     */
    static String texte(String s) {
        String t = GRAND_BLANC.split(s, 2)[0].strip();
        if (!t.isEmpty() && ".,;)".indexOf(t.charAt(0)) >= 0) return null;
        // Ligne de sommaire (« OBJET DU MARCHE ........ 4 ») ou suite d'un titre
        // (« ARTICLE 1 : OBJET DU MARCHE ») : le repère n'annonce pas une valeur.
        if (POINTILLES.matcher(t).find() || SUITE_DE_TITRE.matcher(comparable(compatible(t))).matches()) return null;
        // Un seul mot de lettres et de barres (« ABC/DE/FGH ») : des sigles, pas un texte
        // libre ; avec un chiffre (« 15/2025 »), c'est un numéro et il reste.
        if (!t.strip().contains(" ") && t.indexOf('/') > 0 && t.chars().noneMatch(Character::isDigit)) return null;
        Matcher clause = CLAUSE.matcher(comparable(t));
        if (clause.find() && clause.start() > 0) t = t.substring(0, clause.start());
        t = DEBRIS_FINAL.matcher(t).replaceFirst("");
        t = PONCTUATION_FINALE.matcher(GUILLEMETS_EN_TETE.matcher(t).replaceFirst("")).replaceFirst("");
        return t.isEmpty() ? null : borne(t);
    }

    /**
     * Clause qui suit le nom d'une partie dans un contrat : « ORIENTAL GÉNIE CIVIL
     * SA, représentée par son gérant », « …, sise à Nador », « …, au capital de… »,
     * « …, inscrite au registre du commerce ».
     * Le texte lu s'arrête à la virgule (recherche sur le texte comparable).
     */
    private static final Pattern CLAUSE = Pattern.compile(
            ",\\s*(?:represente(?:e|s|es)?\\s+par|agissant\\s|sise?s?\\s+(?:a|au)\\s|dont\\s+le\\s+siege"
            + "|ayant\\s+son\\s+siege|au\\s+capital|immatricule|inscrite?s?\\s+au|domicilie)"
            + "|\\s+en\\s+vertu\\s+des?\\s+pouvoirs");
    /** Points de conduite d'un sommaire : « OBJET DU MARCHE ........ 4 », « … … ». */
    private static final Pattern POINTILLES = Pattern.compile("\\.{4,}|…{2,}|(?:\\.\\s){3,}");
    /**
     * Fin d'un titre après le repère « Objet » : « DU MARCHE », « DE L'APPEL D'OFFRES »,
     * « DU CONTRAT D'ARCHITECTE » — trois mots au plus, ouverts par du / de / des.
     */
    private static final Pattern SUITE_DE_TITRE = Pattern.compile(
            "^(?:du|de|des|d')\\s*(?:l'|la\\s+)?\\S+(?:\\s+\\S+){0,2}$");
    /**
     * Débris de numérisation en fin de ligne : ponctuation isolée suivie d'une ou
     * deux marques (« CT-26-059 ; ê », « … . Ë »). Deux majuscules ou chiffres
     * ASCII restent (« … ; B2 » est peut-être une valeur).
     */
    private static final Pattern DEBRIS_FINAL = Pattern.compile(
            "(?:\\s+[;:,.·•*]+)+(?:\\s+(?![A-Z0-9]{1,2}\\s*$)\\S{1,2})?\\s*$");

    /** Coupe au dernier mot entier avant {@link #TEXTE_MAX} caractères. */
    private static String borne(String t) {
        if (t.length() <= TEXTE_MAX) return t;
        int coupe = t.lastIndexOf(' ', TEXTE_MAX);
        return t.substring(0, coupe > 0 ? coupe : TEXTE_MAX).strip();
    }

    private static String premierMot(String s) {
        String[] mots = s.strip().split("\\s+", 2);
        return mots.length == 0 ? "" : mots[0];
    }
}
