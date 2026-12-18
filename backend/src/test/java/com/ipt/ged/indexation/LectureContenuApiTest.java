package com.ipt.ged.indexation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ipt.ged.employe.Employe;
import com.ipt.ged.employe.EmployeRepository;
import com.ipt.ged.index.IndexField;
import com.ipt.ged.index.IndexFieldType;
import com.ipt.ged.index.IndexRepository;
import com.ipt.ged.planindexation.PlanIndexation;
import com.ipt.ged.planindexation.PlanIndexationRepository;
import com.ipt.ged.planindexation.metamodele.ServiceVersionsPlan;
import com.ipt.ged.support.Comptes;
import com.ipt.ged.typedocument.TypeDocument;
import com.ipt.ged.typedocument.TypeDocumentRepository;
import com.ipt.ged.workflow.WorkflowGed;
import com.ipt.ged.workflow.WorkflowRepository;
import com.ipt.ged.workspace.WorkSpace;
import com.ipt.ged.workspace.WorkSpaceRepository;
import com.ipt.ged.workspace.WorkspaceStatus;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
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
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Évolution MMED du 14/12/2026 (demande 2), lecture du contenu ACTIVÉE : au
 * dépôt, les index qui portent des repères sont lus dans le document, avec leur
 * page ; les autres restent lus dans le nom du fichier, puis à saisir.
 */
@SpringBootTest(properties = "ged.indexation.lecture-contenu.actif=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@WithUserDetails(Comptes.ADMIN)
class LectureContenuApiTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper om;
    @Autowired private WorkflowRepository workflowRepository;
    @Autowired private EmployeRepository employeRepository;
    @Autowired private WorkSpaceRepository workspaceRepository;
    @Autowired private TypeDocumentRepository typeRepository;
    @Autowired private PlanIndexationRepository planRepository;
    @Autowired private IndexRepository indexRepository;
    @Autowired private ServiceVersionsPlan versions;

    private UUID typeId, planId, idMarche;
    private String suffixe;

    /** Page 1 d'un décompte (couche texte), page 2 qui ne porte que le montant. */
    static final List<List<String>> DECOMPTE = List.of(
            List.of("DÉCOMPTE PROVISOIRE N° 3",
                    "Période du 01/11/2026 au 30/11/2026",
                    "Marché n° 12/2025",
                    "Objet du marché Nettoyage des locaux du siège",
                    "Date du décompte 30/11/2026"),
            List.of("Récapitulatif",
                    "Montant du décompte TTC : 184 500,00 DH"));

    @BeforeEach
    void setup() {
        suffixe = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        IndexField marche = index("LC-MAR-" + suffixe, "N° de marché", IndexFieldType.TEXTE, "Marché n°\nN° de marché");
        IndexField decompte = index("LC-DEC-" + suffixe, "N° de décompte", IndexFieldType.NOMBRE, "Décompte provisoire n°");
        IndexField date = index("LC-DAT-" + suffixe, "Date du décompte", IndexFieldType.DATE, "Date du décompte");
        IndexField montant = index("LC-MNT-" + suffixe, "Montant", IndexFieldType.NOMBRE, "Montant du décompte TTC");
        IndexField sansRepere = index("LC-REF-" + suffixe, "Référence interne", IndexFieldType.TEXTE, null);
        idMarche = marche.getId();

        PlanIndexation plan = new PlanIndexation("PL-LC-" + suffixe, "Fiche décompte " + suffixe);
        plan.getIndices().addAll(List.of(marche, decompte, date, montant, sansRepere));
        planId = planRepository.save(plan).getId();

        Employe e = employeRepository.findById(Comptes.idAdmin(employeRepository)).orElseThrow();
        WorkSpace w = new WorkSpace("Marchés " + suffixe, "WS-LC-" + suffixe);
        w.setStatus(WorkspaceStatus.ACTIF);
        w.setOwner(e);
        w.setWorkflow(workflowRepository.save(new WorkflowGed("WF lecture " + suffixe)));
        workspaceRepository.save(w);

        TypeDocument type = new TypeDocument("TD-LC-" + suffixe, "Décompte " + suffixe);
        type.setDescription("desc");
        type.setWorkspace(w);
        type.setPlanIndexation(plan);
        type.setTypeAutorise("pdf");
        type.setTailleMaxMo(5);
        typeId = typeRepository.save(type).getId();
    }

    private IndexField index(String code, String nom, IndexFieldType nature, String reperes) {
        IndexField f = new IndexField(code, nom);
        f.setFieldType(nature);
        f.setIndexePourRecherche(true);
        f.setReperes(reperes);
        return indexRepository.save(f);
    }

    /** PDF à couche texte, une liste de lignes par page. */
    static byte[] pdf(List<List<String>> pages) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (List<String> lignes : pages) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
                    cs.setLeading(18);
                    cs.newLineAtOffset(60, 780);
                    for (String l : lignes) {
                        cs.showText(l);
                        cs.newLine();
                    }
                    cs.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private JsonNode apercu(String nomFichier, byte[] contenu) throws Exception {
        String json = mvc.perform(multipart("/api/v1/indexation/apercu")
                        .file(new MockMultipartFile("file", nomFichier, "application/pdf", contenu))
                        .param("typeDocumentId", typeId.toString()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return om.readTree(json);
    }

    private static JsonNode champ(JsonNode apercu, String libelle) {
        for (JsonNode c : apercu.get("champs")) if (c.get("libelle").asText().equals(libelle)) return c;
        throw new AssertionError("champ absent : " + libelle);
    }

    @Test
    @DisplayName("Nom de scanner : les valeurs viennent du document, avec leur page ; l'index sans repère, du nom du fichier")
    void valeursLuesDansLeDocument() throws Exception {
        JsonNode a = apercu("SCAN_20261201_0007.pdf", pdf(DECOMPTE));

        JsonNode marche = champ(a, "N° de marché");
        assertEquals("12/2025", marche.get("valeurProposee").asText());
        assertEquals("DOCUMENT", marche.get("source").asText());
        assertEquals(1, marche.get("page").asInt());
        assertTrue(marche.get("reconnue").asBoolean());

        assertEquals("3", champ(a, "N° de décompte").get("valeurProposee").asText());
        assertEquals("2026-11-30", champ(a, "Date du décompte").get("valeurProposee").asText());
        JsonNode montant = champ(a, "Montant");
        assertEquals("184500", montant.get("valeurProposee").asText());
        assertEquals(2, montant.get("page").asInt(), "le montant est en page 2");

        // Sans repère : le nom du fichier, comme avant (5e segment absent : à saisir).
        JsonNode reference = champ(a, "Référence interne");
        assertTrue(reference.get("source").isNull());
        assertFalse(reference.get("reconnue").asBoolean());

        assertEquals("COUCHE_TEXTE", a.get("provenanceTexte").asText());
        assertEquals(4, a.get("nbReconnus").asInt());
    }

    @Test
    @DisplayName("Repère absent du document lu : champ vide, avec le motif (pas de repli sur le nom du fichier)")
    void repereAbsentChampVide() throws Exception {
        byte[] sansMarche = pdf(List.of(List.of("DÉCOMPTE PROVISOIRE N° 3", "Date du décompte 30/11/2026")));
        JsonNode a = apercu("15-2025_9.pdf", sansMarche);

        // Remarque de MMED du 16/12/2026 : le nom du fichier (« 15-2025 ») ne
        // remplit plus un index à repères quand le document a été lu.
        JsonNode marche = champ(a, "N° de marché");
        assertTrue(marche.get("valeurProposee").isNull(), marche.toString());
        assertTrue(marche.get("source").isNull());
        assertFalse(marche.get("reconnue").asBoolean());
        assertTrue(marche.get("motif").asText().startsWith("Repère introuvable dans le document"),
                marche.get("motif").asText());

        JsonNode decompte = champ(a, "N° de décompte");
        assertEquals("3", decompte.get("valeurProposee").asText(), "le document prime sur le nom du fichier (« 9 »)");
        assertEquals("DOCUMENT", decompte.get("source").asText());

        JsonNode montant = champ(a, "Montant");
        assertFalse(montant.get("reconnue").asBoolean());
        assertTrue(montant.get("motif").asText().startsWith("Repère introuvable dans le document"),
                montant.get("motif").asText());
    }

    @Test
    @DisplayName("Lecture bornée aux premières et aux dernières pages : le milieu n'est pas lu, et l'écran le sait")
    void premieresPagesSeulement() throws Exception {
        List<List<String>> pages = new java.util.ArrayList<>();
        for (int i = 1; i <= 7; i++) {
            pages.add(List.of(i == 5 ? "Marché n° 99/2099, page 5 du document de démonstration."
                    : "Page " + i + " sans repère, texte de remplissage suffisant."));
        }
        JsonNode a = apercu("SCAN_0008.pdf", pdf(pages));
        assertNotEquals("DOCUMENT", champ(a, "N° de marché").get("source").asText(),
                "page 5 non lue (3 premières et 2 dernières sur 7)");
        assertTrue(a.get("lectureDocument").asText().contains("3 premières pages et aux 2 dernières sur 7"),
                a.get("lectureDocument").asText());

        List<List<String>> fin = new java.util.ArrayList<>();
        for (int i = 1; i <= 6; i++) fin.add(List.of("Page " + i + " sans repère, texte de remplissage suffisant."));
        fin.add(List.of("Dernière page : Marché n° 98/2099, texte de remplissage suffisant."));
        assertEquals("98/2099", champ(apercu("SCAN_0009.pdf", pdf(fin)), "N° de marché").get("valeurProposee").asText(),
                "la dernière page est lue");
    }

    @Test
    @DisplayName("Repères enregistrés par l'API d'administration, sans nouvelle version du plan d'indexation")
    void reperesParLApiSansNouvelleVersion() throws Exception {
        versions.enVigueur(planRepository.findById(planId).orElseThrow());
        Integer avant = versions.derniereVersion(planId);

        String corps = om.writeValueAsString(java.util.Map.of(
                "code", "LC-MAR-" + suffixe, "nomIndex", "N° de marché", "fieldType", "TEXTE",
                "obligatoire", false, "indexePourRecherche", true, "indexDeGroupage", false,
                "reperes", List.of("  Marché   n° ", "N° de marché", "n° DE MARCHÉ", "", "Marché N°")));
        mvc.perform(put("/api/v1/indices/" + idMarche).contentType(APPLICATION_JSON).content(corps))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reperes.length()").value(2))
                .andExpect(jsonPath("$.reperes[0]").value("Marché n°"))
                .andExpect(jsonPath("$.reperes[1]").value("N° de marché"));

        assertEquals(avant, versions.derniereVersion(planId), "les repères ne changent pas le sens de la métadonnée");

        String trop = om.writeValueAsString(java.util.Map.of(
                "code", "LC-MAR-" + suffixe, "nomIndex", "N° de marché", "fieldType", "TEXTE",
                "obligatoire", false, "indexePourRecherche", true, "indexDeGroupage", false,
                "reperes", java.util.stream.IntStream.range(0, 11).mapToObj(i -> "Repère " + i).toList()));
        mvc.perform(put("/api/v1/indices/" + idMarche).contentType(APPLICATION_JSON).content(trop))
                .andExpect(status().isBadRequest());
    }
}
