package com.ipt.ged.fichier;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ipt.ged.employe.EmployeRepository;
import com.ipt.ged.fichier.controle.Echantillons;
import com.ipt.ged.index.IndexField;
import com.ipt.ged.index.IndexFieldType;
import com.ipt.ged.index.IndexRepository;
import com.ipt.ged.planindexation.PlanIndexation;
import com.ipt.ged.planindexation.PlanIndexationRepository;
import com.ipt.ged.support.Comptes;
import com.ipt.ged.workflow.WorkflowGed;
import com.ipt.ged.workflow.WorkflowRepository;
import com.ipt.ged.workspace.WorkSpace;
import com.ipt.ged.workspace.WorkSpaceRepository;
import com.ipt.ged.workspace.WorkspaceStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * ZIP, images et vidéos rangés tels quels (remarques MMED du 23/12/2026) : dossiers des
 * concurrents à archiver en ZIP, photos et vidéos de la communication. Le dépôt passe les
 * mêmes contrôles (taille, type réel, antivirus) ; le contenu n'est ni lu ni indexé.
 */
@SpringBootTest(properties = {"ged.ocr.chaine.actif=true", "ged.ocr.chaine.workers=0",
        "ged.indexation.lecture-contenu.actif=true"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@WithUserDetails(Comptes.ADMIN)
class FichiersTelsQuelsApiTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper om;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EmployeRepository employes;
    @Autowired private WorkflowRepository circuits;
    @Autowired private WorkSpaceRepository dossiers;
    @Autowired private PlanIndexationRepository plans;
    @Autowired private IndexRepository index;

    private String suffixe;
    private UUID dossierId;

    @BeforeEach
    void preparer() {
        suffixe = UUID.randomUUID().toString().substring(0, 8);
        WorkSpace w = new WorkSpace("Concurrents " + suffixe, "WS-TQ-" + suffixe);
        w.setStatus(WorkspaceStatus.ACTIF);
        w.setOwner(employes.findById(Comptes.idAdmin(employes)).orElseThrow());
        w.setWorkflow(circuits.save(new WorkflowGed("WF tels quels " + suffixe)));
        dossierId = dossiers.save(w).getId();
    }

    private UUID type(UUID planId, String... formats) throws Exception {
        Map<String, Object> corps = new TreeMap<>(Map.of("typeDeDocument", "Type " + String.join("-", formats) + " " + suffixe,
                "description", "Rangés tels quels", "workspaceId", dossierId, "typeAutorise", List.of(formats), "tailleMaxMo", 5));
        if (planId != null) corps.put("planIndexationId", planId);
        String json = mvc.perform(post("/api/v1/type-documents").contentType(MediaType.APPLICATION_JSON)
                        .content(om.writeValueAsString(corps)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.typeAutorise.length()").value(formats.length))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return UUID.fromString(om.readTree(json).get("id").asText());
    }

    private ResultActions depot(UUID typeId, String nom, byte[] contenu) throws Exception {
        return mvc.perform(multipart("/api/v1/documents")
                .file(new MockMultipartFile("file", nom, "application/octet-stream", contenu))
                .param("typeDocumentId", typeId.toString()));
    }

    private JsonNode depose(UUID typeId, String nom, byte[] contenu) throws Exception {
        return om.readTree(depot(typeId, nom, contenu).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private long travauxOcr(JsonNode doc) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM ocr_job WHERE document_id = ?", Long.class,
                UUID.fromString(doc.get("id").asText()));
        return n == null ? 0 : n;
    }

    @Test
    @DisplayName("ZIP, photo et vidéo : déposés sans index à saisir ni lecture du texte, rendus à l'identique")
    void rangesTelsQuels() throws Exception {
        UUID typeId = type(null, "zip", "image", "video");
        for (Map.Entry<String, byte[]> f : Map.of("BID-1.zip", Echantillons.zipQuelconque(),
                "photo.jpg", Echantillons.image("jpeg"), "film.mp4", Echantillons.mp4("isom")).entrySet()) {
            JsonNode doc = depose(typeId, f.getKey(), f.getValue());
            assertEquals("SANS_PLAN", doc.get("statutIndexation").asText(), f.getKey());
            assertTrue(doc.get("statutOcr") == null || doc.get("statutOcr").isNull(), f.getKey());
            assertEquals(0, travauxOcr(doc), "aucune reconnaissance du texte pour " + f.getKey());
            assertEquals(f.getKey(), doc.get("fileName").asText());
            assertArrayEquals(f.getValue(), mvc.perform(get("/api/v1/documents/" + doc.get("id").asText() + "/download"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        }
    }

    @Test
    @DisplayName("Aperçu : la photo et la vidéo s'affichent ; le ZIP renvoie au téléchargement (415)")
    void apercus() throws Exception {
        UUID typeId = type(null, "zip", "image", "video");
        JsonNode photo = depose(typeId, "photo.jpg", Echantillons.image("jpeg"));
        mvc.perform(get("/api/v1/versions/{id}/apercu", photo.at("/versions/0/id").asText()))
                .andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/jpeg"));
        JsonNode film = depose(typeId, "film.mov", Echantillons.mp4("qt  "));
        mvc.perform(get("/api/v1/versions/{id}/apercu", film.at("/versions/0/id").asText()))
                .andExpect(status().isOk()).andExpect(header().string("Content-Type", "video/mp4"));
        JsonNode zip = depose(typeId, "BID-1.zip", Echantillons.zipQuelconque());
        mvc.perform(get("/api/v1/versions/{id}/apercu", zip.at("/versions/0/id").asText()))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value("APERCU_NON_DISPONIBLE"));
    }

    @Test
    @DisplayName("Le contenu décide toujours : programme ou PDF renommé en .zip refusé (415) ; ZIP refusé par un type « pdf »")
    void refus() throws Exception {
        UUID zips = type(null, "zip");
        depot(zips, "BID-1.zip", Echantillons.executable()).andExpect(status().isUnsupportedMediaType());
        depot(zips, "BID-1.zip", Echantillons.pdf()).andExpect(status().isUnsupportedMediaType());
        depot(type(null, "pdf"), "BID-1.zip", Echantillons.zipQuelconque()).andExpect(status().isUnsupportedMediaType());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM document WHERE noeud_principal_id = ?", Long.class, dossierId));
    }

    @Test
    @DisplayName("Type qui accepte aussi des PDF : une image y reste un scan, son texte est reconnu")
    void scansInchanges() throws Exception {
        UUID typeId = type(null, "pdf", "image");
        JsonNode scan = om.readTree(depot(typeId, "courrier.jpg", Echantillons.image("jpeg")).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertEquals("EN_ATTENTE_OCR", scan.get("statutOcr").asText());
        assertEquals(1, travauxOcr(scan));
    }

    @Test
    @DisplayName("Formulaire de dépôt : les extensions acceptées sont annoncées une par une")
    void extensionsAnnoncees() throws Exception {
        UUID typeId = type(null, "zip", "image");
        String json = mvc.perform(get("/api/v1/type-documents/for-select")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        for (JsonNode t : om.readTree(json)) {
            if (!t.get("id").asText().equals(typeId.toString())) continue;
            assertEquals("[\"zip\",\"jpg\",\"jpeg\",\"png\",\"gif\",\"bmp\",\"tif\",\"tiff\",\"webp\",\"heic\"]",
                    t.get("formats").toString());
            assertTrue(t.get("telQuel").asBoolean());
            return;
        }
        fail("type absent de la liste de choix");
    }

    @Test
    @DisplayName("Plan d'indexation à repères sur un type d'images : le contenu n'est pas lu, les champs restent à saisir")
    void planSansLecture() throws Exception {
        IndexField marche = new IndexField("TQ-" + suffixe, "N° de marché");
        marche.setFieldType(IndexFieldType.TEXTE);
        marche.setReperes("Marché n°");
        PlanIndexation plan = new PlanIndexation("PL-TQ-" + suffixe, "Photos " + suffixe);
        plan.getIndices().add(index.save(marche));
        UUID typeId = type(plans.save(plan).getId(), "image");
        mvc.perform(multipart("/api/v1/indexation/apercu")
                        .file(new MockMultipartFile("file", "photo.png", "image/png", Echantillons.image("png")))
                        .param("typeDocumentId", typeId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provenanceTexte").value("AUCUNE"));
        mvc.perform(multipart("/api/v1/indexation/apercu")
                        .file(new MockMultipartFile("file", "piece.pdf", "application/pdf", Echantillons.pdf()))
                        .param("typeDocumentId", typeId.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("non autoris")));
    }
}
