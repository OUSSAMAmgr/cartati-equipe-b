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
import jakarta.persistence.Version;

import com.cartati.commons.transaction.IllegalTransitionException;
import com.cartati.commons.transaction.RefusalCode;
import com.cartati.commons.transaction.TransactionStatus;

/**
 * Entrée du journal du switch, identifiée par le {@code transactionId} de l'acquéreur (clé primaire =
 * idempotence). Elle naît EN_ATTENTE avant l'appel à l'émetteur ; chaque changement de statut passe par
 * {@link TransactionStatus#transitionTo} (409 TRANSITION_INTERDITE sinon). Seule une réponse explicite de
 * l'émetteur peut la rendre AUTORISEE : un timeout la laisse EN_ATTENTE (ISSUER_TIMEOUT, reversal à envoyer).
 */
@Entity
@Table(name = "transactions")
public class SwitchTransaction {

    @Id
    @Column(name = "transaction_id")
    private UUID transactionId;

    @Column(name = "acquirer_id", length = 32, updatable = false)
    private String acquirerId;

    @Column(name = "merchant_id", nullable = false, length = 64, updatable = false)
    private String merchantId;

    @Column(name = "merchant_name", length = 120, updatable = false)
    private String merchantName;

    @Column(name = "merchant_country", length = 2, updatable = false)
    private String merchantCountry;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, updatable = false)
    private Channel channel;

    @Column(nullable = false, updatable = false)
    private long amount;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "masked_pan", nullable = false, length = 19, updatable = false)
    private String maskedPan;

    @Column(name = "issuer_id", nullable = false, length = 32, updatable = false)
    private String issuerId;

    @Column(name = "request_hash", nullable = false, length = 64, updatable = false)
    private String requestHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TransactionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "refusal_code", length = 30)
    private RefusalCode refusalCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "pending_reason", length = 30)
    private PendingReason pendingReason;

    @Column(name = "authorization_code", length = 6)
    private String authorizationCode;

    @Column(name = "otp_expires_at")
    private Instant otpExpiresAt;

    @Column(name = "otp_attempts_left")
    private Integer otpAttemptsLeft;

    @Column(name = "captured_amount", nullable = false)
    private long capturedAmount;

    @Column(name = "refunded_amount", nullable = false)
    private long refundedAmount;

    // Date de la capture donnée par l'émetteur (il fait foi) : place la capture dans une journée de compensation
    @Column(name = "captured_at")
    private Instant capturedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "reversal_status", nullable = false, length = 20)
    private ReversalStatus reversalStatus;

    @Column(name = "reversal_attempts", nullable = false)
    private int reversalAttempts;

    @Column(name = "reversal_requested_at")
    private Instant reversalRequestedAt;

    @Column(name = "issuer_latency_ms")
    private Long issuerLatencyMs;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    @Column(name = "responded_at")
    private Instant respondedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    // Wrapper : null = entité neuve (persist, jamais merge), donc un doublon de transactionId échoue sur la clé
    @Version
    private Long version;

    protected SwitchTransaction() {
    }

    /** Données de la demande retenues au journal (jamais de PAN complet ni de CVV). */
    public record Request(
            UUID transactionId,
            String acquirerId,
            String merchantId,
            String merchantName,
            String merchantCountry,
            Channel channel,
            long amount,
            String currency,
            String maskedPan,
            Instant requestedAt
    ) {
    }

    /** Nouvelle entrée EN_ATTENTE, inscrite avant tout appel à l'émetteur. */
    public static SwitchTransaction create(Request request, String issuerId, String requestHash, Instant now) {
        Objects.requireNonNull(request.transactionId(), "transactionId");
        if (request.amount() <= 0) {
            throw new IllegalArgumentException("montant en centimes strictement positif");
        }
        SwitchTransaction tx = new SwitchTransaction();
        tx.transactionId = request.transactionId();
        tx.acquirerId = request.acquirerId();
        tx.merchantId = Objects.requireNonNull(request.merchantId(), "merchantId");
        tx.merchantName = request.merchantName();
        tx.merchantCountry = request.merchantCountry();
        tx.channel = Objects.requireNonNull(request.channel(), "channel");
        tx.amount = request.amount();
        tx.currency = Objects.requireNonNull(request.currency(), "currency");
        tx.maskedPan = Objects.requireNonNull(request.maskedPan(), "maskedPan");
        tx.issuerId = Objects.requireNonNull(issuerId, "issuerId");
        tx.requestHash = Objects.requireNonNull(requestHash, "requestHash");
        tx.requestedAt = Objects.requireNonNull(request.requestedAt(), "requestedAt");
        tx.status = TransactionStatus.EN_ATTENTE;
        tx.reversalStatus = ReversalStatus.NONE;
        tx.createdAt = now;
        tx.updatedAt = now;
        return tx;
    }

    /** Même transactionId : la demande est-elle la même (sinon 409 IDEMPOTENCY_CONFLICT) ? */
    public boolean isSameRequest(String otherRequestHash) {
        return requestHash.equals(otherRequestHash);
    }

    /**
     * Décision explicite de l'émetteur. EN_ATTENTE → AUTORISEE | REFUSEE, ou reste EN_ATTENTE (OTP_REQUIRED, OTP
     * faux avec des essais restants). Une décision arrivée après un timeout est acceptée tant que la transaction
     * est EN_ATTENTE : c'est la vraie réponse de l'émetteur.
     */
    public void applyDecision(IssuerDecision decision, long latencyMs, Instant now) {
        if (decision.status() == TransactionStatus.EN_ATTENTE) {
            if (status != TransactionStatus.EN_ATTENTE) {
                throw new IllegalTransitionException(status, TransactionStatus.EN_ATTENTE);
            }
        } else {
            status = status.transitionTo(decision.status());
        }
        refusalCode = decision.refusalCode();
        pendingReason = decision.pendingReason();
        authorizationCode = decision.authorizationCode();
        otpExpiresAt = decision.otpExpiresAt();
        otpAttemptsLeft = decision.otpAttemptsLeft();
        touch(latencyMs, now);
    }

    /**
     * Pas de réponse de l'émetteur dans le budget (5 s) : la demande a pu être traitée, on ne sait pas. On reste
     * EN_ATTENTE (jamais AUTORISEE par défaut) et un reversal doit annuler une éventuelle provision.
     */
    public void markIssuerTimeout(long latencyMs, Instant now) {
        requirePending(TransactionStatus.EN_ATTENTE);
        pendingReason = PendingReason.ISSUER_TIMEOUT;
        reversalStatus = ReversalStatus.PENDING;
        reversalAttempts = 1;
        reversalRequestedAt = now;
        touch(latencyMs, now);
    }

    /** Pas d'accusé de l'émetteur à temps : le reversal est republié (même transaction, nouvel envoi). */
    public void retryReversal(Instant now) {
        if (reversalStatus != ReversalStatus.PENDING) {
            throw new IllegalStateException("Aucun reversal en attente d'accusé pour " + transactionId);
        }
        reversalAttempts++;
        reversalRequestedAt = now;
        updatedAt = now;
    }

    /**
     * Accusé du reversal par l'émetteur, avec l'état qu'il retient. Le reversal est acquitté ; une entrée encore
     * EN_ATTENTE prend cet état final (ANNULEE, ou REFUSEE si l'émetteur avait refusé). Une entrée déjà décidée
     * ne change pas (accusé en double, ou reçu après une autre décision).
     *
     * @return vrai si le statut de l'entrée a changé
     */
    public boolean acknowledgeReversal(TransactionStatus issuerStatus, RefusalCode issuerRefusal, Instant now) {
        reversalStatus = ReversalStatus.ACKNOWLEDGED;
        updatedAt = now;
        if (status != TransactionStatus.EN_ATTENTE
                || (issuerStatus != TransactionStatus.ANNULEE && issuerStatus != TransactionStatus.REFUSEE)) {
            return false;
        }
        status = status.transitionTo(issuerStatus);
        refusalCode = issuerStatus == TransactionStatus.REFUSEE
                ? Objects.requireNonNullElse(issuerRefusal, RefusalCode.BANQUE_INDISPONIBLE) : null;
        pendingReason = null;
        otpExpiresAt = null;
        otpAttemptsLeft = null;
        return true;
    }

    /**
     * L'émetteur n'a certainement pas traité la demande (circuit ouvert, bulkhead plein, connexion refusée,
     * erreur 5xx) : refus immédiat {@code BANQUE_INDISPONIBLE}, sans reversal.
     */
    public void refuseWithoutIssuer(RefusalCode code, Long latencyMs, Instant now) {
        status = status.transitionTo(TransactionStatus.REFUSEE);
        refusalCode = Objects.requireNonNull(code, "code");
        pendingReason = null;
        otpExpiresAt = null;
        otpAttemptsLeft = null;
        touch(latencyMs, now);
    }

    /** Capture confirmée par l'émetteur, datée de l'instant présent (voir {@link #capture(long, Instant, Instant)}). */
    public void capture(long captured, Instant now) {
        capture(captured, now, now);
    }

    /**
     * Capture confirmée par l'émetteur : AUTORISEE → CAPTUREE pour {@code captured} centimes (≤ autorisé), à la
     * date {@code issuerCapturedAt} de l'émetteur (absente : {@code now}). Cette date range la capture dans une
     * journée de compensation, la même que celle de l'émetteur.
     */
    public void capture(long captured, Instant issuerCapturedAt, Instant now) {
        if (captured <= 0 || captured > amount) {
            throw new IllegalArgumentException("montant capturé hors de ]0, " + amount + "] : " + captured);
        }
        status = status.transitionTo(TransactionStatus.CAPTUREE);
        capturedAmount = captured;
        capturedAt = Objects.requireNonNullElse(issuerCapturedAt, now);
        updatedAt = now;
    }

    /** Annulation par le commerçant confirmée par l'émetteur (provision libérée) : AUTORISEE → ANNULEE. */
    public void cancel(Instant now) {
        status = status.transitionTo(TransactionStatus.ANNULEE);
        updatedAt = now;
    }

    /**
     * Remboursement confirmé par l'émetteur, qui fait foi : le cumul remboursé devient son {@code refundedTotal}
     * (jamais en baisse : deux confirmations peuvent arriver dans le désordre), et REMBOURSEE s'il l'annonce.
     *
     * @return vrai si l'entrée a changé
     */
    public boolean applyRefund(long issuerRefundedTotal, TransactionStatus issuerStatus, Instant now) {
        if (!isCaptured()) {
            throw new IllegalTransitionException(status, TransactionStatus.REMBOURSEE);
        }
        if (issuerRefundedTotal < 0 || issuerRefundedTotal > capturedAmount) {
            throw new IllegalArgumentException("total remboursé hors de [0, " + capturedAmount + "] : "
                    + issuerRefundedTotal);
        }
        boolean changed = false;
        if (issuerRefundedTotal > refundedAmount) {
            refundedAmount = issuerRefundedTotal;
            changed = true;
        }
        if (issuerStatus == TransactionStatus.REMBOURSEE && status == TransactionStatus.CAPTUREE) {
            status = status.transitionTo(TransactionStatus.REMBOURSEE);
            changed = true;
        }
        if (changed) {
            updatedAt = now;
        }
        return changed;
    }

    /** Vrai si la transaction a été capturée (CAPTUREE, ou REMBOURSEE ensuite). */
    public boolean isCaptured() {
        return status == TransactionStatus.CAPTUREE || status == TransactionStatus.REMBOURSEE;
    }

    private void requirePending(TransactionStatus target) {
        if (status != TransactionStatus.EN_ATTENTE) {
            throw new IllegalTransitionException(status, target);
        }
    }

    private void touch(Long latencyMs, Instant now) {
        issuerLatencyMs = latencyMs;
        respondedAt = now;
        updatedAt = now;
    }

    public boolean isAwaitingOtp() {
        return status == TransactionStatus.EN_ATTENTE && pendingReason == PendingReason.OTP_REQUIRED;
    }

    public UUID getTransactionId() { return transactionId; }
    public String getAcquirerId() { return acquirerId; }
    public String getMerchantId() { return merchantId; }
    public String getMerchantName() { return merchantName; }
    public String getMerchantCountry() { return merchantCountry; }
    public Channel getChannel() { return channel; }
    public long getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public String getMaskedPan() { return maskedPan; }
    public String getIssuerId() { return issuerId; }
    public String getRequestHash() { return requestHash; }
    public TransactionStatus getStatus() { return status; }
    public RefusalCode getRefusalCode() { return refusalCode; }
    public PendingReason getPendingReason() { return pendingReason; }
    public String getAuthorizationCode() { return authorizationCode; }
    public Instant getOtpExpiresAt() { return otpExpiresAt; }
    public Integer getOtpAttemptsLeft() { return otpAttemptsLeft; }
    public long getCapturedAmount() { return capturedAmount; }
    public long getRefundedAmount() { return refundedAmount; }
    public Instant getCapturedAt() { return capturedAt; }
    public ReversalStatus getReversalStatus() { return reversalStatus; }
    public int getReversalAttempts() { return reversalAttempts; }
    public Instant getReversalRequestedAt() { return reversalRequestedAt; }
    public Long getIssuerLatencyMs() { return issuerLatencyMs; }
    public Instant getRequestedAt() { return requestedAt; }
    public Instant getRespondedAt() { return respondedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
