package com.ipt.ged.identite;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ipt.ged.identite.session.ServiceSessions;
import com.ipt.ged.support.Comptes;
import com.ipt.ged.support.EcrituresSimultanees;
import com.ipt.ged.support.JeuDroits;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;

import java.util.UUID;
import java.util.function.Function;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Une session fermée pendant son renouvellement est bien fermée : le jeton émis
 * au même moment est révoqué avec les autres.
 *
 * <p>La fermeture attend la fin du renouvellement ; elle doit ensuite voir la
 * ligne qu'il vient d'ajouter. La propriété oppose deux transactions distinctes :
 * la classe n'est pas {@code @Transactional}, et les sessions ouvertes ici sont
 * supprimées après chaque test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SessionConcurrenceTest {

    private static final String COOKIE = "ged_renouvellement";
    private static final String CSRF = "X-GED-Renouvellement";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper om;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JeuDroits jeu;
    @Autowired private ServiceSessions sessions;
    @Autowired private EcrituresSimultanees ecritures;

    private UUID utilisateurId;

    /** Jetons remis par un renouvellement, et celui qu'il a consommé. */
    private record Jetons(String acces, String renouvellement, String consomme) {}

    @BeforeEach
    void identite() {
        utilisateurId = jeu.utilisateurId(Comptes.SECOND_ACTEUR);
    }

    @AfterEach
    void nettoyage() {
        jdbc.update("DELETE FROM session WHERE utilisateur_id = ?", utilisateurId);
    }

    @Test
    @DisplayName("Révocation par l'Administrateur pendant un renouvellement : aucune session ne reste ouverte")
    void revocationParLAdministrateur() throws Exception {
        fermerPendantUnRenouvellement(200, s -> delete("/api/v1/admin/utilisateurs/" + utilisateurId + "/sessions")
                .with(user(jeu.identite(Comptes.ADMIN))));
    }

    @Test
    @DisplayName("Déconnexion pendant un renouvellement : la session est fermée")
    void deconnexion() throws Exception {
        fermerPendantUnRenouvellement(204, s -> post("/api/v1/auth/logout")
                .header("Authorization", "Bearer " + s.acces()));
    }

    @Test
    @DisplayName("Jeton déjà consommé présenté pendant un renouvellement (vol présumé) : toute la famille tombe")
    void reutilisation() throws Exception {
        fermerPendantUnRenouvellement(401, s -> renouvellement(s.consomme()));
    }

    private void fermerPendantUnRenouvellement(int statut, Function<Jetons, RequestBuilder> fermeture) throws Exception {
        Jetons s = renouveler(sessions.ouvrir(utilisateurId, "127.0.0.1", "test").valeur());

        Jetons emis = ecritures.faireAttendre(() -> renouveler(s.renouvellement()),
                () -> mvc.perform(fermeture.apply(s)).andExpect(status().is(statut)));

        mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + emis.acces()))
                .andExpect(status().isUnauthorized());
        mvc.perform(renouvellement(emis.renouvellement())).andExpect(status().isUnauthorized());
    }

    private Jetons renouveler(String jeton) throws Exception {
        MockHttpServletResponse r = mvc.perform(renouvellement(jeton)).andExpect(status().isOk())
                .andReturn().getResponse();
        return new Jetons(om.readTree(r.getContentAsString()).get("token").asText(), r.getCookie(COOKIE).getValue(), jeton);
    }

    private static RequestBuilder renouvellement(String jeton) {
        return post("/api/v1/auth/refresh").header(CSRF, "1").cookie(new Cookie(COOKIE, jeton));
    }
}
