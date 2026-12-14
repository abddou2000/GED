package com.ipt.ged.typedocument;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ipt.ged.autorisation.Confidentialite;
import com.ipt.ged.document.UploadDocumentRepository;
import com.ipt.ged.identite.Role;
import com.ipt.ged.support.Comptes;
import com.ipt.ged.support.IdentitesDeTest;
import com.ipt.ged.support.JeuDroits;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Évolution MMED du 14/12/2026 (demande 1) : un type de document créé une seule
 * fois, valable pour tous les dossiers ou limité à un périmètre (son dossier et
 * ses sous-dossiers) ; choix du dossier au dépôt ; code généré automatiquement.
 * Le comportement d'avant reste celui d'un type rattaché à un dossier quand
 * aucun dossier n'est choisi.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@WithUserDetails(Comptes.ADMIN)
class TypeSansDossierApiTest {

    private static final String TYPES = "/api/v1/type-documents";
    private static final String DOCS = "/api/v1/documents";
    private static final String U = Comptes.SANS_ROLE;

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper om;
    @Autowired private JeuDroits jeu;
    @Autowired private IdentitesDeTest identites;
    @Autowired private UploadDocumentRepository documents;
    @Autowired private TypeDocumentRepository types;

    private UUID marches, an2025, marche12, marche15, finance;
    private String suffixe;

    @BeforeEach
    void arborescence() {
        suffixe = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        marches = jeu.noeud("Marchés " + suffixe, null);
        an2025 = jeu.noeud("2025", marches);
        marche12 = jeu.noeud("Marché 12-2025", an2025);
        marche15 = jeu.noeud("Marché 15-2025", an2025);
        finance = jeu.noeud("Finance " + suffixe, null);
    }

    private RequestPostProcessor comme(String identifiant) {
        return user(identites.loadUserByUsername(identifiant));
    }

    private JsonNode json(ResultActions r) throws Exception {
        return om.readTree(r.andReturn().getResponse().getContentAsString());
    }

    /** Type créé par l'API d'administration, sans code ; {@code dossier} null = valable partout. */
    private JsonNode creerType(String libelle, UUID dossier) throws Exception {
        Map<String, Object> corps = new LinkedHashMap<>();
        corps.put("typeDeDocument", libelle);
        corps.put("description", "Type de test");
        if (dossier != null) corps.put("workspaceId", dossier);
        corps.put("typeAutorise", List.of("pdf"));
        corps.put("tailleMaxMo", 5);
        return json(mvc.perform(post(TYPES).contentType(APPLICATION_JSON).content(om.writeValueAsString(corps)))
                .andExpect(status().isCreated()));
    }

    private UUID id(JsonNode n) {
        return UUID.fromString(n.get("id").asText());
    }

    private MockMultipartHttpServletRequestBuilder depot(UUID typeId, UUID dossier) {
        MockMultipartHttpServletRequestBuilder r = (MockMultipartHttpServletRequestBuilder) multipart(DOCS)
                .file(new MockMultipartFile("file", "piece.pdf", "application/pdf",
                        com.ipt.ged.support.Pdfs.pdf("pièce " + UUID.randomUUID())))
                .param("typeDocumentId", typeId.toString());
        if (dossier != null) r.param("noeudId", dossier.toString());
        return r;
    }

    private UUID deposer(UUID typeId, UUID dossier) throws Exception {
        return id(json(mvc.perform(depot(typeId, dossier)).andExpect(status().isCreated())));
    }

    private void changerType(UUID doc, UUID typeId) throws Exception {
        mvc.perform(put(DOCS + "/" + doc).contentType(APPLICATION_JSON)
                .content("{\"typeDocumentId\":\"" + typeId + "\"}")).andExpect(status().isOk());
    }

    private UUID dossierDe(UUID doc) {
        return documents.findById(doc).orElseThrow().getWorkspace().getId();
    }

    private static List<String> valeurs(JsonNode liste, String champ) {
        List<String> l = new ArrayList<>();
        liste.forEach(n -> l.add(n.get(champ).isNull() ? null : n.get(champ).asText()));
        return l;
    }

    @Test
    @DisplayName("Type créé sans dossier ni code : code tiré du libellé, rendu unique ; il figure dans la liste triée par espace")
    void typeSansDossierNiCode() throws Exception {
        JsonNode t = creerType("Décompte provisoire " + suffixe, null);
        assertEquals("DECOMPTE-PROVISOIRE-" + suffixe, t.get("code").asText());
        assertTrue(t.get("workspace").isNull(), "aucun dossier : valable pour tous les dossiers");
        assertNull(types.findById(id(t)).orElseThrow().getWorkspace());

        JsonNode second = creerType("Décompte provisoire " + suffixe, null);
        assertEquals("DECOMPTE-PROVISOIRE-" + suffixe + "-2", second.get("code").asText());

        // Le tri par espace ne fait pas disparaître les types sans dossier (jointure externe).
        JsonNode page = json(mvc.perform(get(TYPES).param("search", "Décompte provisoire " + suffixe)
                .param("sortBy", "workspace.name").param("sortDir", "asc")).andExpect(status().isOk()));
        assertEquals(2, page.get("content").size());

        // Modification sans code : le code est gardé ; un dossier peut être ajouté ensuite.
        Map<String, Object> corps = new LinkedHashMap<>();
        corps.put("typeDeDocument", "Décompte provisoire " + suffixe);
        corps.put("description", "Type de test");
        corps.put("workspaceId", marches);
        corps.put("typeAutorise", List.of("pdf"));
        corps.put("tailleMaxMo", 5);
        mvc.perform(put(TYPES + "/" + id(t)).contentType(APPLICATION_JSON).content(om.writeValueAsString(corps)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("DECOMPTE-PROVISOIRE-" + suffixe))
                .andExpect(jsonPath("$.workspace.id").value(marches.toString()));
    }

    @Test
    @DisplayName("Type valable partout : dossier obligatoire au dépôt (422 EMPLACEMENT_OBLIGATOIRE), puis rangé dans le dossier choisi")
    void depotTypeGlobal() throws Exception {
        UUID global = id(creerType("Ordre de service " + suffixe, null));

        mvc.perform(depot(global, null)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("EMPLACEMENT_OBLIGATOIRE"));

        // Un utilisateur habilité sur l'année range la pièce dans le dossier du marché.
        jeu.habiliter(U, Role.UTILISATEUR_STANDARD, an2025, null);
        MockMultipartHttpServletRequestBuilder r = depot(global, marche12);
        r.with(comme(U));
        UUID doc = id(json(mvc.perform(r).andExpect(status().isCreated())
                .andExpect(jsonPath("$.workspace.id").value(marche12.toString()))));
        assertEquals(marche12, dossierDe(doc));

        // Sans droit sur le dossier choisi : introuvable, comme tout nœud hors périmètre de droits.
        MockMultipartHttpServletRequestBuilder ailleurs = depot(global, finance);
        ailleurs.with(comme(U));
        mvc.perform(ailleurs).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Type rattaché à un dossier : sous-dossiers admis (périmètre), dossier du type par défaut, hors périmètre refusé")
    void perimetreDuType() throws Exception {
        UUID typeMarches = jeu.type(marches, Confidentialite.PUBLIC);

        UUID parDefaut = deposer(typeMarches, null);
        assertEquals(marches, dossierDe(parDefaut), "sans choix, comme avant : le dossier du type");

        UUID dansLeMarche = deposer(typeMarches, marche12);
        assertEquals(marche12, dossierDe(dansLeMarche));

        mvc.perform(depot(typeMarches, finance)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("EMPLACEMENT_HORS_ESPACE_ECHANGE"));
    }

    @Test
    @DisplayName("Types proposés au dépôt depuis un dossier : valables partout ou dont le périmètre couvre le dossier")
    void typesProposesPourUnDossier() throws Exception {
        UUID global = id(creerType("Facture " + suffixe, null));
        UUID typeMarches = jeu.type(marches, Confidentialite.PUBLIC);
        UUID typeFinance = jeu.type(finance, Confidentialite.PUBLIC);

        JsonNode pourMarche = json(mvc.perform(get(TYPES + "/for-select").param("dossierId", marche12.toString()))
                .andExpect(status().isOk()));
        List<String> ids = valeurs(pourMarche, "id");
        assertTrue(ids.contains(global.toString()));
        assertTrue(ids.contains(typeMarches.toString()));
        assertFalse(ids.contains(typeFinance.toString()), "le type de la Finance ne vaut pas pour un marché");

        JsonNode tous = json(mvc.perform(get(TYPES + "/for-select")).andExpect(status().isOk()));
        List<String> tousIds = valeurs(tous, "id");
        assertTrue(tousIds.containsAll(List.of(global.toString(), typeMarches.toString(), typeFinance.toString())));
        for (JsonNode n : tous) {
            if (n.get("id").asText().equals(global.toString())) assertTrue(n.get("dossierId").isNull());
            if (n.get("id").asText().equals(typeMarches.toString())) {
                assertEquals(marches.toString(), n.get("dossierId").asText());
            }
        }
    }

    @Test
    @DisplayName("Dossiers proposés au dépôt : ceux du périmètre où l'on peut Déposer, libellés par leur chemin")
    void dossiersProposesAuDepot() throws Exception {
        UUID global = id(creerType("Attachement " + suffixe, null));
        UUID typeMarches = jeu.type(marches, Confidentialite.PUBLIC);

        // Utilisateur habilité sur l'année seulement : l'année et ses marchés, rien d'autre.
        jeu.habiliter(U, Role.UTILISATEUR_STANDARD, an2025, null);
        JsonNode pourU = json(mvc.perform(get(TYPES + "/" + global + "/dossiers-depot").with(comme(U)))
                .andExpect(status().isOk()));
        List<String> idsU = valeurs(pourU, "id");
        assertTrue(idsU.containsAll(List.of(an2025.toString(), marche12.toString(), marche15.toString())));
        assertFalse(idsU.contains(marches.toString()));
        assertFalse(idsU.contains(finance.toString()));
        assertTrue(valeurs(pourU, "name").contains("Marchés " + suffixe + " › 2025 › Marché 12-2025"));

        // Administrateur, type rattaché à « Marchés » : le périmètre seul, dossier du type signalé.
        JsonNode pourAdmin = json(mvc.perform(get(TYPES + "/" + typeMarches + "/dossiers-depot"))
                .andExpect(status().isOk()));
        List<String> idsA = valeurs(pourAdmin, "id");
        assertTrue(idsA.containsAll(List.of(marches.toString(), an2025.toString(), marche12.toString())));
        assertFalse(idsA.contains(finance.toString()));
        for (JsonNode n : pourAdmin) {
            assertEquals(n.get("id").asText().equals(marches.toString()), n.get("dossierDuType").asBoolean());
        }
    }

    @Test
    @DisplayName("Changement de type : le document reste dans le périmètre ou pour un type global ; sinon, comme avant, il rejoint le dossier du type")
    void changementDeType() throws Exception {
        UUID typeMarches = jeu.type(marches, Confidentialite.PUBLIC);
        UUID autreTypeMarches = jeu.type(marches, Confidentialite.PUBLIC);
        UUID global = id(creerType("PV de réception " + suffixe, null));
        UUID typeFinance = jeu.type(finance, Confidentialite.PUBLIC);

        UUID doc = deposer(typeMarches, marche12);
        changerType(doc, autreTypeMarches);
        assertEquals(marche12, dossierDe(doc), "déjà dans le périmètre du nouveau type");
        changerType(doc, global);
        assertEquals(marche12, dossierDe(doc), "type valable partout : le document reste");
        changerType(doc, typeFinance);
        assertEquals(finance, dossierDe(doc), "hors périmètre : dossier du nouveau type, comme avant");
    }

    @Test
    @DisplayName("Espace et sous-dossier créés sans code : code tiré du nom ; code saisi gardé")
    void espaceSansCode() throws Exception {
        String admin = jeu.employeId(Comptes.ADMIN).toString();
        JsonNode cree = json(mvc.perform(post("/api/v1/workspaces").contentType(APPLICATION_JSON)
                        .content("{\"name\":\"Marché 03-2026 " + suffixe + "\",\"employeId\":\"" + admin
                                + "\",\"parentId\":\"" + an2025 + "\"}"))
                .andExpect(status().isCreated()));
        assertEquals("MARCHE-03-2026-" + suffixe, cree.get("code").asText());

        mvc.perform(post("/api/v1/workspaces").contentType(APPLICATION_JSON)
                        .content("{\"name\":\"Lot " + suffixe + "\",\"code\":\"LOT-SAISI-" + suffixe
                                + "\",\"employeId\":\"" + admin + "\",\"parentId\":\"" + an2025 + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("LOT-SAISI-" + suffixe));
    }

    @Test
    @DisplayName("Code proposé pendant la saisie : celui que donne la création, suffixe d'unicité compris")
    void codeProposePendantLaSaisie() throws Exception {
        String libelle = "Ordre de service " + suffixe;
        mvc.perform(get(TYPES + "/code-propose").param("nom", libelle))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ORDRE-DE-SERVICE-" + suffixe));
        assertEquals("ORDRE-DE-SERVICE-" + suffixe, creerType(libelle, null).get("code").asText());
        mvc.perform(get(TYPES + "/code-propose").param("nom", libelle))
                .andExpect(jsonPath("$.code").value("ORDRE-DE-SERVICE-" + suffixe + "-2"));

        // Sous-dossier : l'aperçu est le code enregistré ; le même nom ailleurs reçoit le suffixe.
        String nom = "Marché 20-2025 " + suffixe;
        String espaces = "/api/v1/workspaces";
        mvc.perform(get(espaces + "/code-propose").param("nom", nom).param("parentId", an2025.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("MARCHE-20-2025-" + suffixe));
        mvc.perform(post(espaces).contentType(APPLICATION_JSON)
                        .content("{\"name\":\"" + nom + "\",\"employeId\":\"" + jeu.employeId(Comptes.ADMIN)
                                + "\",\"parentId\":\"" + an2025 + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("MARCHE-20-2025-" + suffixe));
        mvc.perform(get(espaces + "/code-propose").param("nom", nom).param("parentId", marche12.toString()))
                .andExpect(jsonPath("$.code").value("MARCHE-20-2025-" + suffixe + "-2"));

        // Les codes d'espaces ne sont proposés qu'à la gestion des espaces (ils révèlent les codes pris).
        mvc.perform(get(espaces + "/code-propose").param("nom", nom).with(comme(U)))
                .andExpect(status().isForbidden());
    }
}
