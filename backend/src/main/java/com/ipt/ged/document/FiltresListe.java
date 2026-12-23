package com.ipt.ged.document;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Filtres de la liste des documents (remarque MMED du 23/12/2026), combinés en
 * ET ; un filtre absent ne restreint rien.
 *
 * @param noeudId               dossier du document (emplacement principal ou rattachement)
 * @param sousDossiers          vrai : le dossier et tout ce qu'il contient, à tous les niveaux
 * @param typeDocumentId        type de document
 * @param du                    date du document minimale, incluse
 * @param au                    date du document maximale, incluse
 * @param deposantUtilisateurId identité GED du déposant
 * @param echeanceDepassee      vrai : échéance de conservation atteinte seulement (§12.9)
 */
public record FiltresListe(UUID noeudId, boolean sousDossiers, UUID typeDocumentId, LocalDate du, LocalDate au,
                           UUID deposantUtilisateurId, boolean echeanceDepassee) {
}
