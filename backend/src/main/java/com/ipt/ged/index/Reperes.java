package com.ipt.ged.index;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Repères d'un index (évolution MMED du 14/12/2026, demande 2) : les libellés
 * qui précèdent la valeur dans le document (« Marché n° », « N° de marché »…).
 * Rangés en base un par ligne, dans leur ordre de priorité.
 */
public final class Reperes {

    /** Repères par index, au plus. */
    public static final int NOMBRE_MAX = 10;
    /** Longueur d'un repère, au plus. */
    public static final int LONGUEUR_MAX = 100;

    private Reperes() {
    }

    /**
     * Liste saisie → texte rangé en base : espaces superflus retirés, doublons
     * (sans tenir compte des majuscules ni des accents) écartés, ordre gardé.
     *
     * @return {@code null} si aucun repère
     * @throws IllegalArgumentException plus de {@value #NOMBRE_MAX} repères, ou un repère trop long
     */
    public static String versTexte(List<String> saisis) {
        if (saisis == null) return null;
        List<String> retenus = new ArrayList<>();
        Set<String> vus = new LinkedHashSet<>();
        for (String s : saisis) {
            if (s == null) continue;
            String r = s.replaceAll("\\s+", " ").strip();
            if (r.isEmpty()) continue;
            if (r.length() > LONGUEUR_MAX) {
                throw new IllegalArgumentException("Un repère compte au plus " + LONGUEUR_MAX + " caractères : « "
                        + r.substring(0, 30) + "… ».");
            }
            if (vus.add(cle(r))) retenus.add(r);
        }
        if (retenus.size() > NOMBRE_MAX) {
            throw new IllegalArgumentException("Un index compte au plus " + NOMBRE_MAX + " repères.");
        }
        return retenus.isEmpty() ? null : String.join("\n", retenus);
    }

    /** Texte rangé en base → liste, dans l'ordre de priorité. */
    public static List<String> depuisTexte(String texte) {
        if (texte == null || texte.isBlank()) return List.of();
        return Arrays.stream(texte.split("\\R")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    private static String cle(String repere) {
        return Normalizer.normalize(repere, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }
}
