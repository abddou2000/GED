package com.ipt.ged.typedocument;

import com.ipt.ged.common.PageResponse;
import com.ipt.ged.typedocument.dto.TypeDocumentRequest;
import com.ipt.ged.typedocument.dto.TypeDocumentResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * API REST des types de document. Base : /api/v1/type-documents
 */
@RestController
@RequestMapping("/api/v1/type-documents")
public class TypeDocumentController {

    private final TypeDocumentService service;

    public TypeDocumentController(TypeDocumentService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<TypeDocumentResponse> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir) {
        return service.list(page, size, search, sortBy, sortDir);
    }

    @GetMapping("/trashed")
    public PageResponse<TypeDocumentResponse> trashed(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir) {
        return service.trashed(page, size, search, sortBy, sortDir);
    }

    /**
     * Types proposés au dépôt. {@code dossierId} (facultatif, dépôt depuis un dossier) :
     * seulement les types dont le périmètre de rangement admet ce dossier.
     */
    @GetMapping("/for-select")
    public List<Map<String, Object>> forSelect(@RequestParam(required = false) UUID dossierId) {
        return service.forSelect(dossierId);
    }

    /** Dossiers où l'appelant peut ranger un document de ce type (évolution du 14/12/2026). */
    /** Code proposé pour un nouveau type (aperçu du formulaire ; la création le recalcule). */
    @GetMapping("/code-propose")
    public Map<String, String> codePropose(@RequestParam String nom) {
        return Map.of("code", service.codePropose(nom));
    }

    @GetMapping("/{id}/dossiers-depot")
    public List<Map<String, Object>> dossiersDepot(@PathVariable UUID id,
                                                   org.springframework.security.core.Authentication auth) {
        return service.dossiersDepot(id, auth);
    }

    @GetMapping("/{id}")
    public TypeDocumentResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    public ResponseEntity<TypeDocumentResponse> create(@Valid @RequestBody TypeDocumentRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(req));
    }

    @PutMapping("/{id}")
    public TypeDocumentResponse update(@PathVariable UUID id, @Valid @RequestBody TypeDocumentRequest req) {
        return service.update(id, req);
    }

    /**
     * Active ou désactive un type (§12.7) : un type utilisé ne se supprime pas
     * (409 TYPE_UTILISE), il se désactive.
     */
    @PatchMapping("/{id}/actif")
    public TypeDocumentResponse activer(@PathVariable UUID id, @RequestParam boolean actif) {
        return service.activer(id, actif);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.softDelete(id);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/restore")
    public ResponseEntity<Void> restore(@PathVariable UUID id) {
        service.restore(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/multiple-delete")
    public ResponseEntity<Void> multipleDelete(@RequestBody Map<String, List<UUID>> body) {
        service.multipleDelete(body.getOrDefault("ids", List.of()));
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/multiple-restore")
    public ResponseEntity<Void> multipleRestore(@RequestBody Map<String, List<UUID>> body) {
        service.multipleRestore(body.getOrDefault("ids", List.of()));
        return ResponseEntity.noContent().build();
    }
}
