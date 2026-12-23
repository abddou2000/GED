package com.ipt.ged.typedocument;

import com.ipt.ged.autorisation.Confidentialite;
import com.ipt.ged.common.IdentifiantUuid;
import com.ipt.ged.common.Supprimable;
import com.ipt.ged.planindexation.PlanIndexation;
import com.ipt.ged.workspace.WorkSpace;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;

import java.util.UUID;

/**
 * Type de document : définit, pour un espace de travail, un genre de document
 * autorisé et ses contraintes de dépôt (formats + taille max), avec le plan
 * d'indexation à appliquer. Reproduit {@code TypeDeDocument} de CCISTTA.
 *
 * <p>Seules les colonnes modifiées sont mises à jour ({@code @DynamicUpdate}) :
 * désactivation, règle de workflow et modification du type sont des actions
 * séparées. Réécrire toute la ligne remettrait les valeurs lues au chargement et
 * annulerait celle qui vient d'être validée.
 */
@Entity
@DynamicUpdate
@Table(name = "type_document")
@Getter
@Setter
@NoArgsConstructor
public class TypeDocument extends Supprimable {

    @Id
    @IdentifiantUuid
    private UUID id;

    @Column(nullable = false, unique = true)
    private String code;

    /** Libellé du type (ex. « Facture »). */
    @Column(name = "type_de_document", nullable = false)
    private String typeDeDocument;

    @Column(columnDefinition = "text", nullable = false)
    private String description;

    /**
     * Dossier du type, facultatif (évolution du 14/12/2026). Renseigné, il est
     * le dossier proposé au dépôt et fixe le périmètre de rangement : ce dossier
     * et ses sous-dossiers. {@code null} : le type vaut pour tous les dossiers et
     * le dossier est choisi à chaque dépôt.
     */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "noeud_id")
    private WorkSpace workspace;

    /**
     * Règle de workflow du type (§12.8) : prévaut sur celle des nœuds, étant
     * la plus spécifique au document. {@code null} = celle de l'emplacement.
     */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "regle_workflow_id")
    private com.ipt.ged.workflow.WorkflowGed regleWorkflow;

    /** Durée de conservation en mois (§12.9) ; {@code null} = pas d'échéance. */
    @Column(name = "duree_conservation_mois")
    private Integer dureeConservationMois;

    /** Point de départ de la conservation : date du document (défaut), date de dépôt ou métadonnée date. */
    @Enumerated(EnumType.STRING)
    @Column(name = "point_depart", nullable = false, length = 20)
    private PointDepart pointDepart = PointDepart.DATE_DOCUMENT;

    /** Code de l'index date du plan servant de point de départ (point de départ METADONNEE). */
    @Column(name = "point_depart_index_code")
    private String pointDepartIndexCode;

    /**
     * Type actif : un type désactivé n'accepte plus de dépôt. Un type utilisé
     * ne se supprime pas (FK RESTRICT), il se désactive (§12.7).
     */
    @Column(name = "actif", nullable = false)
    private boolean actif = true;

    /** Niveau de confidentialité donné par défaut aux documents de ce type (§12.3). */
    @Enumerated(EnumType.STRING)
    @Column(name = "confidentialite_defaut", nullable = false)
    private Confidentialite confidentialiteDefaut = Confidentialite.PUBLIC;

    /** Plan d'indexation appliqué (facultatif). */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "plan_indexation_id")
    private PlanIndexation planIndexation;

    /** Formats de fichier autorisés (séparés par des virgules : pdf,docx…). */
    @Column(name = "type_autorise")
    private String typeAutorise;

    @Column(name = "taille_max_mo", nullable = false)
    private int tailleMaxMo;

    public TypeDocument(String code, String typeDeDocument) {
        this.code = code;
        this.typeDeDocument = typeDeDocument;
    }

    /**
     * Formats acceptes, eclates depuis la colonne stockee en CSV.
     *
     * <p>Le decoupage vivait en double dans les services, en methode privee :
     * deux endroits a corriger le jour ou la separation change. Il appartient a
     * l'entite, seule a savoir comment sa colonne est ecrite.</p>
     *
     * @return la liste en minuscules, vide si le type n'impose aucun format.
     */
    public java.util.List<String> formatsAutorises() {
        if (typeAutorise == null || typeAutorise.isBlank()) return java.util.List.of();
        return java.util.Arrays.stream(typeAutorise.split(","))
                .map(s -> s.trim().toLowerCase())
                .filter(s -> !s.isEmpty())
                .toList();
    }
}
