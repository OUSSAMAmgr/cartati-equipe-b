package com.cartati.switching.mapper;

import com.cartati.switching.domain.SwitchTransaction;
import com.cartati.switching.dto.AuthorizationResponse;
import com.cartati.switching.dto.TransactionView;

/** Journal → DTO du contrat. La réponse rejouée d'un doublon est reconstruite à l'identique depuis le journal. */
public final class TransactionMapper {

    private TransactionMapper() {
    }

    public static AuthorizationResponse toAuthorizationResponse(SwitchTransaction tx) {
        return new AuthorizationResponse(tx.getTransactionId(), tx.getStatus(), tx.getRefusalCode(),
                tx.getPendingReason(), tx.getAuthorizationCode(), tx.getIssuerId(), tx.getAmount(),
                tx.getMaskedPan(), tx.getOtpExpiresAt(), tx.getOtpAttemptsLeft(),
                // Demande encore en vol (doublon reçu pendant l'appel à l'émetteur) : date de l'état courant
                tx.getRespondedAt() != null ? tx.getRespondedAt() : tx.getUpdatedAt());
    }

    public static TransactionView toView(SwitchTransaction tx) {
        return new TransactionView(tx.getTransactionId(), tx.getStatus(), tx.getRefusalCode(), tx.getPendingReason(),
                tx.getAuthorizationCode(), tx.getAcquirerId(), tx.getIssuerId(), tx.getMerchantId(), tx.getChannel(),
                tx.getAmount(), tx.getCapturedAmount(), tx.getRefundedAmount(), tx.getCurrency(), tx.getMaskedPan(),
                tx.getReversalStatus(), tx.getIssuerLatencyMs(), tx.getCreatedAt(), tx.getUpdatedAt());
    }
}
