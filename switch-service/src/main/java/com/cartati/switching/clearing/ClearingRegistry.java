package com.cartati.switching.clearing;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registre des fichiers de compensation (transactions courtes, appelées par {@link ClearingService} avant et
 * après le job). La réservation fixe le rang du fichier dans la journée ; deux réservations simultanées du même
 * rang, ou deux batchs planifiés (2 répliques), se heurtent à une contrainte unique.
 */
@Service
@Transactional(readOnly = true)
public class ClearingRegistry {

    private final ClearingFileRepository files;
    private final Clock clock;

    public ClearingRegistry(ClearingFileRepository files, Clock clock) {
        this.files = files;
        this.clock = clock;
    }

    /**
     * Réserve le fichier suivant de la journée. Vide si un fichier planifié existe déjà (un seul par émetteur et
     * par journée). {@code DataIntegrityViolationException} si une autre réservation a pris le même rang.
     */
    @Transactional
    public Optional<ClearingFile> reserve(String issuerId, ClearingPeriod period, ClearingTrigger trigger) {
        if (trigger == ClearingTrigger.SCHEDULED && scheduledExists(issuerId, period)) {
            return Optional.empty();
        }
        int next = files.maxSequence(issuerId, period.businessDate()) + 1;
        return Optional.of(files.saveAndFlush(ClearingFile.reserve(issuerId, period, next, trigger, clock.instant())));
    }

    public boolean scheduledExists(String issuerId, ClearingPeriod period) {
        return files.existsByIssuerIdAndBusinessDateAndTrigger(issuerId, period.businessDate(),
                ClearingTrigger.SCHEDULED);
    }

    @Transactional
    public void markFailed(UUID fileId, String reason) {
        files.findById(fileId).ifPresent(file -> file.markFailed(reason));
    }

    /** Fichier prêt (GENERATING et FAILED ne sont jamais exposés). */
    public ClearingFile getReady(UUID fileId) {
        return files.findById(fileId).filter(ClearingFile::isReady)
                .orElseThrow(() -> new ClearingFileNotFoundException(fileId));
    }

    public List<ClearingFile> listReady(LocalDate businessDate, String issuerId) {
        ClearingFileStatus ready = ClearingFileStatus.READY;
        if (businessDate != null && issuerId != null) {
            return files.findTop100ByStatusAndBusinessDateAndIssuerIdOrderBySequenceDesc(ready, businessDate, issuerId);
        }
        if (businessDate != null) {
            return files.findTop100ByStatusAndBusinessDateOrderBySequenceDescIssuerIdAsc(ready, businessDate);
        }
        if (issuerId != null) {
            return files.findTop100ByStatusAndIssuerIdOrderByBusinessDateDescSequenceDesc(ready, issuerId);
        }
        return files.findTop100ByStatusOrderByBusinessDateDescSequenceDescIssuerIdAsc(ready);
    }
}
