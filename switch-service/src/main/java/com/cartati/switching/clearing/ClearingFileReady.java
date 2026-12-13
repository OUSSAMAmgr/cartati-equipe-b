package com.cartati.switching.clearing;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.cartati.commons.kafka.CartatiEvent;
import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * Message du topic {@code clearing.file.ready} (contrat events.yaml) : fichier prêt à télécharger, avec ses totaux
 * de contrôle et son empreinte. Clé du message et en-tête {@code X-Transaction-Id} = {@code fileId} (un fichier
 * regroupe des milliers de transactions).
 */
public record ClearingFileReady(
        UUID eventId,
        String eventType,
        UUID fileId,
        String issuerId,
        LocalDate businessDate,
        int sequence,
        Instant periodStart,
        Instant periodEnd,
        int lineCount,
        long captureTotal,
        long refundTotal,
        long netAmount,
        String checksum,
        String contentPath,
        Instant generatedAt,
        Instant occurredAt
) implements CartatiEvent {

    public static final String TYPE = "ClearingFileReady";

    public static ClearingFileReady of(ClearingFile file) {
        return new ClearingFileReady(UUID.randomUUID(), TYPE, file.getId(), file.getIssuerId(),
                file.getBusinessDate(), file.getSequence(), file.getPeriodStart(), file.getPeriodEnd(),
                file.getLineCount(), file.getCaptureTotal(), file.getRefundTotal(), file.getNetAmount(),
                file.getChecksum(), file.contentPath(), file.getGeneratedAt(), file.getGeneratedAt());
    }

    /** Clé Kafka et corrélation des logs : le fichier (pas de transaction unique). */
    @Override
    @JsonIgnore
    public UUID transactionId() {
        return fileId;
    }
}
