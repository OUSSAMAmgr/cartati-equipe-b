package com.cartati.switching.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.cartati.commons.transaction.TransactionStatus;

/** Remboursement confirmé par l'émetteur, identifié par le refundId de l'acquéreur. Immuable. */
@Entity
@Table(name = "refunds")
public class SwitchRefund {

    @Id
    @Column(name = "refund_id")
    private UUID refundId;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(nullable = false, updatable = false)
    private long amount;

    @Column(name = "refunded_total", nullable = false, updatable = false)
    private long refundedTotal;

    @Enumerated(EnumType.STRING)
    @Column(name = "status_after", nullable = false, length = 20, updatable = false)
    private TransactionStatus statusAfter;

    @Column(name = "refunded_at", nullable = false, updatable = false)
    private Instant refundedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected SwitchRefund() {
    }

    public static SwitchRefund create(UUID refundId, UUID transactionId, long amount, long refundedTotal,
                                      TransactionStatus statusAfter, Instant refundedAt, Instant now) {
        SwitchRefund refund = new SwitchRefund();
        refund.refundId = Objects.requireNonNull(refundId, "refundId");
        refund.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        refund.amount = amount;
        refund.refundedTotal = refundedTotal;
        refund.statusAfter = Objects.requireNonNull(statusAfter, "statusAfter");
        refund.refundedAt = Objects.requireNonNullElse(refundedAt, now);
        refund.createdAt = now;
        return refund;
    }

    public UUID getRefundId() { return refundId; }
    public UUID getTransactionId() { return transactionId; }
    public long getAmount() { return amount; }
    public long getRefundedTotal() { return refundedTotal; }
    public TransactionStatus getStatusAfter() { return statusAfter; }
    public Instant getRefundedAt() { return refundedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
