package com.ipt.ged.ocr.moteur;

/**
 * Texte d'une page reconnue, et sa version <b>sûre</b> : les mots à chiffres lus
 * avec une confiance trop faible y sont masqués (étape 3 des remarques MMED du
 * 16/12/2026). Une valeur d'index qui ne se lit plus dans le texte sûr dépend
 * d'un chiffre douteux : elle n'est pas proposée.
 *
 * @param texte    texte reconnu, tel que la lecture le donne d'ordinaire ;
 * @param texteSur même texte, mots à chiffres douteux remplacés par {@link #MASQUE}.
 */
public record PageReconnue(String texte, String texteSur) {

    /** Caractère de remplacement d'un chiffre douteux : il ne se lit comme rien. */
    public static final char MASQUE = '\uFFFD';

    /** Page sans mesure de confiance (couche texte d'un PDF, moteur qui ne la donne pas). */
    public static PageReconnue sure(String texte) {
        return new PageReconnue(texte, texte);
    }

    public boolean douteuse() {
        return !texte.equals(texteSur);
    }
}
