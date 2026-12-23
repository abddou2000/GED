package com.ipt.ged.typedocument;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ipt.ged.support.Comptes;
import com.ipt.ged.support.EcrituresSimultanees;
import com.ipt.ged.workflow.WorkflowGed;
import com.ipt.ged.workflow.WorkflowRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Deux administrateurs agissent en même temps sur un type de document : aucune
 * action n'annule l'autre.
 *
 * <p>La propriété oppose deux transactions distinctes : la classe n'est pas
 * {@code @Transactional}, et ce qu'elle crée est supprimé après chaque test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithUserDetails(Comptes.ADMIN)
class TypeDocumentConcurrenceTest {

    private static final String TYPES = "/api/v1/type-documents";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper om;
    @Autowired private TypeDocumentRepository types;
    @Autowired private WorkflowRepository regles;
    @Autowired private EcrituresSimultanees ecritures;

    private UUID typeId, regleId;

    @BeforeEach
    void creer() throws Exception {
        regleId = regles.save(new WorkflowGed("Règle simultanée")).getId();
        typeId = UUID.fromString(json(post(TYPES).contentType(APPLICATION_JSON).content(corps("Facture", 5)))
                .get("id").asText());
    }

    @AfterEach
    void supprimer() {
        types.deleteById(typeId);
        regles.deleteById(regleId);
    }

    @Test
    @DisplayName("Type désactivé pendant une modification : il reste désactivé")
    void desactivationPendantUneModification() throws Exception {
        ecritures.faireAttendre(this::desactiver, () -> modifier("Facture fournisseur", 5));

        assertFalse(type().get("actif").asBoolean(), "désactivation annulée par la modification");
        assertEquals("Facture fournisseur", type().get("typeDeDocument").asText());
    }

    @Test
    @DisplayName("Type désactivé pendant le rattachement d'une règle de workflow : il reste désactivé")
    void desactivationPendantUnRattachement() throws Exception {
        ecritures.faireAttendre(this::desactiver, () -> mvc.perform(put("/api/v1/workflow/types/" + typeId + "/regle")
                .contentType(APPLICATION_JSON).content(om.writeValueAsString(Map.of("regleId", regleId))))
                .andExpect(status().isNoContent()));

        assertFalse(type().get("actif").asBoolean(), "désactivation annulée par le rattachement");
        assertEquals(regleId.toString(), type().get("regleWorkflow").get("id").asText());
    }

    @Test
    @DisplayName("Type modifié pendant sa désactivation : la modification est gardée")
    void modificationPendantUneDesactivation() throws Exception {
        ecritures.faireAttendre(() -> modifier("Facture fournisseur", 5), this::desactiver);

        assertEquals("Facture fournisseur", type().get("typeDeDocument").asText(), "modification perdue");
        assertFalse(type().get("actif").asBoolean());
    }

    @Test
    @DisplayName("Deux modifications simultanées : la dernière s'applique en entier, sans mélange des deux")
    void deuxModifications() throws Exception {
        ecritures.faireAttendre(() -> modifier("Facture fournisseur", 5), () -> modifier("Facture", 10));

        assertEquals("Facture", type().get("typeDeDocument").asText(), "reste de la première modification");
        assertEquals(10, type().get("tailleMaxMo").asInt());
    }

    private JsonNode desactiver() throws Exception {
        return json(patch(TYPES + "/" + typeId + "/actif").param("actif", "false"));
    }

    private JsonNode modifier(String libelle, int tailleMaxMo) throws Exception {
        return json(put(TYPES + "/" + typeId).contentType(APPLICATION_JSON).content(corps(libelle, tailleMaxMo)));
    }

    private JsonNode type() throws Exception {
        return json(get(TYPES + "/" + typeId));
    }

    private JsonNode json(MockHttpServletRequestBuilder requete) throws Exception {
        return om.readTree(mvc.perform(requete).andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String corps(String libelle, int tailleMaxMo) throws Exception {
        return om.writeValueAsString(Map.of("typeDeDocument", libelle, "description", "Type de test",
                "typeAutorise", List.of("pdf"), "tailleMaxMo", tailleMaxMo));
    }
}
