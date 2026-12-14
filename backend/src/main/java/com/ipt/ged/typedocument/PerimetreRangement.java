package com.ipt.ged.typedocument;

import com.ipt.ged.workspace.UsageEspace;
import com.ipt.ged.workspace.WorkSpace;

/**
 * Périmètre de rangement d'un type de document (évolution MMED du 14/12/2026,
 * demande 1) : où un document de ce type peut être rangé.
 *
 * <ul>
 *   <li>Type <b>sans dossier</b> : il vaut pour tous les dossiers ; le dossier
 *       est choisi à chaque dépôt.</li>
 *   <li>Type <b>avec dossier</b> : ce dossier et tous ses sous-dossiers ; et,
 *       comme avant (D12, ANO-F-016), tout dossier du même espace d'échange.</li>
 * </ul>
 *
 * <p>Les droits (Déposer sur le dossier choisi) restent vérifiés à part, par le
 * point d'application unique.</p>
 */
public final class PerimetreRangement {

    private PerimetreRangement() {
    }

    /** Vrai si un document du type peut être rangé dans ce dossier. */
    public static boolean admet(TypeDocument type, WorkSpace dossier) {
        WorkSpace duType = type.getWorkspace();
        return duType == null || contient(duType, dossier) || memeEspaceEchange(duType, dossier);
    }

    /** Vrai si {@code dossier} est {@code racine} ou l'un de ses descendants. */
    public static boolean contient(WorkSpace racine, WorkSpace dossier) {
        if (racine == null || dossier == null) return false;
        for (WorkSpace n = dossier; n != null; n = n.getParent()) {
            if (n.getId().equals(racine.getId())) return true;
        }
        return false;
    }

    /**
     * Deux nœuds du même espace d'échange (D12) : même espace racine, d'usage
     * ECHANGE. L'usage d'un dossier est celui de son espace ; il est lu sur
     * l'espace, dont la valeur en mémoire est toujours exacte.
     */
    public static boolean memeEspaceEchange(WorkSpace a, WorkSpace b) {
        if (a == null || b == null) return false;
        WorkSpace ea = espace(a);
        WorkSpace eb = espace(b);
        return ea.getId().equals(eb.getId()) && ea.getUsageEspace() == UsageEspace.ECHANGE;
    }

    /**
     * Dossier où un changement de type range le document, ou {@code null} s'il
     * reste où il est : type valable partout, ou document déjà dans le dossier du
     * nouveau type ou l'un de ses sous-dossiers. Sinon, comme avant, le dossier
     * du nouveau type.
     */
    public static WorkSpace destinationAuChangementDeType(TypeDocument nouveau, WorkSpace actuel) {
        WorkSpace duType = nouveau.getWorkspace();
        if (duType == null) return null;
        if (contient(duType, actuel)) return null;
        return duType;
    }

    private static WorkSpace espace(WorkSpace n) {
        WorkSpace e = n;
        while (e.getParent() != null) e = e.getParent();
        return e;
    }
}
