package com.ipt.ged.document.recherche;

import com.ipt.ged.audit.ActionAudit;
import com.ipt.ged.audit.JournalAdministration;
import com.ipt.ged.common.PageResponse;
import com.ipt.ged.document.DocumentService;
import com.ipt.ged.document.UploadDocument;
import com.ipt.ged.document.UploadDocumentRepository;
import com.ipt.ged.document.dto.DocumentResponse;
import com.ipt.ged.workspace.CheminDossier;
import com.ipt.ged.workspace.WorkSpaceRepository;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Export Excel des index des documents trouvés par la recherche multicritère
 * (phase 5) : une ligne par document, ses informations de rangement puis une
 * colonne par index rencontré dans la sélection.
 *
 * <ul>
 *   <li>mêmes critères, même tri et même périmètre de droits que l'écran de
 *       recherche : un document que l'utilisateur ne peut pas consulter n'y
 *       figure jamais ;</li>
 *   <li>borné à {@value #MAXIMUM} documents ; au-delà, l'export est refusé
 *       avec un message qui invite à affiner la recherche (rien de tronqué en
 *       silence) ;</li>
 *   <li>seules les métadonnées sont exportées, jamais le contenu des fichiers ;</li>
 *   <li>chaque export est inscrit au journal d'audit (nombre de documents,
 *       critères), comme toute sortie de données.</li>
 * </ul>
 */
@Service
public class ExportIndexRecherche {

    /** Documents exportés au plus en une fois. */
    public static final int MAXIMUM = 5000;
    private static final int LOT = 200;
    private static final ZoneId MAROC = ZoneId.of("Africa/Casablanca");
    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter HORODATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    /** Fichier produit : contenu et nom proposé au téléchargement. */
    public record Export(byte[] contenu, String nomFichier, int documents) {}

    private final RechercheMetadonnees recherche;
    private final UploadDocumentRepository documents;
    private final DocumentService service;
    private final JdbcTemplate jdbc;
    private final JournalAdministration journal;
    private final WorkSpaceRepository dossiers;

    public ExportIndexRecherche(RechercheMetadonnees recherche, UploadDocumentRepository documents,
                                DocumentService service, JdbcTemplate jdbc, JournalAdministration journal,
                                WorkSpaceRepository dossiers) {
        this.recherche = recherche;
        this.documents = documents;
        this.service = service;
        this.jdbc = jdbc;
        this.journal = journal;
        this.dossiers = dossiers;
    }

    @Transactional(readOnly = true)
    public Export exporter(RechercheMetadonnees.Requete requete, String sortBy, String sortDir) {
        List<UUID> ids = recherche.identifiants(requete, sortBy, sortDir, MAXIMUM + 1);
        if (ids.size() > MAXIMUM) {
            throw new IllegalArgumentException("La recherche trouve plus de " + MAXIMUM
                    + " documents : affinez les critères avant d'exporter.");
        }
        List<DocumentResponse> lignes = charger(ids);
        Map<String, String> libelles = libelles();
        List<String> codes = codes(lignes, libelles);
        byte[] contenu = classeur(lignes, codes, libelles, chemins(lignes));
        Map<String, Object> trace = new LinkedHashMap<>();
        trace.put("format", "xlsx");
        trace.put("contenu", "index");
        trace.put("documents", lignes.size());
        if (requete.typeDocumentId() != null) trace.put("typeDocumentId", requete.typeDocumentId());
        if (requete.noeudId() != null) trace.put("noeudId", requete.noeudId());
        journal.action(ActionAudit.DOCUMENT_EXPORTE, "RECHERCHE", UUID.randomUUID(), Map.of(), trace);
        String nom = "GED-export-index-" + LocalDate.now(MAROC).format(DateTimeFormatter.BASIC_ISO_DATE) + ".xlsx";
        return new Export(contenu, nom, lignes.size());
    }

    /** Documents dans l'ordre de la recherche, par lots. */
    private List<DocumentResponse> charger(List<UUID> ids) {
        List<DocumentResponse> lignes = new ArrayList<>(ids.size());
        for (int i = 0; i < ids.size(); i += LOT) {
            List<UUID> lot = ids.subList(i, Math.min(ids.size(), i + LOT));
            Map<UUID, UploadDocument> parId = new HashMap<>();
            documents.findAllById(lot).forEach(d -> parId.put(d.getId(), d));
            List<UploadDocument> ordonnes = lot.stream().map(parId::get).filter(java.util.Objects::nonNull).toList();
            PageResponse<DocumentResponse> page = service.pageDe(
                    new PageImpl<>(ordonnes, PageRequest.of(0, Math.max(1, ordonnes.size())), ordonnes.size()));
            lignes.addAll(page.content());
        }
        return lignes;
    }

    /**
     * Chemin complet du dossier principal, par dossier (« Marchés › 2025 ») : deux dossiers peuvent porter le même nom.
     */
    private Map<UUID, String> chemins(List<DocumentResponse> lignes) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (DocumentResponse d : lignes) if (d.workspace() != null) ids.add(d.workspace().id());
        Map<UUID, String> m = new HashMap<>();
        dossiers.findAllById(ids).forEach(w -> m.put(w.getId(), CheminDossier.libelle(w)));
        return m;
    }

    /** Libellé de chaque index, par code (index supprimés compris : leurs valeurs restent lisibles). */
    private Map<String, String> libelles() {
        Map<String, String> m = new HashMap<>();
        jdbc.query("SELECT code, nom_index FROM index_def", rs -> {
            m.putIfAbsent(rs.getString(1), rs.getString(2));
        });
        return m;
    }

    /** Index présents dans la sélection, par libellé. */
    static List<String> codes(List<DocumentResponse> lignes, Map<String, String> libelles) {
        Set<String> codes = new LinkedHashSet<>();
        for (DocumentResponse d : lignes) {
            if (d.metadonnees() != null) codes.addAll(d.metadonnees().keySet());
        }
        List<String> tries = new ArrayList<>(codes);
        tries.sort(Comparator.comparing((String c) -> libelles.getOrDefault(c, c), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(c -> c));
        return tries;
    }

    private static byte[] classeur(List<DocumentResponse> lignes, List<String> codes, Map<String, String> libelles,
                                   Map<UUID, String> chemins) {
        try (SXSSFWorkbook wb = new SXSSFWorkbook(100); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet feuille = wb.createSheet("Index des documents");
            CellStyle entete = wb.createCellStyle();
            Font gras = wb.createFont();
            gras.setBold(true);
            entete.setFont(gras);
            CellStyle jour = wb.createCellStyle();
            jour.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd/mm/yyyy"));

            List<String> titres = new ArrayList<>(List.of("Nom du document", "Type de document", "Emplacement",
                    "Date du document", "Objet", "Confidentialité", "Déposé le", "Déposé par", "Statut"));
            for (String c : codes) titres.add(libelles.getOrDefault(c, c));
            Row r0 = feuille.createRow(0);
            for (int i = 0; i < titres.size(); i++) {
                Cell c = r0.createCell(i);
                c.setCellValue(titres.get(i));
                c.setCellStyle(entete);
            }
            feuille.createFreezePane(1, 1);

            int n = 1;
            for (DocumentResponse d : lignes) {
                Row r = feuille.createRow(n++);
                int col = 0;
                texte(r, col++, d.name());
                texte(r, col++, d.typeDocument() == null ? null : d.typeDocument().label());
                texte(r, col++, d.workspace() == null ? null : chemins.getOrDefault(d.workspace().id(), d.workspace().label()));
                valeur(r, col++, d.dateDocument(), jour);
                texte(r, col++, d.objet());
                texte(r, col++, d.confidentialite());
                texte(r, col++, d.createdAt() == null ? null : HORODATE.format(d.createdAt().atZone(MAROC)));
                texte(r, col++, d.createdBy());
                texte(r, col++, "ARCHIVE".equals(d.statutConservation()) ? "Archivé" : "Actif");
                for (String code : codes) {
                    valeur(r, col++, d.metadonnees() == null ? null : d.metadonnees().get(code), jour);
                }
            }
            for (int i = 0; i < Math.min(titres.size(), 9); i++) feuille.setColumnWidth(i, i == 0 || i == 2 || i == 4 ? 40 * 256 : 18 * 256);
            for (int i = 9; i < titres.size(); i++) feuille.setColumnWidth(i, 24 * 256);
            wb.write(out);
            wb.dispose();
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Export Excel impossible : " + e.getMessage(), e);
        }
    }

    private static void texte(Row r, int col, String v) {
        if (v != null && !v.isBlank()) r.createCell(col).setCellValue(v);
    }

    /** Nombre en nombre, date AAAA-MM-JJ en date, oui / non pour un booléen, le reste en texte. */
    static void valeur(Row r, int col, Object v, CellStyle jour) {
        if (v == null) return;
        if (v instanceof Boolean b) {
            r.createCell(col).setCellValue(b ? "Oui" : "Non");
        } else if (v instanceof Number n) {
            r.createCell(col).setCellValue(new BigDecimal(n.toString()).doubleValue());
        } else {
            String s = v.toString().strip();
            if (s.isEmpty()) return;
            if (s.matches("\\d{4}-\\d{2}-\\d{2}")) {
                try {
                    Cell c = r.createCell(col);
                    c.setCellValue(LocalDate.parse(s));
                    c.setCellStyle(jour);
                    return;
                } catch (java.time.DateTimeException ignoree) {
                    // texte tel quel
                }
            }
            r.createCell(col).setCellValue(s);
        }
    }
}
