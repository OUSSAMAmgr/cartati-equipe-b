package com.cartati.switching.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.domain.SwitchRefund;

/** Réponse de {@code POST /api/switch/refunds} (contrat switch.yaml : RefundResponse). Montants en centimes. */
public record RefundResponse(UUID refundId, UUID transactionId, long amount, long refundedTotal,
                             TransactionStatus status, Instant refundedAt) {

    public static RefundResponse of(SwitchRefund refund) {
        return new RefundResponse(refund.getRefundId(), refund.getTransactionId(), refund.getAmount(),
                refund.getRefundedTotal(), refund.getStatusAfter(), refund.getRefundedAt());
    }
}
