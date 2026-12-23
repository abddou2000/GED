package com.ipt.ged.identite.session;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.IntSupplier;

public interface SessionRepository extends JpaRepository<SessionUtilisateur, UUID> {

    /**
     * Ligne du jeton présenté, verrouillée : deux renouvellements simultanés avec
     * le même jeton se sérialisent, et le second voit le premier l'avoir consommé.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SessionUtilisateur s where s.empreinte = :empreinte")
    Optional<SessionUtilisateur> findByEmpreintePourMiseAJour(@Param("empreinte") String empreinte);

    /** Vrai tant que la famille a un jeton courant valide : sert au contrôle de chaque requête. */
    @Query("""
           select count(s) > 0 from SessionUtilisateur s
            where s.familleId = :famille and s.revoqueeLe is null
              and s.consommeLe is null and s.expireLe > :maintenant""")
    boolean familleActive(@Param("famille") UUID famille, @Param("maintenant") Instant maintenant);

    /** Ferme une session, jeton émis par un renouvellement simultané compris. Rend le nombre de lignes révoquées. */
    default int revoquerFamille(UUID famille, MotifRevocation motif, Instant instant) {
        return jusquAuDernier(() -> revoquerLignesFamille(famille, motif, instant));
    }

    /** Ferme toutes les sessions d'un utilisateur, comme {@link #revoquerFamille}. */
    default int revoquerUtilisateur(UUID utilisateur, MotifRevocation motif, Instant instant) {
        return jusquAuDernier(() -> revoquerLignesUtilisateur(utilisateur, motif, instant));
    }

    /**
     * Répète la révocation jusqu'à ne plus trouver de ligne ouverte. Un
     * renouvellement en cours la fait attendre puis ajoute le jeton suivant, que
     * la requête déjà lancée ne voit pas : en un seul passage, la session
     * resterait ouverte.
     */
    private static int jusquAuDernier(IntSupplier revocation) {
        int total = 0;
        for (int n = revocation.getAsInt(); n > 0; n = revocation.getAsInt()) {
            total += n;
        }
        return total;
    }

    /** Un seul passage : appeler {@link #revoquerFamille}. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
           update SessionUtilisateur s set s.revoqueeLe = :instant, s.motifRevocation = :motif
            where s.familleId = :famille and s.revoqueeLe is null""")
    int revoquerLignesFamille(@Param("famille") UUID famille, @Param("motif") MotifRevocation motif,
                              @Param("instant") Instant instant);

    /** Un seul passage : appeler {@link #revoquerUtilisateur}. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
           update SessionUtilisateur s set s.revoqueeLe = :instant, s.motifRevocation = :motif
            where s.utilisateurId = :utilisateur and s.revoqueeLe is null""")
    int revoquerLignesUtilisateur(@Param("utilisateur") UUID utilisateur, @Param("motif") MotifRevocation motif,
                                  @Param("instant") Instant instant);

    /** Jetons courants encore valables d'un utilisateur : une ligne par session ouverte. */
    @Query("""
           select s from SessionUtilisateur s
            where s.utilisateurId = :utilisateur and s.revoqueeLe is null
              and s.consommeLe is null and s.expireLe > :maintenant
            order by s.creeLe desc""")
    List<SessionUtilisateur> sessionsOuvertes(@Param("utilisateur") UUID utilisateur,
                                              @Param("maintenant") Instant maintenant);

    /** Ménage : les lignes dont la borne absolue est passée depuis longtemps n'apprennent plus rien. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from SessionUtilisateur s where s.utilisateurId = :utilisateur and s.expireLe < :avant")
    int purgerAnciennes(@Param("utilisateur") UUID utilisateur, @Param("avant") Instant avant);
}
