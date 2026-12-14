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
 *   <li>la valeur est ce qui <b>suit</b> le repère sur la même ligne, après
 *       « : », « - » ou des espaces ; si la ligne s'arrête au repère (cellule
 *       de tableau), la ligne suivante est lue, sauf pour un texte libre ;</li>
 *   <li>elle est lue selon la nature de l'index : date (« 30/11/2026 »,
 *       « 2026-11-30 », « 30 novembre 2026 »), nombre (« 184 500,00 DH » donne
 *       184500), valeur d'une liste, oui / non, texte : après un repère de
 *       numéro (« n° », « réf. »), un seul mot qui contient un chiffre ; sinon
 *       la suite de la ligne jusqu'à un grand blanc ;</li>
 *   <li>chaque valeur passe le contrôle de l'index ; refusée, la recherche
 *       continue (occurrence suivante, puis repère suivant) ;</li>
 *   <li>rien de sûr : {@code null}. La GED ne devine jamais — une écriture
 *       ambiguë (« 184.500 ») reste à saisir.</li>
 * </ul>
 */
public final class LectureReperes {

    /** Valeur lue et page où elle a été trouvée (1 pour la première). */
    public record ValeurLue(String valeur, int page) {
    }

    /** Longueur maximale d'un texte libre lu après un repère. */
    static final int TEXTE_MAX = 120;

    private static final Pattern SEPARATEURS_EN_TETE = Pattern.compile("^[\\s:=\\-–—]+");
    private static final Pattern GRAND_BLANC = Pattern.compile("\\s{3,}|\\t");
    private static final Pattern PONCTUATION_FINALE = Pattern.compile("[\\s.,;:)\\]]+$");
    private static final Pattern MARQUE_NUMERO = Pattern.compile(
            "(?:\\bn\\s*°|\\bno\\.?|\\bnum(?:ero)?\\.?|\\bref(?:erence)?\\.?|\\bn\\s*°\\s*de\\s+ref(?:erence)?\\.?)$");

    private static final Pattern DATE_JJ_MM_AAAA = Pattern.compile(
            "^(\\d{1,2})\\s*[/.\\-]\\s*(\\d{1,2})\\s*[/.\\-]\\s*(\\d{4})(?!\\d)");
    private static final Pattern DATE_AAAA_MM_JJ = Pattern.compile("^(\\d{4})[/.\\-](\\d{1,2})[/.\\-](\\d{1,2})(?!\\d)");
    private static final Pattern DATE_EN_LETTRES = Pattern.compile(
            "^(?:le\\s+)?(\\d{1,2})(?:er)?\\s+(janvier|fevrier|mars|avril|mai|juin|juillet|aout|septembre|octobre"
                    + "|novembre|decembre)\\s+(\\d{4})(?!\\d)");
    private static final Map<String, Integer> MOIS = Map.ofEntries(
            Map.entry("janvier", 1), Map.entry("fevrier", 2), Map.entry("mars", 3), Map.entry("avril", 4),
            Map.entry("mai", 5), Map.entry("juin", 6), Map.entry("juillet", 7), Map.entry("aout", 8),
            Map.entry("septembre", 9), Map.entry("octobre", 10), Map.entry("novembre", 11), Map.entry("decembre", 12));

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
            Pattern motif = motifDuRepere(repere);
            if (motif == null) continue;
            boolean numero = MARQUE_NUMERO.matcher(versCle(repere)).find();
            for (int p = 0; p < pages.size(); p++) {
                String page = compatible(pages.get(p));
                String[] lignes = page.split("\\R", -1);
                for (int l = 0; l < lignes.length; l++) {
                    String originale = lignes[l];
                    Matcher m = motif.matcher(comparable(originale));
                    while (m.find()) {
                        String suite = SEPARATEURS_EN_TETE.matcher(originale.substring(m.end())).replaceFirst("");
                        String valeur;
                        if (!suite.isBlank()) {
                            valeur = lire(nature, suite, options, numero);
                        } else if (nature != IndexFieldType.TEXTE || numero) {
                            // Cellule de tableau : la valeur est à la ligne suivante.
                            String suivante = ligneSuivante(lignes, l);
                            valeur = suivante == null ? null : lire(nature, suivante, options, numero);
                        } else {
                            valeur = null;
                        }
                        if (valeur != null && acceptee.test(valeur)) return new ValeurLue(valeur, p + 1);
                    }
                }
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
        StringBuilder rx = new StringBuilder("(?<![\\p{L}\\p{N}])");
        String[] mots = cle.split("\\s+");
        for (int i = 0; i < mots.length; i++) {
            if (i > 0) rx.append("\\s*");
            StringBuilder mot = new StringBuilder();
            for (char c : mots[i].toCharArray()) {
                if (c == '°') mot.append("\\s*[°o]");
                else mot.append(Pattern.quote(String.valueOf(c)));
            }
            rx.append(mot);
        }
        rx.append("(?![\\p{L}])");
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
        return s == null ? "" : Normalizer.normalize(s, Normalizer.Form.NFKC);
    }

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

    private static String ligneSuivante(String[] lignes, int depuis) {
        for (int i = depuis + 1; i < lignes.length && i <= depuis + 2; i++) {
            if (!lignes[i].isBlank()) return SEPARATEURS_EN_TETE.matcher(lignes[i]).replaceFirst("");
        }
        return null;
    }

    /* ---------------- valeur ---------------- */

    static String lire(IndexFieldType nature, String suite, List<String> options, boolean numero) {
        String s = suite.strip();
        if (s.isEmpty()) return null;
        return switch (nature) {
            case DATE -> date(s);
            case NOMBRE -> nombre(s);
            case LISTE -> option(s, options);
            case BOOLEEN -> booleen(s);
            case TEXTE -> numero ? identifiant(s) : texte(s);
        };
    }

    /** Date en tête de la suite, en AAAA-MM-JJ ; une date impossible (31/02) n'est pas lue. */
    static String date(String s) {
        String c = comparable(s);
        Matcher m = DATE_JJ_MM_AAAA.matcher(c);
        if (m.find()) return iso(m.group(3), m.group(2), m.group(1));
        m = DATE_AAAA_MM_JJ.matcher(c);
        if (m.find()) return iso(m.group(1), m.group(2), m.group(3));
        m = DATE_EN_LETTRES.matcher(c);
        if (m.find()) return iso(m.group(3), String.valueOf(MOIS.get(m.group(2))), m.group(1));
        return null;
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
     */
    static String nombre(String s) {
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

    /** Après un repère de numéro : un seul mot, qui doit contenir un chiffre (« 12/2025 », « BC-2026-0418 »). */
    static String identifiant(String s) {
        String mot = PONCTUATION_FINALE.matcher(premierMot(s)).replaceFirst("");
        return mot.chars().anyMatch(Character::isDigit) ? mot : null;
    }

    /** Texte libre : la suite de la ligne jusqu'à un grand blanc (colonne suivante), bornée. */
    static String texte(String s) {
        String t = GRAND_BLANC.split(s, 2)[0].strip();
        t = PONCTUATION_FINALE.matcher(t).replaceFirst("");
        if (t.length() > TEXTE_MAX) {
            int coupe = t.lastIndexOf(' ', TEXTE_MAX);
            t = t.substring(0, coupe > 0 ? coupe : TEXTE_MAX).strip();
        }
        return t.isEmpty() ? null : t;
    }

    private static String premierMot(String s) {
        String[] mots = s.strip().split("\\s+", 2);
        return mots.length == 0 ? "" : mots[0];
    }
}
