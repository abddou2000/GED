package com.ipt.ged.document;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ipt.ged.autorisation.Confidentialite;
import com.ipt.ged.identite.Role;
import com.ipt.ged.support.Comptes;
import com.ipt.ged.support.JeuDroits;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Remarques MMED du 23/12/2026 : filtres de la liste des documents (type,
 * dossier avec ses sous-dossiers, date, déposant) et chemin complet des dossiers
 * proposés au déplacement. Données fictives.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithUserDetails(Comptes.ADMIN)
class FiltresListeApiTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper om;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JeuDroits jeu;

    private String s;
    private UUID racine, appels, appels2025, marches, marches2025;
    private UUID typeAvis, typeMarche;
    private UUID avis, avisAncien, marche;

    @BeforeEach
    void preparer() {
        s = UUID.randomUUID().toString().substring(0, 6);
        racine = jeu.noeud("Commande " + s, null);
        appels = jeu.noeud("Appels " + s, racine);
        appels2025 = jeu.noeud("2025", appels);
        marches = jeu.noeud("Marches " + s, racine);
        marches2025 = jeu.noeud("2025", marches);
        typeAvis = jeu.type(appels2025, Confidentialite.PUBLIC);
        typeMarche = jeu.type(marches2025, Confidentialite.PUBLIC);
        avis = document("Avis " + s, typeAvis, "2025-03-10", Comptes.ADMIN);
        avisAncien = document("Avis ancien " + s, typeAvis, "2024-06-01", Comptes.ADMIN);
        marche = document("Marche " + s, typeMarche, "2025-09-15", null);
    }

    private UUID document(String nom, UUID type, String date, String deposant) {
        UUID id = jeu.document(nom, type, Confidentialite.PUBLIC, null);
        jdbc.update("UPDATE document SET date_document = ?, deposant_utilisateur_id = ? WHERE id = ?",
                Date.valueOf(date), deposant == null ? null : jeu.utilisateurId(deposant), id);
        return id;
    }

    private List<UUID> liste(String... params) throws Exception {
        MockHttpServletRequestBuilder r = get("/api/v1/documents").param("size", "200").param("search", s);
        for (int i = 0; i < params.length; i += 2) r.param(params[i], params[i + 1]);
        JsonNode p = om.readTree(mvc.perform(r).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
        List<UUID> ids = new ArrayList<>();
        p.get("content").forEach(d -> ids.add(UUID.fromString(d.get("id").asText())));
        assertThat(p.get("total").asInt()).as("le total suit les filtres").isEqualTo(ids.size());
        return ids;
    }

    @Test
    @DisplayName("Sans filtre : tous les documents ; par type de document : ce type seulement")
    void parType() throws Exception {
        assertThat(liste()).containsExactlyInAnyOrder(avis, avisAncien, marche);
        assertThat(liste("typeDocumentId", typeAvis.toString())).containsExactlyInAnyOrder(avis, avisAncien);
        assertThat(liste("typeDocumentId", typeMarche.toString())).containsExactly(marche);
    }

    @Test
    @DisplayName("Par dossier : le dossier seul, ou avec ses sous-dossiers à tous les niveaux (rattachements compris)")
    void parDossier() throws Exception {
        assertThat(liste("workspaceId", racine.toString())).as("rien directement dans l'espace").isEmpty();
        assertThat(liste("workspaceId", racine.toString(), "sousDossiers", "true"))
                .containsExactlyInAnyOrder(avis, avisAncien, marche);
        assertThat(liste("workspaceId", appels.toString(), "sousDossiers", "true"))
                .containsExactlyInAnyOrder(avis, avisAncien);
        assertThat(liste("workspaceId", marches2025.toString(), "sousDossiers", "true")).containsExactly(marche);

        jdbc.update("INSERT INTO document_rattachement (document_id, noeud_id) VALUES (?, ?)", avis, marches2025);
        assertThat(liste("workspaceId", marches.toString(), "sousDossiers", "true"))
                .containsExactlyInAnyOrder(avis, marche);
        assertThat(liste("workspaceId", UUID.randomUUID().toString(), "sousDossiers", "true"))
                .as("dossier inconnu").isEmpty();
    }

    @Test
    @DisplayName("Par date du document (bornes incluses) et par déposant ; filtres combinés en ET")
    void parDateEtDeposant() throws Exception {
        assertThat(liste("dateDocumentDu", "2025-03-10")).containsExactlyInAnyOrder(avis, marche);
        assertThat(liste("dateDocumentAu", "2025-03-10")).containsExactlyInAnyOrder(avis, avisAncien);
        assertThat(liste("dateDocumentDu", "2025-01-01", "dateDocumentAu", "2025-06-30")).containsExactly(avis);

        String admin = jeu.utilisateurId(Comptes.ADMIN).toString();
        assertThat(liste("deposantUtilisateurId", admin)).containsExactlyInAnyOrder(avis, avisAncien);
        assertThat(liste("deposantUtilisateurId", admin, "workspaceId", racine.toString(), "sousDossiers", "true",
                "typeDocumentId", typeAvis.toString(), "dateDocumentDu", "2025-01-01")).containsExactly(avis);
        mvc.perform(get("/api/v1/documents").param("dateDocumentDu", "10/03/2025")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Droits : filtrer par un dossier parent ne montre jamais un document hors du périmètre")
    void droits() throws Exception {
        jeu.identite(Comptes.SANS_ROLE);
        jeu.habiliter(Comptes.SANS_ROLE, Role.UTILISATEUR_STANDARD, appels, null);
        var qui = user(jeu.identite(Comptes.SANS_ROLE));
        JsonNode p = om.readTree(mvc.perform(get("/api/v1/documents").param("search", s)
                        .param("workspaceId", racine.toString()).param("sousDossiers", "true").with(qui))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        List<String> ids = new ArrayList<>();
        p.get("content").forEach(d -> ids.add(d.get("id").asText()));
        assertThat(ids).containsExactlyInAnyOrder(avis.toString(), avisAncien.toString());
        assertThat(p.get("total").asInt()).isEqualTo(2);
    }

    @Test
    @DisplayName("Dossiers proposés : chemin complet, deux dossiers « 2025 » ne se confondent plus")
    void cheminComplet() throws Exception {
        JsonNode l = om.readTree(mvc.perform(get("/api/v1/workspaces/for-select")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        List<String> chemins = new ArrayList<>();
        l.forEach(n -> {
            if (List.of(appels2025.toString(), marches2025.toString(), racine.toString()).contains(n.get("id").asText())) {
                chemins.add(n.get("name").asText() + " = " + n.get("chemin").asText());
            }
        });
        assertThat(chemins).as("dans l'ordre des chemins").containsExactly(
                "Commande " + s + " = Commande " + s,
                "2025 = Commande " + s + " › Appels " + s + " › 2025",
                "2025 = Commande " + s + " › Marches " + s + " › 2025");
    }
}
