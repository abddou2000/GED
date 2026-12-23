package com.ipt.ged.support;

import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * Deux écritures simultanées dans un ordre imposé : la course se reproduit à
 * chaque exécution au lieu de dépendre du hasard.
 *
 * <p>Les deux transactions sont réellement validées : la classe de test qui s'en
 * sert n'est pas {@code @Transactional} et nettoie ce qu'elle crée.
 */
@Component
public class EcrituresSimultanees {

    private static final long ATTENTE_SECONDES = 10;

    private final TransactionTemplate transaction;
    private final EntityManager em;
    private final JdbcTemplate jdbc;

    public EcrituresSimultanees(PlatformTransactionManager transactions, EntityManager em, JdbcTemplate jdbc) {
        this.transaction = new TransactionTemplate(transactions);
        this.em = em;
        this.jdbc = jdbc;
    }

    /**
     * Envoie {@code premiere} à la base sans la valider, lance {@code seconde} dans
     * un autre fil sous la même identité, puis valide {@code premiere} une fois que
     * {@code seconde}, déjà commencée, attend l'un de ses verrous.
     *
     * @return le résultat de {@code premiere}
     */
    public <T> T faireAttendre(Callable<T> premiere, Callable<?> seconde) throws Exception {
        FutureTask<?> enAttente = new FutureTask<>(seconde);
        ExecutorService autreFil = new DelegatingSecurityContextExecutorService(
                Executors.newSingleThreadExecutor(), TestSecurityContextHolder.getContext());
        try {
            T resultat = transaction.execute(statut -> {
                try {
                    T r = premiere.call();
                    em.flush();
                    autreFil.execute(enAttente);
                    attendreLeBlocage(enAttente);
                    return r;
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            enAttente.get(ATTENTE_SECONDES, TimeUnit.SECONDS);
            return resultat;
        } finally {
            autreFil.shutdownNow();
        }
    }

    /** {@code pg_locks} est lue en direct ; {@code pg_stat_activity} serait figée pendant la transaction. */
    private void attendreLeBlocage(Future<?> seconde) throws Exception {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(ATTENTE_SECONDES);
        while (System.nanoTime() < limite) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM pg_locks
                                    WHERE NOT granted AND pg_backend_pid() = ANY (pg_blocking_pids(pid)))""",
                    Boolean.class))) {
                return;
            }
            if (seconde.isDone()) {
                seconde.get();
                break;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("la seconde écriture n'attend pas la première : elles ne se croisent pas");
    }
}
