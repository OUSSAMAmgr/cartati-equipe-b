package com.cartati.switching.fault;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.switching.config.SwitchProperties;

/**
 * Pannes injectées par le testeur de résilience, stockées en base (partagées par les répliques du switch).
 * <p>
 * Chaque autorisation consulte {@link #activeFor} : pour ne pas ajouter une requête SQL par paiement, chaque
 * réplique garde une copie lue au plus toutes les {@code cartati.switch.fault-refresh} (1 s). La réplique qui
 * reçoit la commande l'applique aussitôt ; les autres au plus 1 s après.
 */
@Service
@Transactional(readOnly = true)
public class FaultModeService {

    /** Panne en vigueur pour un émetteur, copie immuable (lue hors transaction, sur le chemin du paiement). */
    public record ActiveFault(String issuerId, FaultType mode, Integer delayMs, Instant expiresAt) {

        boolean isActiveAt(Instant now) {
            return expiresAt == null || now.isBefore(expiresAt);
        }
    }

    private record Snapshot(Map<String, ActiveFault> faults, long loadedAtNanos) {
    }

    private static final Logger log = LoggerFactory.getLogger(FaultModeService.class);

    private final FaultModeRepository repository;
    private final Collection<String> issuers;
    private final long refreshNanos;
    private final Clock clock;
    private volatile Snapshot snapshot;

    public FaultModeService(FaultModeRepository repository, SwitchProperties properties, Clock clock) {
        this.repository = repository;
        this.issuers = properties.issuers().keySet();
        this.refreshNanos = properties.faultRefresh().toNanos();
        this.clock = clock;
    }

    /** Pannes en vigueur (les pannes expirées n'apparaissent plus). */
    public List<FaultModeView> list() {
        Instant now = clock.instant();
        return repository.findAll().stream()
                .filter(f -> f.isActiveAt(now))
                .sorted((a, b) -> a.getIssuerId().compareTo(b.getIssuerId()))
                .map(FaultModeView::of)
                .toList();
    }

    /**
     * Applique une panne (ou NONE : la lève) à un émetteur ou à tous ({@code ALL}, développé en une ligne par
     * émetteur configuré). Remplace la panne précédente de l'émetteur visé.
     */
    @Transactional
    public FaultModeView set(FaultModeRequest request, String activatedBy) {
        boolean all = FaultModeRequest.ALL.equals(request.issuerId());
        if (!all && !issuers.contains(request.issuerId())) {
            throw new InvalidFaultModeException("Émetteur inconnu du switch : " + request.issuerId());
        }
        if (request.mode() == FaultType.SLOW_BANK && request.delayMs() == null) {
            throw new InvalidFaultModeException("delayMs est obligatoire pour SLOW_BANK");
        }
        Instant now = clock.instant();
        Instant expiresAt = request.durationSeconds() == null ? null : now.plusSeconds(request.durationSeconds());
        Integer delayMs = request.mode() == FaultType.SLOW_BANK ? request.delayMs() : null;
        Collection<String> targets = all ? issuers : List.of(request.issuerId());
        try {
            for (String issuerId : targets) {
                apply(issuerId, request.mode(), delayMs, now, expiresAt, activatedBy);
            }
            repository.flush();
        } finally {
            invalidate();
        }
        log.warn("MODE PANNE : {} vers {} (délai {} ms, expire {}) par {}", request.mode(), request.issuerId(),
                delayMs, expiresAt, activatedBy);
        return new FaultModeView(request.issuerId(), request.mode(), delayMs, now, expiresAt, activatedBy);
    }

    /** Lève toutes les pannes. */
    @Transactional
    public void clear(String clearedBy) {
        repository.deleteAllInBatch();
        invalidate();
        log.warn("MODE PANNE : toutes les pannes levées par {}", clearedBy);
    }

    /** Panne en vigueur vers cet émetteur (chemin du paiement : copie locale, voir la classe). */
    public Optional<ActiveFault> activeFor(String issuerId) {
        ActiveFault fault = current().faults().get(issuerId);
        return fault != null && fault.isActiveAt(clock.instant()) ? Optional.of(fault) : Optional.empty();
    }

    private void apply(String issuerId, FaultType mode, Integer delayMs, Instant now, Instant expiresAt,
                       String activatedBy) {
        Optional<FaultMode> existing = repository.findById(issuerId);
        if (mode == FaultType.NONE) {
            existing.ifPresent(repository::delete);
        } else if (existing.isPresent()) {
            existing.get().replace(mode, delayMs, now, expiresAt, activatedBy);
        } else {
            repository.save(FaultMode.create(issuerId, mode, delayMs, now, expiresAt, activatedBy));
        }
    }

    private Snapshot current() {
        Snapshot s = snapshot;
        if (s != null && System.nanoTime() - s.loadedAtNanos() < refreshNanos) {
            return s;
        }
        try {
            Map<String, ActiveFault> faults = repository.findAll().stream()
                    .map(f -> new ActiveFault(f.getIssuerId(), f.getMode(), f.getDelayMs(), f.getExpiresAt()))
                    .collect(Collectors.toUnmodifiableMap(ActiveFault::issuerId, Function.identity()));
            s = new Snapshot(faults, System.nanoTime());
            snapshot = s;
            return s;
        } catch (RuntimeException e) {
            // Base momentanément injoignable : on garde la dernière copie connue (aucune panne au démarrage)
            log.warn("Pannes non relues ({}), dernière copie conservée", e.getMessage());
            return s != null ? s : new Snapshot(Map.of(), System.nanoTime());
        }
    }

    private void invalidate() {
        snapshot = null;
    }
}
