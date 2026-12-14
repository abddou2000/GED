package com.ipt.ged.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Code généré à partir d'un nom (évolution MMED du 14/12/2026). */
class CodeAutomatiqueTest {

    @Test
    @DisplayName("Accents retirés, majuscules, séparateurs ramenés à un tiret")
    void normalisation() {
        assertEquals("DECOMPTE", CodeAutomatique.depuisNom("Décompte", "TYPE", c -> false));
        assertEquals("01-MM-25-BET-LOTIS-PORT", CodeAutomatique.depuisNom("01.MM.25 BET-LOTIS-PORT", "DOSSIER", c -> false));
        assertEquals("ORDRE-DE-SERVICE", CodeAutomatique.depuisNom("  Ordre de service  ", "TYPE", c -> false));
        assertEquals("PV-DE-RECEPTION", CodeAutomatique.depuisNom("PV de réception !", "TYPE", c -> false));
    }

    @Test
    @DisplayName("Nom sans lettre latine ni chiffre : code de repli")
    void repli() {
        assertEquals("TYPE", CodeAutomatique.depuisNom("فاتورة", "TYPE", c -> false));
        assertEquals("DOSSIER", CodeAutomatique.depuisNom(null, "DOSSIER", c -> false));
    }

    @Test
    @DisplayName("Code déjà pris : suffixe -2, -3…")
    void unicite() {
        Set<String> pris = Set.of("DECOMPTE", "DECOMPTE-2");
        assertEquals("DECOMPTE-3", CodeAutomatique.depuisNom("Décompte", "TYPE", pris::contains));
    }

    @Test
    @DisplayName("Nom très long : code borné, suffixe compris")
    void longueur() {
        String nom = "Marché ".repeat(40);
        String code = CodeAutomatique.depuisNom(nom, "TYPE", c -> false);
        assertTrue(code.length() <= CodeAutomatique.LONGUEUR_MAX);
        assertFalse(code.endsWith("-"));
        String suivant = CodeAutomatique.depuisNom(nom, "TYPE", code::equals);
        assertTrue(suivant.endsWith("-2") && suivant.length() <= CodeAutomatique.LONGUEUR_MAX);
    }

    @Test
    @DisplayName("Code saisi vide ou blanc : absent")
    void absent() {
        assertTrue(CodeAutomatique.absent(null));
        assertTrue(CodeAutomatique.absent("  "));
        assertFalse(CodeAutomatique.absent("TD-01"));
    }
}
