package com.cartati.switching.fault;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.switching.config.SwitchProperties;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * État des circuit breakers et des bulkheads par émetteur, pour la console (contrat : tag admin). Lecture seule
 * des registres Resilience4j de {@code ResilientIssuerGateway} (mêmes instances, une par émetteur), plus la panne
 * injectée par le testeur de résilience. Cet état est celui de la réplique qui répond : chaque réplique a son circuit.
 */
@RestController
@RequestMapping("/api/switch/admin/circuits")
@Tag(name = "admin")
public class CircuitController {

    private final SwitchProperties properties;
    private final CircuitBreakerRegistry circuitBreakers;
    private final BulkheadRegistry bulkheads;
    private final FaultModeService faults;

    public CircuitController(SwitchProperties properties, CircuitBreakerRegistry circuitBreakers,
                             BulkheadRegistry bulkheads, FaultModeService faults) {
        this.properties = properties;
        this.circuitBreakers = circuitBreakers;
        this.bulkheads = bulkheads;
        this.faults = faults;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('RESILIENCE_TESTER', 'ADMIN')")
    @Operation(summary = "État des circuit breakers et des bulkheads par émetteur")
    public List<CircuitStateView> list() {
        Map<String, FaultModeView> active = faults.list().stream()
                .collect(Collectors.toMap(FaultModeView::issuerId, Function.identity(), (a, b) -> a));
        return properties.issuers().keySet().stream().sorted()
                .map(issuerId -> view(issuerId, active.get(issuerId)))
                .toList();
    }

    private CircuitStateView view(String issuerId, FaultModeView fault) {
        CircuitBreaker circuit = circuitBreakers.circuitBreaker(issuerId);
        CircuitBreaker.Metrics metrics = circuit.getMetrics();
        Bulkhead bulkhead = bulkheads.bulkhead(issuerId);
        return new CircuitStateView(issuerId, circuit.getState().name(), metrics.getFailureRate(),
                metrics.getSlowCallRate(), metrics.getNumberOfBufferedCalls(), metrics.getNumberOfFailedCalls(),
                metrics.getNumberOfNotPermittedCalls(), bulkhead.getMetrics().getAvailableConcurrentCalls(),
                bulkhead.getMetrics().getMaxAllowedConcurrentCalls(), fault);
    }
}
