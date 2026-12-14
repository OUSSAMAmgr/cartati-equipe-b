package com.cartati.switching.clearing;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Objects;

/**
 * Journée de compensation {@code D} : de {@code D-1} à l'heure de coupure (incluse) jusqu'à {@code D} à l'heure de
 * coupure (exclue), en UTC. Avec la coupure de 23h00, une capture de 23h30 compte pour le lendemain.
 *
 * @param businessDate journée de compensation
 * @param start        début (inclus)
 * @param end          fin (exclue) ; avant la fin de la journée, l'instant du déclenchement
 */
public record ClearingPeriod(LocalDate businessDate, Instant start, Instant end) {

    public ClearingPeriod {
        Objects.requireNonNull(businessDate, "businessDate");
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException("période vide : " + start + " → " + end);
        }
    }

    /** Journée complète {@code D}. */
    public static ClearingPeriod of(LocalDate businessDate, LocalTime cutoff) {
        return new ClearingPeriod(businessDate,
                businessDate.minusDays(1).atTime(cutoff).toInstant(ZoneOffset.UTC),
                businessDate.atTime(cutoff).toInstant(ZoneOffset.UTC));
    }

    /** Journée de compensation qui contient l'instant {@code t}. */
    public static LocalDate businessDateAt(Instant t, LocalTime cutoff) {
        LocalDateTime utc = LocalDateTime.ofInstant(t, ZoneOffset.UTC);
        return utc.toLocalTime().isBefore(cutoff) ? utc.toLocalDate() : utc.toLocalDate().plusDays(1);
    }

    /** Dernière journée de compensation close à l'instant {@code t} (celle du batch du soir). */
    public static LocalDate lastClosedAt(Instant t, LocalTime cutoff) {
        return businessDateAt(t, cutoff).minusDays(1);
    }

    /**
     * Partie déjà écoulée de la journée {@code D} à l'instant {@code now} : la journée entière si elle est close,
     * sinon jusqu'à {@code now}. Une journée pas encore commencée est refusée.
     */
    public static ClearingPeriod elapsed(LocalDate businessDate, LocalTime cutoff, Instant now) {
        ClearingPeriod full = of(businessDate, cutoff);
        if (!now.isAfter(full.start)) {
            throw new InvalidClearingDateException(businessDate);
        }
        return now.isBefore(full.end) ? new ClearingPeriod(businessDate, full.start, now) : full;
    }
}
