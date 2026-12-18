package com.ipt.ged.indexation;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Lecture du contenu au dépôt pour proposer les index par repères
 * ({@code ged.indexation.lecture-contenu.*}, évolution MMED du 14/12/2026,
 * demande 2). Documentés dans {@code application.yml}.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "ged.indexation.lecture-contenu")
public class ProprietesLectureContenu {

    /**
     * Faux par défaut : le § 4.3.3 du dossier d'analyse (« les champs
     * d'indexation du formulaire de dépôt ne sont en aucun cas alimentés par le
     * contenu extrait de l'OCR ») s'applique tant que MMED n'a pas donné son
     * accord écrit. Faux, le dépôt se comporte exactement comme avant.
     */
    private boolean actif = false;
    /** Pages lues au plus, depuis la première : une page scannée coûte quelques secondes. */
    private int pagesMax = 3;
    /**
     * Dernières pages lues en plus des premières : la « Dernière page » d'un
     * marché porte son numéro, son objet et son montant. 0 : premières pages seules.
     */
    private int pagesFin = 2;
    /**
     * Une page scannée dont la couche texte est invisible (texte reconnu par le
     * scanner, souvent abîmé) est reconnue à nouveau par la GED.
     */
    private boolean relireCoucheCachee = true;
    /** Temps de lecture maximal d'un document ; au-delà, les pages déjà lues servent seules. */
    private Duration delaiMax = Duration.ofSeconds(25);
    /** Lectures simultanées sur cette instance (chacune occupe un cœur pendant l'OCR). */
    private int simultanees = 2;
    /** Attente d'une place libre ; sans place, la lecture est sautée (le nom du fichier sert). */
    private Duration attentePlace = Duration.ofSeconds(5);
    /**
     * Contre-lecture des scans : chaque page scannée est reconnue une seconde
     * fois, plus finement ; une valeur qui ne se retrouve pas dans les deux
     * lectures n'est pas proposée, elle est montrée « à vérifier » (étape 3 des
     * remarques MMED du 16/12/2026). Coût : une reconnaissance de plus par page
     * scannée lue au dépôt.
     */
    private boolean contreLecture = true;
}
