package com.cartati.switching.clearing;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Fichier de compensation d'un émetteur pour une journée. Réservé GENERATING avant le job (son rang dans la
 * journée est alors fixé), puis READY avec son contenu, ses totaux de contrôle et son empreinte, ou FAILED.
 */
@Entity
@Table(name = "clearing_files")
public class ClearingFile {

    @Id
    private UUID id;

    @Column(name = "issuer_id", nullable = false, length = 32, updatable = false)
    private String issuerId;

    @Column(name = "business_date", nullable = false, updatable = false)
    private LocalDate businessDate;

    @Column(nullable = false, updatable = false)
    private int sequence;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false, length = 10, updatable = false)
    private ClearingTrigger trigger;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private ClearingFileStatus status;

    @Column(name = "period_start", nullable = false, updatable = false)
    private Instant periodStart;

    @Column(name = "period_end", nullable = false, updatable = false)
    private Instant periodEnd;

    @Column(name = "line_count", nullable = false)
    private int lineCount;

    @Column(name = "capture_count", nullable = false)
    private int captureCount;

    @Column(name = "capture_total", nullable = false)
    private long captureTotal;

    @Column(name = "refund_count", nullable = false)
    private int refundCount;

    @Column(name = "refund_total", nullable = false)
    private long refundTotal;

    @Column(name = "net_amount", nullable = false)
    private long netAmount;

    @Column(length = 64)
    private String checksum;

    @Column(columnDefinition = "text")
    private String content;

    @Column(length = 500)
    private String error;

    @Column(name = "generated_at")
    private Instant generatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    // Wrapper : null = entité neuve (persist), un doublon de rang échoue donc sur la contrainte unique
    @Version
    private Long version;

    protected ClearingFile() {
    }

    public static ClearingFile reserve(String issuerId, ClearingPeriod period, int sequence, ClearingTrigger trigger,
                                       Instant now) {
        if (sequence < 1) {
            throw new IllegalArgumentException("rang du fichier ≥ 1 : " + sequence);
        }
        ClearingFile file = new ClearingFile();
        file.id = UUID.randomUUID();
        file.issuerId = Objects.requireNonNull(issuerId, "issuerId");
        file.businessDate = period.businessDate();
        file.sequence = sequence;
        file.trigger = Objects.requireNonNull(trigger, "trigger");
        file.status = ClearingFileStatus.GENERATING;
        file.periodStart = period.start();
        file.periodEnd = period.end();
        file.createdAt = now;
        return file;
    }

    /** En-tête du CSV, daté de la génération. */
    public ClearingCsv.Header header(Instant generatedAt) {
        return new ClearingCsv.Header(id, issuerId, businessDate, sequence, periodStart, periodEnd, generatedAt);
    }

    /** Contenu écrit : le fichier devient téléchargeable et annoncé. */
    public void markReady(ClearingTotals totals, String content, String checksum, Instant generatedAt) {
        if (status != ClearingFileStatus.GENERATING) {
            throw new IllegalStateException("Fichier " + id + " déjà " + status);
        }
        this.lineCount = totals.lineCount();
        this.captureCount = totals.captureCount();
        this.captureTotal = totals.captureTotal();
        this.refundCount = totals.refundCount();
        this.refundTotal = totals.refundTotal();
        this.netAmount = totals.netAmount();
        this.content = Objects.requireNonNull(content, "content");
        this.checksum = Objects.requireNonNull(checksum, "checksum");
        this.generatedAt = generatedAt;
        this.status = ClearingFileStatus.READY;
    }

    public void markFailed(String reason) {
        if (status == ClearingFileStatus.GENERATING) {
            status = ClearingFileStatus.FAILED;
            error = reason == null ? null : reason.substring(0, Math.min(reason.length(), 500));
        }
    }

    public boolean isReady() {
        return status == ClearingFileStatus.READY;
    }

    /** Chemin du contenu, annoncé dans l'événement clearing.file.ready. */
    public String contentPath() {
        return "/api/switch/clearing/files/" + id + "/content";
    }

    public UUID getId() { return id; }
    public String getIssuerId() { return issuerId; }
    public LocalDate getBusinessDate() { return businessDate; }
    public int getSequence() { return sequence; }
    public ClearingTrigger getTrigger() { return trigger; }
    public ClearingFileStatus getStatus() { return status; }
    public Instant getPeriodStart() { return periodStart; }
    public Instant getPeriodEnd() { return periodEnd; }
    public int getLineCount() { return lineCount; }
    public int getCaptureCount() { return captureCount; }
    public long getCaptureTotal() { return captureTotal; }
    public int getRefundCount() { return refundCount; }
    public long getRefundTotal() { return refundTotal; }
    public long getNetAmount() { return netAmount; }
    public String getChecksum() { return checksum; }
    public String getContent() { return content; }
    public String getError() { return error; }
    public Instant getGeneratedAt() { return generatedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
