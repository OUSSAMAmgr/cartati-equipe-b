package com.cartati.switching.clearing;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Description d'un fichier de compensation (contrat switch.yaml : ClearingFile). */
public record ClearingFileView(
        UUID fileId,
        String issuerId,
        LocalDate businessDate,
        int sequence,
        ClearingTrigger trigger,
        Instant periodStart,
        Instant periodEnd,
        int lineCount,
        int captureCount,
        long captureTotal,
        int refundCount,
        long refundTotal,
        long netAmount,
        String checksum,
        Instant generatedAt
) {

    public static ClearingFileView of(ClearingFile file) {
        return new ClearingFileView(file.getId(), file.getIssuerId(), file.getBusinessDate(), file.getSequence(),
                file.getTrigger(), file.getPeriodStart(), file.getPeriodEnd(), file.getLineCount(),
                file.getCaptureCount(), file.getCaptureTotal(), file.getRefundCount(), file.getRefundTotal(),
                file.getNetAmount(), file.getChecksum(), file.getGeneratedAt());
    }
}
