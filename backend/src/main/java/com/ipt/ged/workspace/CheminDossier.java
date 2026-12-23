package com.ipt.ged.workspace;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Chemin lisible d'un dossier, de l'espace au dossier : « Marchés › 2025 ›
 * Marché 12-2025 ». Deux dossiers peuvent porter le même nom (« 2025 » sous les
 * marchés et sous les appels d'offres) : le chemin seul les distingue à l'écran.
 */
public final class CheminDossier {

    private static final String SEPARATEUR = " › ";

    private CheminDossier() {}

    public static String libelle(WorkSpace dossier) {
        Deque<String> noms = new ArrayDeque<>();
        for (WorkSpace e = dossier; e != null; e = e.getParent()) noms.addFirst(e.getName());
        return String.join(SEPARATEUR, noms);
    }
}
