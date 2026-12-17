package com.ipt.ged.ocr.moteur;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Sortie TSV de Tesseract recomposée en texte, et version sûre où les mots à
 * chiffres douteux sont masqués (étape 3 des remarques MMED du 16/12/2026).
 * Données fictives.
 */
class MoteurTesseractConfianceTest {

    private static final String ENTETE = "level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext\n";

    private static String mot(int bloc, int par, int ligne, int n, double conf, String texte) {
        return "5\t1\t" + bloc + "\t" + par + "\t" + ligne + "\t" + n + "\t0\t0\t10\t10\t" + conf + "\t" + texte + "\n";
    }

    @Test
    @DisplayName("Texte recomposé comme la sortie texte : mots, lignes, paragraphes ; traits de tableau ignorés")
    void recomposition() {
        String tsv = ENTETE
                + "1\t1\t0\t0\t0\t0\t0\t0\t100\t100\t-1\t\n"
                + mot(1, 1, 1, 1, 96, "DÉCOMPTE") + mot(1, 1, 1, 2, 95, "N°") + mot(1, 1, 1, 3, 96, "5")
                + mot(1, 1, 2, 1, 95, "Marché") + mot(1, 1, 2, 2, 95, "n°") + mot(1, 1, 2, 3, 96, ":") + mot(1, 1, 2, 4, 94, "08/2026")
                + mot(1, 2, 1, 1, 95, " ")
                + mot(2, 1, 1, 1, 96, "Montant") + mot(2, 1, 1, 2, 96, "TTC") + mot(2, 1, 1, 3, 95, ":")
                + mot(2, 1, 1, 4, 96, "987") + mot(2, 1, 1, 5, 95, "654,32") + mot(2, 1, 1, 6, 93, "DH");
        PageReconnue p = MoteurTesseract.depuisTsv(tsv, 90);
        assertEquals("DÉCOMPTE N° 5\nMarché n° : 08/2026\n\nMontant TTC : 987 654,32 DH\n", p.texte());
        assertFalse(p.douteuse(), "tout est lu avec confiance");
    }

    @Test
    @DisplayName("Mot à chiffres sous le seuil : masqué dans le texte sûr ; un mot sans chiffre ne l'est jamais")
    void masquage() {
        String tsv = ENTETE
                + mot(1, 1, 1, 1, 41, "Montant") + mot(1, 1, 1, 2, 96, "TTC") + mot(1, 1, 1, 3, 95, ":")
                + mot(1, 1, 1, 4, 86, "967") + mot(1, 1, 1, 5, 95, "654,32") + mot(1, 1, 1, 6, 60, "OH");
        PageReconnue p = MoteurTesseract.depuisTsv(tsv, 90);
        assertEquals("Montant TTC : 967 654,32 OH\n", p.texte());
        assertEquals("Montant TTC : \uFFFD\uFFFD\uFFFD 654,32 OH\n", p.texteSur());
        assertTrue(p.douteuse());
        assertFalse(MoteurTesseract.depuisTsv(tsv, 0).douteuse(), "seuil 0 : aucun contrôle");
    }
}
