package com.cartati.switching.clearing;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.cartati.switching.config.SwitchProperties;

/**
 * Production des fichiers de compensation : pour chaque émetteur visé, réservation du fichier (rang dans la
 * journée), puis job Spring Batch synchrone qui l'écrit et l'annonce. Sans {@code @Transactional} : le job gère ses
 * propres transactions (une par paquet de lignes, une pour la publication).
 */
@Service
public class ClearingService {

    private static final Logger log = LoggerFactory.getLogger(ClearingService.class);
    private static final int RESERVE_ATTEMPTS = 3;

    private final ClearingRegistry registry;
    private final JobLauncher jobLauncher;
    private final Job clearingJob;
    private final SwitchProperties properties;
    private final Clock clock;

    public ClearingService(ClearingRegistry registry, JobLauncher jobLauncher, Job clearingJob,
                           SwitchProperties properties, Clock clock) {
        this.registry = registry;
        this.jobLauncher = jobLauncher;
        this.clearingJob = clearingJob;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Fichiers de la journée {@code businessDate} (absente : journée en cours), pour {@code issuerId} ou tous les
     * émetteurs connus. Un batch planifié ne produit rien pour un émetteur qui a déjà son fichier planifié.
     */
    public List<ClearingFile> run(LocalDate businessDate, String issuerId, ClearingTrigger trigger) {
        LocalTime cutoff = properties.clearing().cutoff();
        Instant now = clock.instant();
        LocalDate date = businessDate != null ? businessDate : ClearingPeriod.businessDateAt(now, cutoff);
        ClearingPeriod period = ClearingPeriod.elapsed(date, cutoff, now);
        List<ClearingFile> produced = new ArrayList<>();
        for (String issuer : targets(issuerId)) {
            reserve(issuer, period, trigger).ifPresent(file -> produced.add(generate(file)));
        }
        return produced;
    }

    private List<String> targets(String issuerId) {
        if (issuerId == null) {
            return properties.issuers().keySet().stream().sorted().toList();
        }
        if (!properties.issuers().containsKey(issuerId)) {
            throw new UnknownIssuerException(issuerId);
        }
        return List.of(issuerId);
    }

    /** Deux réservations simultanées du même rang : la perdante recommence avec le rang suivant. */
    private Optional<ClearingFile> reserve(String issuerId, ClearingPeriod period, ClearingTrigger trigger) {
        for (int attempt = 1; ; attempt++) {
            try {
                return registry.reserve(issuerId, period, trigger);
            } catch (DataIntegrityViolationException taken) {
                if (trigger == ClearingTrigger.SCHEDULED && registry.scheduledExists(issuerId, period)) {
                    log.info("Fichier planifié {} {} déjà produit par une autre réplique", issuerId,
                            period.businessDate());
                    return Optional.empty();
                }
                if (attempt == RESERVE_ATTEMPTS) {
                    throw taken;
                }
            }
        }
    }

    private ClearingFile generate(ClearingFile file) {
        JobParameters parameters = new JobParametersBuilder()
                .addString(ClearingJobConfig.FILE_ID, file.getId().toString())
                .addString(ClearingJobConfig.ISSUER_ID, file.getIssuerId())
                .addString(ClearingJobConfig.PERIOD_START, file.getPeriodStart().toString())
                .addString(ClearingJobConfig.PERIOD_END, file.getPeriodEnd().toString())
                .toJobParameters();
        String failure;
        try {
            JobExecution execution = jobLauncher.run(clearingJob, parameters);
            if (execution.getStatus() == BatchStatus.COMPLETED) {
                return registry.getReady(file.getId());
            }
            failure = execution.getAllFailureExceptions().stream().findFirst()
                    .map(Throwable::getMessage).orElse(execution.getExitStatus().getExitCode());
        } catch (Exception e) {
            failure = e.getMessage();
        }
        log.error("Compensation {} {} n°{} en échec : {}", file.getIssuerId(), file.getBusinessDate(),
                file.getSequence(), failure);
        registry.markFailed(file.getId(), failure);
        throw new ClearingFailedException(file.getIssuerId(), failure);
    }
}
