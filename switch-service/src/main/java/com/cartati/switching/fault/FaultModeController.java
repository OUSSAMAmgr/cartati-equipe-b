package com.cartati.switching.fault;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.commons.security.CartatiPrincipal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Mode panne du testeur de résilience (contrat : tag admin). Lecture RESILIENCE_TESTER et ADMIN ; injection et levée RESILIENCE_TESTER seul. */
@RestController
@RequestMapping("/api/switch/admin/fault-mode")
@Tag(name = "admin")
public class FaultModeController {

    private final FaultModeService faults;

    public FaultModeController(FaultModeService faults) {
        this.faults = faults;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('RESILIENCE_TESTER', 'ADMIN')")
    @Operation(summary = "Pannes actives")
    public List<FaultModeView> list() {
        return faults.list();
    }

    @PostMapping
    @PreAuthorize("hasRole('RESILIENCE_TESTER')")
    @Operation(summary = "Injecter une panne vers un émetteur (ou ALL) ; NONE la lève")
    public FaultModeView set(@Valid @RequestBody FaultModeRequest request) {
        return faults.set(request, caller());
    }

    @DeleteMapping
    @PreAuthorize("hasRole('RESILIENCE_TESTER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Lever toutes les pannes")
    public void clear() {
        faults.clear(caller());
    }

    private static String caller() {
        return CartatiPrincipal.current().map(CartatiPrincipal::subject).orElse(null);
    }
}
