package com.cartati.switching.clearing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.UUID;

/**
 * Format CSV du fichier de compensation (contrat switch.yaml, {@code downloadClearingFile}) : UTF-8, {@code ;},
 * fin de ligne {@code \n}, un enregistrement par ligne, son type en premier champ.
 * <pre>
 * H;fileId;issuerId;businessDate;sequence;periodStart;periodEnd;generatedAt
 * D;CAPTURE|REFUND;transactionId;refundId;acquirerId;merchantId;maskedPan;amount;currency;occurredAt;authorizationCode
 * T;lineCount;captureCount;captureTotal;refundCount;refundTotal;netAmount
 * </pre>
 * Aucun champ ne contient {@code ;} (UUID, codes, PAN masqué, montants, dates ISO 8601).
 */
public final class ClearingCsv {

    public static final String MEDIA_TYPE = "text/csv";

    private ClearingCsv() {
    }

    /** En-tête du fichier. */
    public record Header(UUID fileId, String issuerId, LocalDate businessDate, int sequence, Instant periodStart,
                         Instant periodEnd, Instant generatedAt) {
    }

    public static String format(Header header, List<ClearingLine> lines, ClearingTotals totals) {
        StringBuilder csv = new StringBuilder();
        csv.append(record("H", header.fileId(), header.issuerId(), header.businessDate(), header.sequence(),
                header.periodStart(), header.periodEnd(), header.generatedAt()));
        for (ClearingLine line : lines) {
            csv.append(record("D", line.lineType(), line.transactionId(), line.refundId(), line.acquirerId(),
                    line.merchantId(), line.maskedPan(), line.amount(), line.currency(), line.occurredAt(),
                    line.authorizationCode()));
        }
        csv.append(record("T", totals.lineCount(), totals.captureCount(), totals.captureTotal(),
                totals.refundCount(), totals.refundTotal(), totals.netAmount()));
        return csv.toString();
    }

    /** Empreinte SHA-256 (hexadécimal minuscule) des octets UTF-8 du contenu. */
    public static String sha256(String content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponible", e);
        }
    }

    private static String record(Object... fields) {
        StringJoiner joiner = new StringJoiner(";", "", "\n");
        for (Object field : fields) {
            joiner.add(Objects.toString(field, ""));
        }
        return joiner.toString();
    }
}
