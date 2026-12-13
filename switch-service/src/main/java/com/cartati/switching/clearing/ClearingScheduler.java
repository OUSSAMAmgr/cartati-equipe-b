package com.cartati.switching.clearing;

import java.time.Clock;
import java.time.LocalDate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.cartati.switching.config.SwitchProperties;

/**
 * Batch du soir : juste après la coupure (23h01 UTC par défaut), un fichier par émetteur pour la journée qui
 * vient de se clore. Lancé par chaque réplique ; la contrainte unique des fichiers planifiés n'en laisse passer
 * qu'un par émetteur.
 */
@Component
@ConditionalOnProperty(name = "cartati.switch.clearing.schedule-enabled", havingValue = "true", matchIfMissing = true)
public class ClearingScheduler {

    private static final Logger log = LoggerFactory.getLogger(ClearingScheduler.class);

    private final ClearingService clearing;
    private final SwitchProperties properties;
    private final Clock clock;

    public ClearingScheduler(ClearingService clearing, SwitchProperties properties, Clock clock) {
        this.clearing = clearing;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(cron = "${cartati.switch.clearing.cron:0 1 23 * * *}", zone = "UTC")
    public void runNightly() {
        LocalDate businessDate = ClearingPeriod.lastClosedAt(clock.instant(), properties.clearing().cutoff());
        try {
            int produced = clearing.run(businessDate, null, ClearingTrigger.SCHEDULED).size();
            log.info("Compensation du {} : {} fichier(s) produit(s)", businessDate, produced);
        } catch (RuntimeException e) {
            log.error("Compensation planifiée du {} en échec : {}", businessDate, e.getMessage());
        }
    }
}
