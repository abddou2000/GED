package com.ipt.ged.support;

import java.util.UUID;

/** Mots de recherche des tests, uniques d'un test à l'autre. */
public final class Mots {

    private Mots() {
    }

    /**
     * Racine suivie de 32 lettres tirées d'un UUID : les chiffres deviennent des
     * lettres (0 → g … 9 → p) au lieu d'être retirés, sinon deux tests peuvent
     * chercher le même mot. Le « k » final protège le mot de la racinisation.
     */
    public static String unique(String racine) {
        StringBuilder mot = new StringBuilder(racine);
        for (char c : UUID.randomUUID().toString().replace("-", "").toCharArray()) {
            mot.append(Character.isDigit(c) ? (char) ('g' + c - '0') : c);
        }
        return mot.append('k').toString();
    }
}
