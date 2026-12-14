package com.cartati.switching.clearing;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Fichiers de compensation (contrat : tag clearing). Déclenchement ADMIN ou RESILIENCE_TESTER ; lecture aussi par les
 * services (l'émetteur télécharge ses fichiers avec son jeton de service).
 */
@RestController
@RequestMapping("/api/switch/clearing/files")
@Tag(name = "clearing")
public class ClearingController {

    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final ClearingService clearing;
    private final ClearingRegistry registry;

    public ClearingController(ClearingService clearing, ClearingRegistry registry) {
        this.clearing = clearing;
        this.registry = registry;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'RESILIENCE_TESTER')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Produire les fichiers de compensation d'une journée (un par émetteur)")
    public List<ClearingFileView> run(@Valid @RequestBody(required = false) ClearingRunRequest request) {
        ClearingRunRequest req = request == null ? new ClearingRunRequest(null, null) : request;
        return clearing.run(req.businessDate(), req.issuerId(), ClearingTrigger.MANUAL).stream()
                .map(ClearingFileView::of).toList();
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'RESILIENCE_TESTER', 'SERVICE')")
    @Operation(summary = "Fichiers de compensation produits, du plus récent au plus ancien")
    public List<ClearingFileView> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate,
            @RequestParam(required = false) String issuerId) {
        return registry.listReady(businessDate, issuerId).stream().map(ClearingFileView::of).toList();
    }

    @GetMapping("/{fileId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'RESILIENCE_TESTER', 'SERVICE')")
    @Operation(summary = "Description d'un fichier (totaux de contrôle, empreinte)")
    public ClearingFileView get(@PathVariable UUID fileId) {
        return ClearingFileView.of(registry.getReady(fileId));
    }

    @GetMapping(value = "/{fileId}/content", produces = ClearingCsv.MEDIA_TYPE)
    @PreAuthorize("hasAnyRole('ADMIN', 'RESILIENCE_TESTER', 'SERVICE')")
    @Operation(summary = "Contenu CSV d'un fichier")
    public ResponseEntity<String> content(@PathVariable UUID fileId) {
        ClearingFile file = registry.getReady(fileId);
        String name = "clearing-%s-%s-%d.csv".formatted(file.getIssuerId(), file.getBusinessDate(), file.getSequence());
        return ResponseEntity.ok()
                .contentType(CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .body(file.getContent());
    }
}
