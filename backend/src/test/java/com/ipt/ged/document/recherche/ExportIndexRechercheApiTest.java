package com.ipt.ged.document.recherche;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ipt.ged.autorisation.Confidentialite;
import com.ipt.ged.support.Comptes;
import com.ipt.ged.support.JeuDroits;
import com.ipt.ged.support.Pdfs;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Export Excel des index des documents trouvés par la recherche multicritère
 * (phase 5) : mêmes résultats que l'écran, une colonne par index, valeurs
 * typées, refus au-delà du plafond, trace au journal d'audit. Données fictives.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithUserDetails(Comptes.ADMIN)
class ExportIndexRechercheApiTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper om;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JeuDroits jeu;

    private UUID type;
    private String suffixe;
    private String codeNum, codeMontant, codeDate, codeLot;
    private UUID a, b;

    @BeforeEach
    void preparer() throws Exception {
        suffixe = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        codeNum = "EXP-NUM-" + suffixe;
        codeMontant = "EXP-MONT-" + suffixe;
        codeDate = "EXP-DATE-" + suffixe;
        codeLot = "EXP-LOT-" + suffixe;
        index(codeNum, "N° fictif " + suffixe, "TEXTE");
        index(codeMontant, "Montant fictif " + suffixe, "NOMBRE");
        index(codeDate, "Date fictive " + suffixe, "DATE");
        index(codeLot, "Lot unique " + suffixe, "BOOLEEN");
        type = jeu.type(jeu.noeud("2025", jeu.noeud("Export " + suffixe, null)), Confidentialite.PUBLIC);
        a = deposer("Marché fictif A " + suffixe, "2026-03-09");
        b = deposer("Marché fictif B " + suffixe, "2026-02-01");
        metadonnees(a, Map.of(codeNum, "04/MF/26", codeMontant, 125000.5, codeDate, "2026-03-09", codeLot, true));
        metadonnees(b, Map.of(codeNum, "05/MF/26", codeLot, false));
    }

    private void index(String code, String nom, String nature) throws Exception {
        mvc.perform(post("/api/v1/indices").contentType(APPLICATION_JSON).content(om.writeValueAsString(Map.of(
                "code", code, "nomIndex", nom, "fieldType", nature, "obligatoire", false,
                "indexePourRecherche", true, "indexDeGroupage", false)))).andExpect(status().is2xxSuccessful());
    }

    private UUID deposer(String nom, String dateDocument) throws Exception {
        JsonNode d = om.readTree(mvc.perform(multipart("/api/v1/documents")
                .file(new MockMultipartFile("file", "piece.pdf", "application/pdf", Pdfs.pdf(nom)))
                .param("name", nom).param("typeDocumentId", type.toString()).param("dateDocument", dateDocument))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        return UUID.fromString(d.get("id").asText());
    }

    private void metadonnees(UUID document, Map<String, Object> valeurs) throws Exception {
        jdbc.update("UPDATE document SET metadonnees = CAST(? AS jsonb) WHERE id = ?",
                om.writeValueAsString(valeurs), document);
    }

    private MockHttpServletResponse exporter(String criteres) throws Exception {
        return mvc.perform(post("/api/v1/documents/recherche/export").param("sortBy", "dateDocument")
                        .param("sortDir", "desc").contentType(APPLICATION_JSON)
                        .content("{\"typeDocumentId\":\"" + type + "\"" + criteres + "}"))
                .andReturn().getResponse();
    }

    /** Feuille lue en lignes de texte (dates en AAAA-MM-JJ, nombres tels quels), en-têtes compris. */
    private static List<Map<String, Object>> lire(byte[] xlsx) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            Sheet f = wb.getSheetAt(0);
            Row titres = f.getRow(0);
            List<Map<String, Object>> lignes = new ArrayList<>();
            for (int i = 1; i <= f.getLastRowNum(); i++) {
                Row r = f.getRow(i);
                Map<String, Object> l = new HashMap<>();
                for (int c = 0; c < titres.getLastCellNum(); c++) {
                    Cell cell = r.getCell(c);
                    if (cell == null) continue;
                    Object v = cell.getCellType() == CellType.NUMERIC
                            ? (DateUtil.isCellDateFormatted(cell)
                                ? cell.getDateCellValue().toInstant().atZone(ZoneId.systemDefault()).toLocalDate()
                                : (Object) cell.getNumericCellValue())
                            : cell.getStringCellValue();
                    l.put(titres.getCell(c).getStringCellValue(), v);
                }
                lignes.add(l);
            }
            return lignes;
        }
    }

    @Test
    @DisplayName("Une ligne par document trouvé, une colonne par index, valeurs typées, chemin complet du dossier ; trace au journal")
    void exportDesIndex() throws Exception {
        Integer avant = jdbc.queryForObject("SELECT count(*) FROM journal_audit WHERE action = 'DOCUMENT_EXPORTE'"
                + " AND objet_type = 'RECHERCHE'", Integer.class);
        MockHttpServletResponse r = exporter("");
        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(r.getContentType()).startsWith("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        assertThat(r.getHeader("Content-Disposition")).contains(".xlsx");
        assertThat(r.getHeader("X-Nombre-Documents")).isEqualTo("2");

        List<Map<String, Object>> lignes = lire(r.getContentAsByteArray());
        assertThat(lignes).hasSize(2);
        Map<String, Object> premiere = lignes.get(0);
        assertThat(premiere.get("Nom du document")).isEqualTo("Marché fictif A " + suffixe);
        assertThat(premiere.get("Emplacement")).isEqualTo("Export " + suffixe + " › 2025");
        assertThat(premiere.get("N° fictif " + suffixe)).isEqualTo("04/MF/26");
        assertThat(premiere.get("Montant fictif " + suffixe)).isEqualTo(125000.5);
        assertThat(premiere.get("Date fictive " + suffixe)).isEqualTo(LocalDate.of(2026, 3, 9));
        assertThat(premiere.get("Lot unique " + suffixe)).isEqualTo("Oui");
        assertThat(premiere.get("Date du document")).isEqualTo(LocalDate.of(2026, 3, 9));
        Map<String, Object> seconde = lignes.get(1);
        assertThat(seconde.get("N° fictif " + suffixe)).isEqualTo("05/MF/26");
        assertThat(seconde.get("Lot unique " + suffixe)).isEqualTo("Non");
        assertThat(seconde).doesNotContainKey("Montant fictif " + suffixe);

        Integer apres = jdbc.queryForObject("SELECT count(*) FROM journal_audit WHERE action = 'DOCUMENT_EXPORTE'"
                + " AND objet_type = 'RECHERCHE'", Integer.class);
        assertThat(apres).isEqualTo(avant + 1);
    }

    @Test
    @DisplayName("Les critères de la recherche s'appliquent à l'export (index et date du document)")
    void criteresAppliques() throws Exception {
        List<Map<String, Object>> parIndex = lire(exporter(
                ",\"criteres\":[{\"code\":\"" + codeNum + "\",\"valeur\":\"05/MF\"}]").getContentAsByteArray());
        assertThat(parIndex).extracting(l -> l.get("N° fictif " + suffixe)).containsExactly("05/MF/26");

        List<Map<String, Object>> parDate = lire(exporter(
                ",\"dateDocumentDu\":\"2026-03-01\"").getContentAsByteArray());
        assertThat(parDate).extracting(l -> l.get("Nom du document")).containsExactly("Marché fictif A " + suffixe);
    }

    @Test
    @DisplayName("Aucun document : un classeur avec la seule ligne d'en-tête")
    void selectionVide() throws Exception {
        MockHttpServletResponse r = exporter(",\"texte\":\"introuvable-" + suffixe + "\"");
        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(r.getHeader("X-Nombre-Documents")).isEqualTo("0");
        assertThat(lire(r.getContentAsByteArray())).isEmpty();
    }
}
