package com.ipt.ged.indexation;

import com.ipt.ged.index.IndexFieldType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Lecture d'une valeur d'index après ses repères (évolution MMED du 14/12/2026,
 * demande 2) : ce qui est lu, et surtout ce qui ne l'est pas — la GED ne devine
 * jamais.
 */
class LectureReperesTest {

    /** Page 1 d'un décompte, telle que la couche texte d'un PDF la rend (lignes triées par position). */
    private static final String DECOMPTE = String.join("\n",
            "Maître d'ouvrage Titulaire",
            "Direction Administrative et Financière Nador Services SARL",
            "DÉCOMPTE PROVISOIRE N° 3",
            "Période du 01/11/2026 au 30/11/2026",
            "Marché n° 12/2025",
            "Objet du marché Nettoyage des locaux du siège",
            "Date du décompte 30/11/2026",
            "Bon de commande n° BC-2026-0418",
            "Désignation Quantité Prix unitaire (DH) Montant (DH)",
            "Nettoyage quotidien des bureaux 1 118 000,00 118 000,00",
            "Montant du décompte TTC : 184 500,00 DH");

    private static LectureReperes.ValeurLue lire(IndexFieldType nature, List<String> reperes, String... pages) {
        return LectureReperes.chercher(nature, reperes, List.of(pages), List.of(), v -> true);
    }

    private static String valeur(IndexFieldType nature, String repere, String texte) {
        LectureReperes.ValeurLue v = lire(nature, List.of(repere), texte);
        return v == null ? null : v.valeur();
    }

    @Test
    @DisplayName("Décompte : n° de marché, n° de décompte, date, montant, bon de commande, objet — avec leur page")
    void decompte() {
        assertEquals(new LectureReperes.ValeurLue("12/2025", 1),
                lire(IndexFieldType.TEXTE, List.of("Marché n°", "N° de marché"), DECOMPTE));
        assertEquals("3", valeur(IndexFieldType.NOMBRE, "Décompte provisoire n°", DECOMPTE));
        assertEquals("2026-11-30", valeur(IndexFieldType.DATE, "Date du décompte", DECOMPTE));
        assertEquals("184500", valeur(IndexFieldType.NOMBRE, "Montant du décompte TTC", DECOMPTE));
        assertEquals("BC-2026-0418", valeur(IndexFieldType.TEXTE, "Bon de commande n°", DECOMPTE),
                "un identifiant garde ses majuscules");
        assertEquals("Nettoyage des locaux du siège", valeur(IndexFieldType.TEXTE, "Objet du marché", DECOMPTE));
    }

    /**
     * Avis d'appel d'offres : texte FICTIF de même forme qu'une pièce réelle (couche
     * texte d'un PDF Word) — repère sur deux lignes, numéro avec espace, objet entre
     * guillemets sur deux lignes, montant en lettres suivi des chiffres entre parenthèses.
     */
    private static final String AVIS = String.join("\n",
            " AVIS D’APPEL D’OFFRES OUVERT ",
            " N°07/AOO/MARCHICA MED/2026 ",
            "  ",
            " SEANCE PUBLIQUE ",
            "Le Lundi 12 Janvier 2027 à 10h00, il sera procédé à l’ouverture des plis relatifs à l’appel d’offres ouvert sur ",
            "offres de prix ayant pour objet : «AMÉNAGEMENT D’UN PARC URBAIN FICTIF DE LA ",
            "CITE DE DÉMONSTRATION A NADOR». ",
            "Le cautionnement provisoire est fixé à la somme de Cinquante Mille Dirhams ",
            "(50.000,00 DH). ");

    @Test
    @DisplayName("Avis d'appel d'offres : n° sur la ligne après le repère, objet entre guillemets, caution en lettres puis chiffres")
    void avisAppelOffres() {
        assertEquals(new LectureReperes.ValeurLue("07/AOO/MARCHICA MED/2026", 1),
                lire(IndexFieldType.TEXTE, List.of("Appel d'offres ouvert n°"), AVIS));
        assertEquals("AMÉNAGEMENT D’UN PARC URBAIN FICTIF DE LA CITE DE DÉMONSTRATION A NADOR",
                valeur(IndexFieldType.TEXTE, "ayant pour objet", AVIS));
        assertEquals("50000", valeur(IndexFieldType.NOMBRE, "cautionnement provisoire est fixé à la somme de", AVIS));
    }

    @Test
    @DisplayName("Règlement de consultation : repère coupé par un retour à la ligne, objet sur deux lignes")
    void reglementDeConsultation() {
        String page1 = "ROYAUME DU MAROC\nAppel d’offres ouvert N°07/AOO/MARCHICA MED/2026 \nRèglement de la Consultation";
        String page3 = "Le présent règlement de consultation concerne l’appel d’offres ouvert sur offres de prix ayant\n"
                + "pour objet : « AMÉNAGEMENT D’UN PARC URBAIN FICTIF \nDE LA CITE DE DÉMONSTRATION A NADOR. »";
        assertEquals(new LectureReperes.ValeurLue("07/AOO/MARCHICA MED/2026", 1),
                lire(IndexFieldType.TEXTE, List.of("Appel d'offres ouvert n°"), page1, "Sommaire", page3));
        assertEquals(new LectureReperes.ValeurLue("AMÉNAGEMENT D’UN PARC URBAIN FICTIF DE LA CITE DE DÉMONSTRATION A NADOR", 3),
                lire(IndexFieldType.TEXTE, List.of("ayant pour objet"), page1, "Sommaire", page3));
    }

    @Test
    @DisplayName("Identifiant : segments « /… » joints, arrêt au premier mot sans barre ; nombre entre parenthèses seulement sans chiffre avant")
    void identifiantsEtParentheses() {
        assertEquals("12/2025", valeur(IndexFieldType.TEXTE, "Marché n°", "Marché n° 12/2025 du 15/01/2025"));
        assertNull(valeur(IndexFieldType.NOMBRE, "Montant", "Montant de la tranche 2 (1 200 DH)"),
                "un chiffre avant la parenthèse : rien n'est lu");
        assertEquals("1200", valeur(IndexFieldType.NOMBRE, "Montant", "Montant : mille deux cents dirhams (1 200 DH)"));
        assertEquals("AMÉNAGEMENT D’UN PARC FICTIF", valeur(IndexFieldType.TEXTE, "ayant pour objet",
                "ayant pour objet : «AMÉNAGEMENT D’UN PARC FICTIF>»."), "reste de guillemet lu par l'OCR retiré");
    }

    @Test
    @DisplayName("Repère cherché sans majuscules, accents ni espaces superflus ; « n° », « nº », « No » s'équivalent")
    void repereTolerant() {
        assertEquals("12/2025", valeur(IndexFieldType.TEXTE, "MARCHE  N°", "Marché n° 12/2025"));
        assertEquals("12/2025", valeur(IndexFieldType.TEXTE, "Marché n°", "MARCHÉ Nº : 12/2025"));
        assertEquals("12/2025", valeur(IndexFieldType.TEXTE, "Marché n°", "Marché No 12/2025"));
        assertEquals("07/AO/MM/26", valeur(IndexFieldType.TEXTE, "Appel d'offres n°", "Appel d’offres N° 07/AO/MM/26"));
        assertEquals("2026-11-30", valeur(IndexFieldType.DATE, "Date du décompte :", "Date du décompte - 30/11/2026"));
    }

    @Test
    @DisplayName("Ligatures des PDF (« ﬁ ») et formes de compatibilité : le repère est trouvé, la valeur lue en clair")
    void ligatures() {
        assertEquals("Nador Services SARL", valeur(IndexFieldType.TEXTE, "Bénéficiaire", "Béné\uFB01ciaire : Nador Services SARL"));
        assertEquals("Office", valeur(IndexFieldType.TEXTE, "Service", "Service : O\uFB03ce"),
                "la valeur lue est rendue en lettres simples (ligature « ﬃ » dépliée)");
        assertEquals("12/2025", valeur(IndexFieldType.TEXTE, "Marché n°", "Marché Nº 12/2025"));
    }

    @Test
    @DisplayName("Repère entier : ni collé à une lettre avant (« Remontant »), ni suivi d'une lettre (« marchés »)")
    void repereEntier() {
        assertNull(valeur(IndexFieldType.NOMBRE, "Montant", "Remontant 1200"));
        assertNull(valeur(IndexFieldType.TEXTE, "N° de marché", "N° de marchés publics 2026"));
        assertNull(valeur(IndexFieldType.TEXTE, "Marché n°", "Marché nouveau 12/2025"), "« nouveau » n'est pas « n° »");
    }

    @Test
    @DisplayName("Cellule de tableau : la valeur est lue à la ligne suivante, sauf pour un texte libre")
    void ligneSuivante() {
        assertEquals("2026-11-30", valeur(IndexFieldType.DATE, "Date du décompte", "Date du décompte\n30/11/2026"));
        assertEquals("12/2025", valeur(IndexFieldType.TEXTE, "Marché n°", "Marché n°\n12/2025"));
        assertNull(valeur(IndexFieldType.TEXTE, "Titulaire", "Titulaire\nNador Services SARL"),
                "un texte libre à la ligne suivante peut être n'importe quel libellé : non lu");
    }

    @Test
    @DisplayName("Premier repère d'abord, page par page ; la page retournée est celle de la valeur")
    void ordreEtPage() {
        LectureReperes.ValeurLue v = lire(IndexFieldType.TEXTE, List.of("Marché n°", "N° de marché"),
                "N° de marché 99/2099", "Rappel\nMarché n° 12/2025");
        assertEquals(new LectureReperes.ValeurLue("12/2025", 2), v, "le premier repère prime, même trouvé en page 2");
    }

    @Test
    @DisplayName("Valeur refusée par le contrôle de l'index : la recherche continue (occurrence puis repère suivants)")
    void valeurRefuseeRechercheContinue() {
        String texte = "Date du décompte : à compléter\nDate du décompte : 30/11/2026";
        assertEquals("2026-11-30", valeur(IndexFieldType.DATE, "Date du décompte", texte));

        LectureReperes.ValeurLue v = LectureReperes.chercher(IndexFieldType.TEXTE, List.of("Marché n°", "N° de marché"),
                List.of("Marché n° 12/2025\nN° de marché 15/2025"), List.of(), x -> !x.equals("12/2025"));
        assertEquals("15/2025", v.valeur());

        assertNull(LectureReperes.chercher(IndexFieldType.TEXTE, List.of("Marché n°"), List.of("Marché n° 12/2025"),
                List.of(), x -> false), "rien d'accepté : rien de proposé");
    }

    @Test
    @DisplayName("Après un repère de numéro, la valeur doit contenir un chiffre")
    void numeroSansChiffre() {
        assertNull(valeur(IndexFieldType.TEXTE, "Marché n°", "Marché n° en cours d'attribution"));
        assertNull(valeur(IndexFieldType.TEXTE, "Marché n°", "Marché n°\nObjet du marché"));
    }

    @Test
    @DisplayName("Nombres : milliers et décimales à la française ou non ; écriture ambiguë ou date refusées")
    void nombres() {
        assertEquals("184500", LectureReperes.nombre("184 500,00 DH"));
        assertEquals("1250.50", LectureReperes.nombre("1.250,50"));
        assertEquals("1250.50", LectureReperes.nombre("1,250.50"));
        assertEquals("1234567", LectureReperes.nombre("1.234.567"));
        assertEquals("1234567", LectureReperes.nombre("1 234 567"));
        assertEquals("184500", LectureReperes.nombre("184500.00"));
        assertEquals("-12.5", LectureReperes.nombre("-12,5"));
        assertEquals("3", LectureReperes.nombre("3 du 30/11/2026"));
        assertNull(LectureReperes.nombre("184.500"), "milliers ou décimales ? on ne devine pas");
        assertNull(LectureReperes.nombre("12/2025"), "un n° de marché n'est pas un nombre");
        assertNull(LectureReperes.nombre("2026-11-30"));
        assertNull(LectureReperes.nombre("néant"));
    }

    @Test
    @DisplayName("Dates : chiffres ou mois en lettres, ramenées en AAAA-MM-JJ ; date impossible refusée")
    void dates() {
        assertEquals("2026-11-30", LectureReperes.date("30/11/2026"));
        assertEquals("2026-11-30", LectureReperes.date("30.11.2026"));
        assertEquals("2026-01-05", LectureReperes.date("5-1-2026"));
        assertEquals("2026-11-30", LectureReperes.date("2026-11-30"));
        assertEquals("2026-11-30", LectureReperes.date("30 novembre 2026"));
        assertEquals("2026-12-01", LectureReperes.date("le 1er décembre 2026"));
        assertEquals("2026-08-15", LectureReperes.date("15 août 2026"));
        assertNull(LectureReperes.date("31/02/2026"));
        assertNull(LectureReperes.date("30/11/26"), "année sur deux chiffres : ambiguë");
        assertNull(LectureReperes.date("novembre 2026"));
    }

    @Test
    @DisplayName("Liste : la valeur permise écrite après le repère, la plus longue d'abord")
    void liste() {
        List<String> options = List.of("Clos", "Clos partiel", "Travaux", "Fournitures");
        assertEquals("Travaux", LectureReperes.chercher(IndexFieldType.LISTE, List.of("Nature"),
                List.of("Nature : travaux neufs"), options, v -> true).valeur());
        assertEquals("Clos partiel", LectureReperes.option("clos partiel le 30/11/2026", options));
        assertNull(LectureReperes.option("Closure", options));
        assertNull(LectureReperes.option("Services", options));
    }

    @Test
    @DisplayName("Texte libre : jusqu'au grand blanc (colonne suivante), ponctuation finale retirée, longueur bornée")
    void texteLibre() {
        assertEquals("Nador Services SARL", LectureReperes.texte("Nador Services SARL      Prestations"));
        assertEquals("Nador Services SARL", LectureReperes.texte("Nador Services SARL."));
        assertTrue(LectureReperes.texte("mot ".repeat(60)).length() <= LectureReperes.TEXTE_MAX);
    }

    @Test
    @DisplayName("Oui / non")
    void booleens() {
        assertEquals("oui", LectureReperes.booleen("OUI"));
        assertEquals("non", LectureReperes.booleen("non applicable"));
        assertNull(LectureReperes.booleen("peut-être"));
    }

    /* ---- Pièges relevés par la campagne d'essai de 100 documents fictifs (14/12/2026) ---- */

    @Test
    @DisplayName("Montant coupé en fin de ligne à son espace de milliers : recollé avec la ligne suivante")
    void montantCoupe() {
        assertEquals("744000.80", valeur(IndexFieldType.NOMBRE, "est fixée à la somme de",
                "L'estimation établie par le maître d'ouvrage est fixée à la somme de : 744\n000,80 DH TTC.\nLe contenu"));
        assertEquals("1199000", valeur(IndexFieldType.NOMBRE, "est fixée à la somme de",
                "est fixée à la somme de : 1\n199 000,00 DH TTC."));
        assertEquals("3", valeur(IndexFieldType.NOMBRE, "Décompte n°",
                "Décompte n° 3\nPériode du 01/11/2026 au 30/11/2026"), "rien à recoller sans trois chiffres en tête");
    }

    @Test
    @DisplayName("Sous un en-tête de colonne, la ligne suivante est une ligne du tableau : rien n'y est lu")
    void enTeteDeColonne() {
        String tableau = String.join("\n", "N° Désignation Unité Qté Montant TTC",
                "1 Prestation 1 U 1 61 234,50", "2 Prestation 2 U 1 61 234,50",
                "Total TTC du décompte : 122 469,00 DH");
        assertNull(valeur(IndexFieldType.NOMBRE, "Montant TTC", tableau), "« 1 » n'est pas le montant");
        assertNull(valeur(IndexFieldType.TEXTE, "N° de facture", "Date N° de facture\n1 Prestation FA-26-0001"));
        assertNull(valeur(IndexFieldType.DATE, "Date", "Désignation Date\n12/03/2026 Livraison du matériel"));
        assertEquals("184500", valeur(IndexFieldType.NOMBRE, "Montant TTC", "Montant TTC\n184 500,00 DH"),
                "une cellule qui ne porte que le montant reste lue");
        assertEquals("100000", valeur(IndexFieldType.NOMBRE, "est fixé à la somme de",
                "Le cautionnement provisoire est fixé à la somme de\nCent Mille Dirhams (100.000,00 DH)."));
    }

    @Test
    @DisplayName("Objet entre guillemets ouvert à la ligne suivante ; repère tombé au milieu d'une phrase : rien")
    void citationEtMilieuDePhrase() {
        String rc = String.join("\n",
                "Le présent règlement concerne l'appel d'offres ayant pour objet :",
                "« AMÉNAGEMENT D'UN PARC URBAIN FICTIF ».",
                "Le maître d'ouvrage peut modifier le dossier sans changer l'objet du marché. Ces modifications",
                "sont communiquées à tous les concurrents.");
        assertEquals("AMÉNAGEMENT D'UN PARC URBAIN FICTIF", valeur(IndexFieldType.TEXTE, "ayant pour objet", rc));
        assertNull(valeur(IndexFieldType.TEXTE, "Objet du marché", rc), "« . Ces modifications » n'est pas un objet");
        assertEquals("Nador Services SARL", LectureReperes.texte("« Nador Services SARL"));
    }

    @Test
    @DisplayName("« N° » collé à une lettre ; « no » doit finir un mot ; traits de tableau lus par l'OCR")
    void numeroColleEtTraitsOcr() {
        assertEquals("AAD/AOO/20/2026", valeur(IndexFieldType.TEXTE, "Appel d'offres ouvert n°",
                "APPEL D'OFFRES OUVERT N°AAD/AOO/20/2026"));
        assertNull(valeur(IndexFieldType.TEXTE, "Contrat n°", "Contrat notifié le 12/03/2026"));
        List<String> options = List.of("ACME Maroc", "Atlas Travaux", "Nador Services");
        assertEquals("Atlas Travaux", LectureReperes.chercher(IndexFieldType.LISTE, List.of("Fournisseur"),
                List.of("| Fournisseur | Atlas Travaux |"), options, v -> true).valeur());
        assertEquals("FT-917/2026", valeur(IndexFieldType.TEXTE, "N° de facture", "N° de facture | FT-917/2026 |"));
    }

    @Test
    @DisplayName("Remarques MMED du 16/12 : jour de la semaine, mois mal écrit ou coupé par l'OCR, date en tête de la ligne suivante")
    void datesEnLettresTolerantes() {
        assertEquals("2015-01-26", LectureReperes.date("Le Lundi 26 Janvier 2015 à 10h00, il sera procédé"));
        assertEquals("2015-01-26", LectureReperes.date("Le Lundi 26 Javier 2015 à 10h00"), "« Javier » : janvier à une lettre près");
        assertEquals("2026-08-20", LectureReperes.date("20 ao t 2026"), "« août » coupé par l'extraction du texte");
        assertEquals("2026-09-03", LectureReperes.date("3 septembe 2026"));
        assertNull(LectureReperes.date("26 jxxyier 2015"), "trop loin de tout mois : rien");
        assertNull(LectureReperes.mois("ma"), "trop court pour être deviné");
        String avis = String.join("\n",
                "AVIS D'APPEL D'OFFRES OUVERT N° 12/AOO/FICTIF/2026",
                "SEANCE PUBLIQUE",
                "",
                "Le Mardi 3 Mars 2026 à 10h00, il sera procédé à l'ouverture des plis.");
        assertEquals("2026-03-03", valeur(IndexFieldType.DATE, "Séance publique", avis));
    }

    @Test
    @DisplayName("Repère spécial [année] : une année seule sur sa ligne, pour un index nombre ou texte")
    void anneeSeuleSurSaLigne() {
        String rc = String.join("\n",
                "Appel d'offres ouvert N° 12/AOO/FICTIF/2026",
                "AMÉNAGEMENT D'UN PARC URBAIN FICTIF",
                "Règlement de la Consultation",
                "", "", "", "",
                "2026",
                "SOMMAIRE ... 3");
        assertEquals("2026", valeur(IndexFieldType.NOMBRE, "[année]", rc));
        assertEquals("2026", valeur(IndexFieldType.TEXTE, "[Annee]", rc), "majuscules et accents indifférents");
        assertNull(valeur(IndexFieldType.DATE, "[année]", rc), "une année seule n'est pas une date complète");
        assertNull(valeur(IndexFieldType.NOMBRE, "[année]", "Exercice 2026 clos"), "l'année doit être SEULE sur sa ligne");
    }
    @Test
    @DisplayName("Montant d'un scan ou d'un PDF : décimales détachées recollées, O lu pour un zéro")
    void montantsDeScan() {
        // Remarque MMED du 16/12/2026 : « 2 446 047,25 » était lu 2446047.2
        String repere = "Montant total TTC";
        assertEquals("2446047.25", valeur(IndexFieldType.NOMBRE, repere, "Montant total TTC : 2 446 047,2 5 DH"));
        assertEquals("2446047.25", valeur(IndexFieldType.NOMBRE, repere, "Montant total TTC : 2 446 047, 25 DH"));
        assertEquals("2446047.25", valeur(IndexFieldType.NOMBRE, repere, "Montant total TTC : 2 446 047 ,25"));
        assertEquals("2446047.25", valeur(IndexFieldType.NOMBRE, repere, "Montant total TTC : 2 446 O47,25 DH"));
        assertEquals("2446047.25", valeur(IndexFieldType.NOMBRE, repere, "Montant total TTC | 2 446 047,2 5 |"));
        assertEquals("2446047.25", valeur(IndexFieldType.NOMBRE, repere, "Montant total TTC : 2 446 047,2\n5 DH\nArrêté le présent"),
                "dernier chiffre passé à la ligne");
        assertEquals("2446047.25", valeur(IndexFieldType.NOMBRE, repere, "Montant total TTC\n2 446 047,2 5"),
                "valeur seule sur la ligne suivante");
        assertEquals("1000000", valeur(IndexFieldType.NOMBRE, repere, "Montant total TTC : 1 OOO OOO,OO DH"));
        assertEquals("2446047.25", valeur(IndexFieldType.NOMBRE, repere, "Montant total TTC : 2 446 047,2 5 OH"),
                "« DH » mal lu par l'OCR");
        assertEquals("2446047.25", valeur(IndexFieldType.NOMBRE, repere, "Montant total TTC\n2 446 047,25 OM"));
        assertEquals("1234567.89", valeur(IndexFieldType.NOMBRE, repere, "Montant total TTC | 1234 567,89 |"),
                "première espace de milliers perdue par l'OCR");
        assertEquals("123456789", LectureReperes.nombre("123456 789,00 DH"));
        assertEquals("1234", LectureReperes.nombre("1234 567 lots"), "sans décimales ni monnaie : rien n'est recollé");
        assertEquals("2026", LectureReperes.nombre("2026 150"));
        // écritures normales : inchangées
        assertEquals("2446047.25", LectureReperes.nombre("2 446 047,25 DH TTC"));
        assertEquals("2446047.25", LectureReperes.nombre("2.446.047,25"));
        assertEquals("2446047.25", LectureReperes.nombre("2,446,047.25"));
        assertEquals("20", LectureReperes.nombre("20 %"));
        assertEquals("2.5", LectureReperes.nombre("2,5 %"));
        // pas de recollage hors d'un montant
        assertEquals("12.5", LectureReperes.nombre("12,5 3 lots"), "la suite n'est pas une monnaie");
        assertEquals("3", LectureReperes.nombre("3 du 30/11/2026"));
        assertEquals("3", valeur(IndexFieldType.NOMBRE, "Décompte n°", "Décompte n° 3\n5 DH"), "aucune décimale à compléter");
        assertNull(LectureReperes.nombre("Objet 12"), "un O en tête de mot n'est pas un zéro");
        assertEquals("2", LectureReperes.nombre("2 Octobre 2026"), "ni le O d'un mot");
    }
    @Test
    @DisplayName("Contre-lecture d'un scan : une valeur lue deux fois pareil est proposée, sinon elle est douteuse")
    void lectureVerifiee() {
        String page = "Marché n° : 08/2026\nDate du décompte : 19/12/2076\nMontant du décompte TTC : 967 684,22 DH"
                + "\nObjet : Entretien des espaces verts";
        String contre = "Marché n° - 08/2O26\nDate du Gécompte : 15/12/2026\nMontant du décompte TTC : 987 654,32 DH"
                + "\nObjet : Entretien des espaces verts";
        LectureReperes.LectureVerifiee montant = LectureReperes.chercherVerifiee(IndexFieldType.NOMBRE,
                List.of("Montant du décompte TTC"), List.of(page), List.of(contre), null, x -> true);
        assertEquals("967684.22", montant.lue().valeur());
        assertTrue(montant.douteuse(), "relu 987 654,32 : les deux lectures divergent");
        assertTrue(LectureReperes.chercherVerifiee(IndexFieldType.DATE, List.of("Date du décompte"), List.of(page),
                List.of(contre), null, x -> true).douteuse(), "repère illisible à la relecture, 2076 introuvable");
        LectureReperes.LectureVerifiee marche = LectureReperes.chercherVerifiee(IndexFieldType.TEXTE,
                List.of("Marché n°"), List.of(page), List.of(contre), null, x -> true);
        assertEquals("08/2026", marche.lue().valeur());
        assertFalse(marche.douteuse(), "même numéro aux deux lectures (O lu pour 0 remis d'aplomb)");
        assertFalse(LectureReperes.chercherVerifiee(IndexFieldType.TEXTE, List.of("Objet"), List.of(page),
                List.of(contre), null, x -> true).douteuse());
        assertFalse(LectureReperes.chercherVerifiee(IndexFieldType.NOMBRE, List.of("Montant du décompte TTC"),
                List.of(page), java.util.Arrays.asList((String) null), null, x -> true).douteuse(),
                "page native (sans contre-lecture) : aucun contrôle");
        assertFalse(LectureReperes.chercherVerifiee(IndexFieldType.NOMBRE, List.of("Montant du décompte TTC"),
                List.of(page), null, null, x -> true).douteuse());
        assertNull(LectureReperes.chercherVerifiee(IndexFieldType.NOMBRE, List.of("Total général"),
                List.of(page), List.of(contre), null, x -> true).lue(), "repère absent : rien");
        // La contre-lecture est relue avec le repère qui a donné la valeur : « Facture n° »,
        // lu sur deux lignes dans la contre-lecture seulement, n'y est pas pris.
        LectureReperes.LectureVerifiee facture = LectureReperes.chercherVerifiee(IndexFieldType.TEXTE,
                List.of("Facture n°", "N° de facture"), List.of("FACTURE\n.N°defacture FT-917/2026"),
                List.of("FACTURE\nN°defacture FT-917/2026"), null, x -> true);
        assertEquals("FT-917/2026", facture.lue().valeur());
        assertFalse(facture.douteuse());
    }

    @Test
    @DisplayName("Valeur retrouvée dans une contre-lecture au repère illisible : par ses chiffres, dans l'ordre")
    void seRetrouve() {
        String relu = "Montant du dé compte : 1 238 O68,00 DH\nFait à Nador le 15 octobre 2026\nRéf. 23/AO0/AAD/26";
        assertTrue(LectureReperes.seRetrouve(IndexFieldType.NOMBRE, "1238068", relu));
        assertFalse(LectureReperes.seRetrouve(IndexFieldType.NOMBRE, "1238088", relu));
        assertTrue(LectureReperes.seRetrouve(IndexFieldType.DATE, "2026-10-15", relu), "mois en lettres");
        assertFalse(LectureReperes.seRetrouve(IndexFieldType.DATE, "2076-10-15", relu));
        assertTrue(LectureReperes.seRetrouve(IndexFieldType.TEXTE, "23/AOO/AAD/26", relu), "O et 0 confondus");
    }

    @Test
    @DisplayName("Identifiant d'un scan : O et 0 remis d'aplomb dans les segments (« 23/AO0/AAD/26 »)")
    void zerosEtO() {
        assertEquals("23/AOO/AAD/26", LectureReperes.identifiant("23/AO0/AAD/26 du 12 mars"));
        assertEquals("08/AOO/MARCHICA MED/2014", LectureReperes.identifiant("08/A00/MARCHICA MED/2014"));
        assertEquals("11/AOO/AAD/2026", LectureReperes.identifiant("11/AOO/AAD/2O26"));
        assertEquals("CT-26-059", LectureReperes.identifiant("CT-26-059"));
        assertEquals("BC-2026-0418", LectureReperes.identifiant("BC-2026-0418"));
        assertEquals("B2/2026", LectureReperes.identifiant("B2/2026"), "segment mixte sans O ni 0 seuls : intact");
        assertEquals("12/2025", LectureReperes.identifiant("12/2025"));
        assertNull(LectureReperes.identifiant("defacture FT-917/2026"), "un identifiant commence au repère");
    }

    @Test
    @DisplayName("Texte libre : clause après le nom d'une partie et débris de numérisation retirés")
    void clauseEtDebris() {
        assertEquals("ORIENTAL GÉNIE CIVIL SA", LectureReperes.texte("ORIENTAL GÉNIE CIVIL SA, représentée par son gérant."));
        assertEquals("LAGUNE INGÉNIERIE SARL", LectureReperes.texte("LAGUNE INGÉNIERIE SARL, sise à Nador"));
        assertEquals("MED PAYSAGES SARL", LectureReperes.texte("MED PAYSAGES SARL, au capital de 100 000 DH"));
        assertEquals("CABINET CONSEIL DÉMO", LectureReperes.texte("CABINET CONSEIL DÉMO, inscrite au registre du commerce"));
        assertEquals("CT-26-059", LectureReperes.texte("CT-26-059 ; ê"));
        assertEquals("CT-26-059", LectureReperes.texte("CT-26-059 . Ë"));
        assertEquals("Lot 2 ; B2", LectureReperes.texte("Lot 2 ; B2"), "deux majuscules ou chiffres : peut-être une valeur");
        assertEquals("Travaux de voirie, d'assainissement et d'éclairage",
                LectureReperes.texte("Travaux de voirie, d'assainissement et d'éclairage"), "virgule ordinaire : gardée");
    }

    /* ---------- pièces de marché (sprints marchés / appels d'offres, données fictives) ---------- */

    private static final String GARDE = String.join("\n",
            "ROYAUME DU MAROC",
            "SOCIETE FICTIVE DE DEVELOPPEMENT",
            "MARCHE N° 04/MF/26",
            "ENTRETIEN DES ESPACES VERTS ET DES",
            "ALLEES DU PARC FICTIF DES DUNES",
            "PROVINCE DE DEMO",
            "2026",
            "MARCHE N°04/MF/26 1/12");

    @Test
    @DisplayName("« Ordre de Virement [dessous] » : la référence seule, sans la ville ni la date de sa ligne")
    void referenceSousUnTitre() {
        String repere = "Ordre de Virement [dessous]";
        String page = "SOCIETE DE DEMO\nOrdre de Virement\n\n345/OV/S DEMO/2026 Nador, le 12/03/2026\nMonsieur le Trésorier\n";
        assertEquals("345/OV/S DEMO/2026", valeur(IndexFieldType.TEXTE, repere, page));
        // Référence courte, seule sur sa ligne : elle n'est pas prise pour un débris.
        assertEquals("7/OV/26", valeur(IndexFieldType.TEXTE, repere, "Ordre de Virement\n7/OV/26\nMonsieur le Trésorier\n"));
        // Une date ou une ligne de tableau sous le titre n'est pas une référence.
        assertNull(valeur(IndexFieldType.TEXTE, repere, "Ordre de Virement\n12/03/2026 Livraison du lot\n"));
        // Sous un numéro de marché, rien ne change : on y cherche l'objet, pas un numéro.
        assertNull(valeur(IndexFieldType.TEXTE, "Marché N° [dessous]", "MARCHE N° 04/MF/26\n345/OV/S DEMO/2026 NADOR\n"));
        // « OV » lu « 0V » par l'une des deux lectures du scan : même référence, sûre.
        LectureReperes.LectureVerifiee v = LectureReperes.chercherVerifiee(IndexFieldType.TEXTE, List.of(repere),
                List.of(page), List.of(page.replace("/OV/", "/0V/")), null, x -> true);
        assertEquals("345/OV/S DEMO/2026", v.lue().valeur());
        assertFalse(v.douteuse());
    }

    @Test
    @DisplayName("« MARCHE N° [dessous] » : l'objet lu sous le numéro de la page de garde, jusqu'à PROVINCE")
    void valeurSousLePrefixe() {
        assertEquals("ENTRETIEN DES ESPACES VERTS ET DES ALLEES DU PARC FICTIF DES DUNES",
                valeur(IndexFieldType.TEXTE, "Marché N° [dessous]", GARDE));
        assertEquals("04/MF/26", valeur(IndexFieldType.TEXTE, "Marché N°", GARDE), "sans la marque : le numéro");
        assertNull(valeur(IndexFieldType.TEXTE, "Marché N° [dessous]",
                "Marché n° : 04/MF/26 relatif à l'entretien des espaces verts\nde la cité fictive."),
                "la ligne du préfixe porte une phrase : ce n'est pas une page de garde");
    }

    @Test
    @DisplayName("Objet sur plusieurs lignes : majuscules suivies, phrase en minuscules jusqu'à son point")
    void texteSurPlusieursLignes() {
        String derniere = String.join("\n",
                "Dernière page",
                "Marché N° : 04/MF/26",
                "Objet du marché : ENTRETIEN DES ESPACES VERTS ET DES",
                "ALLEES DU PARC FICTIF DES DUNES",
                "Montant du Marché : Cent mille dirhams (100 000,00 DH TTC)");
        assertEquals("ENTRETIEN DES ESPACES VERTS ET DES ALLEES DU PARC FICTIF DES DUNES",
                valeur(IndexFieldType.TEXTE, "Objet du marché", derniere), "arrêt au libellé suivant");
        assertEquals("100000", valeur(IndexFieldType.NOMBRE, "Montant du marché", derniere));
        assertEquals("l'entretien des espaces verts du parc fictif des Dunes",
                valeur(IndexFieldType.TEXTE, "a pour objet", "Le présent règlement a pour objet l'entretien des espaces verts\n"
                        + "du parc fictif des Dunes. Il fixe les conditions de la consultation."));
    }

    @Test
    @DisplayName("Sommaire et titres d'article : « OBJET DU MARCHE ........ 4 » n'est pas une valeur")
    void sommaireEtTitres() {
        assertNull(valeur(IndexFieldType.TEXTE, "Objet", "ARTICLE 1. OBJET DU MARCHE .................... 4"));
        assertNull(valeur(IndexFieldType.TEXTE, "Objet", "ARTICLE 1 : OBJET DU MARCHE"));
        assertNull(valeur(IndexFieldType.TEXTE, "Objet", "ARTICLE 1. OBJET DE L'APPEL D'OFFRES"));
        assertEquals("ENTRETIEN DU PARC FICTIF", valeur(IndexFieldType.TEXTE, "Objet",
                "ARTICLE 1. OBJET DU MARCHE ........ 4\nObjet : ENTRETIEN DU PARC FICTIF"), "occurrence suivante");
    }

    @Test
    @DisplayName("Numéro mal lu sur un scan : crochet pour barre, O et I en tête, débris rejetés")
    void numerosAbimes() {
        assertEquals("04/MF/26", LectureReperes.identifiant("04[MF/26"));
        assertEquals("01/SOCIETE FICTIVE/2019", LectureReperes.identifiant("OI/SOCIETE FICTIVE/2019"));
        assertEquals("10/MF/26", LectureReperes.identifiant("1O/MF/26"));
        assertNull(LectureReperes.identifiant("0e"), "ni barre, ni tiret, ni deux chiffres");
        assertEquals("12", LectureReperes.identifiant("12"));
        assertEquals("07/AOO/MF/26", LectureReperes.identifiant("07/AOO/MF26"), "barre de l'année retrouvée");
        assertEquals("20/AOO/SF/2018", LectureReperes.identifiant("20/AO00/SF/2018"), "O en trop");
        assertNull(LectureReperes.texte("ABC/DE/FGH"), "un code n'est pas un texte libre");
    }

    @Test
    @DisplayName("« Objet : » (un mot et deux-points) : libellé seulement, pas un titre ni un en-tête de tableau")
    void libelleDUnMot() {
        assertEquals("ENTRETIEN DU PARC FICTIF", valeur(IndexFieldType.TEXTE, "Objet :", "Objet : ENTRETIEN DU PARC FICTIF"));
        assertNull(valeur(IndexFieldType.TEXTE, "Objet :", "Réf. d'AOO et objet prestations établie par le maître d'ouvrage"));
        assertEquals("2026-11-30", valeur(IndexFieldType.DATE, "Date du décompte :", "Date du décompte - 30/11/2026"),
                "plusieurs mots : deux-points facultatif");
    }

    @Test
    @DisplayName("Avis en arabe : numéro après « رقم », date avec jour et mois en arabe, marques de sens retirées")
    void avisEnArabe() {
        String avis = String.join("\n",
                "إعلان عن طلب عروض مفتوح",
                "رقم \u200e04/AOO/SF/2026\u200f",
                "في يوم الاثنين 26 يناير 2026 على الساعة 10h00 سيتم فتح الأظرفة");
        assertEquals("04/AOO/SF/2026", valeur(IndexFieldType.TEXTE, "رقم", avis));
        assertEquals("2026-01-26", valeur(IndexFieldType.DATE, "في يوم", avis));
        assertEquals("2026-09-02", LectureReperes.date("02 شتنبر 2026"));
        assertEquals("2026-10-15", LectureReperes.date("15 أكتوبر 2026"), "hamza retirée");
    }

    @Test
    @DisplayName("Contre-lecture d'un numéro : O collés aux lettres sans effet, chiffre différent à vérifier ; objet complété")
    void contreLectureNumeroEtObjet() {
        List<String> r = List.of("Appel d'offres n°");
        assertFalse(LectureReperes.chercherVerifiee(IndexFieldType.TEXTE, r, List.of("Appel d'offres n° 07/AO0/MF/25"),
                List.of("Appel d'offres n° 07/AO/MF/25"), List.of(), v -> true).douteuse());
        assertTrue(LectureReperes.chercherVerifiee(IndexFieldType.TEXTE, r, List.of("Appel d'offres n° 07/AO/MF/25"),
                List.of("Appel d'offres n° 07/AO/MF/26"), List.of(), v -> true).douteuse(), "chiffre différent");
        LectureReperes.LectureVerifiee o = LectureReperes.chercherVerifiee(IndexFieldType.TEXTE, List.of("Marché N° [dessous]"),
                List.of("MARCHE N° 04/MF/26\nENTRETIEN DES ESPACES VERTS ET DES\n\nALLEES DU PARC"),
                List.of("MARCHE N° 04/MF/26\nENTRETIEN DES ESPACES VERTS ET DES\nALLEES DU PARC"), List.of(), v -> true);
        assertFalse(o.douteuse());
        assertEquals("ENTRETIEN DES ESPACES VERTS ET DES ALLEES DU PARC", o.lue().valeur(), "la lecture la plus complète");
        assertEquals("ENTRETIEN DU PARC", valeur(IndexFieldType.TEXTE, "Marché N° [dessous]",
                "MARCHE N° 04/MF/26\nes\nENTRETIEN DU PARC\nPROVINCE DE DEMO"), "débris sauté");
    }

    @Test
    @DisplayName("Titulaire : la phrase « en vertu des pouvoirs… » n'en fait pas partie")
    void titulaireEnVertu() {
        assertEquals("SOCIETE FICTIVE SARL", valeur(IndexFieldType.TEXTE, "Agissant au nom et pour le compte de",
                "Agissant au nom et pour le compte de SOCIETE FICTIVE SARL en vertu des pouvoirs qui lui sont conférés."));
    }
}
