package com.ipt.ged.common;

import java.text.Normalizer;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * Code généré à partir d'un nom (évolution MMED du 14/12/2026) : le code d'un
 * type de document, d'un espace ou d'un dossier n'est plus à saisir.
 *
 * <p>« Décompte » donne {@code DECOMPTE} ; « 01.MM.25 BET-LOTIS-PORT » donne
 * {@code 01-MM-25-BET-LOTIS-PORT} : accents retirés, majuscules, toute autre
 * suite de caractères remplacée par un tiret. Un nom sans lettre latine ni
 * chiffre (en arabe par exemple) prend le code de repli. Un code déjà pris
 * reçoit un suffixe {@code -2}, {@code -3}… Le code reste modifiable ensuite.</p>
 */
public final class CodeAutomatique {

    /** Longueur maximale d'un code généré (la colonne en admet 255). */
    static final int LONGUEUR_MAX = 60;

    private CodeAutomatique() {
    }

    /**
     * @param nom      nom ou libellé saisi
     * @param repli    code de base quand le nom n'en donne aucun (ex. {@code TYPE}, {@code DOSSIER})
     * @param dejaPris vrai si le code est déjà utilisé (comparaison sans casse côté appelant)
     */
    public static String depuisNom(String nom, String repli, Predicate<String> dejaPris) {
        String base = normaliser(nom);
        if (base.isEmpty()) base = repli;
        if (!dejaPris.test(base)) return base;
        for (int i = 2; i < 100_000; i++) {
            String suffixe = "-" + i;
            String code = tronquer(base, LONGUEUR_MAX - suffixe.length()) + suffixe;
            if (!dejaPris.test(code)) return code;
        }
        throw new IllegalStateException("Aucun code libre pour « " + nom + " »");
    }

    /** Vrai si le code saisi est vide : il sera alors généré (création) ou gardé (modification). */
    public static boolean absent(String code) {
        return code == null || code.isBlank();
    }

    static String normaliser(String nom) {
        if (nom == null) return "";
        String s = Normalizer.normalize(nom, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        s = s.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "-").replaceAll("^-+|-+$", "");
        return tronquer(s, LONGUEUR_MAX);
    }

    private static String tronquer(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max).replaceAll("-+$", "");
    }
}
