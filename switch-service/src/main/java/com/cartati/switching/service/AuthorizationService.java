package com.cartati.switching.service;

import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import com.cartati.commons.transaction.IllegalTransitionException;
import com.cartati.commons.transaction.RefusalCode;
import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.domain.IssuerDecision;
import com.cartati.switching.domain.SwitchTransaction;
import com.cartati.switching.dto.AuthorizationRequest;
import com.cartati.switching.exception.OtpNotExpectedException;
import com.cartati.switching.fraud.FraudCheck;
import com.cartati.switching.fraud.FraudRule;
import com.cartati.switching.issuer.IssuerAuthorizationRequest;
import com.cartati.switching.issuer.IssuerOutcome;
import com.cartati.switching.issuer.OtpVerifyRequest;
import com.cartati.switching.issuer.ResilientIssuerGateway;
import com.cartati.switching.token.Detokenization;
import com.cartati.switching.token.TokenServiceClient;

/**
 * Autorisation de bout en bout côté switch : journal (EN_ATTENTE, idempotent) → [WALLET : détokenisation et
 * anti-rejeu par le token-service] → anti-fraude → émetteur (résilient) → journal. Une règle anti-fraude déclenchée refuse (FRAUDE_SUSPECTEE) sans appeler l'émetteur.
 * <p>
 * Volontairement SANS {@code @Transactional} : une transaction ouverte pendant l'appel à l'émetteur (jusqu'à
 * 5 s) tiendrait une connexion du pool et un verrou ; chaque écriture du journal est sa propre transaction
 * courte (TransactionJournal, un autre bean : pas d'auto-invocation).
 * <p>
 * Statut journalisé selon l'issue : décision explicite → AUTORISEE / REFUSEE / EN_ATTENTE (OTP) ; pas de
 * réponse à temps ou réponse ambiguë → EN_ATTENTE ISSUER_TIMEOUT + reversal à envoyer (jamais AUTORISEE) ;
 * demande certainement non traitée → REFUSEE BANQUE_INDISPONIBLE.
 */
@Service
public class AuthorizationService {

    /** Code de C pour un PAN inconnu dans un BIN connu : traité comme une fraude (test de cartes). */
    static final String UNKNOWN_CARD = "CARTE_INCONNUE";

    private static final Logger log = LoggerFactory.getLogger(AuthorizationService.class);

    private final AuthorizationIntake intake;
    private final TransactionJournal journal;
    private final ResilientIssuerGateway issuers;
    private final FraudCheck fraud;
    private final TokenServiceClient tokens;
    private final AuthorizationMetrics metrics;

    public AuthorizationService(AuthorizationIntake intake, TransactionJournal journal,
                                ResilientIssuerGateway issuers, FraudCheck fraud, TokenServiceClient tokens,
                                AuthorizationMetrics metrics) {
        this.metrics = metrics;
        this.intake = intake;
        this.journal = journal;
        this.issuers = issuers;
        this.fraud = fraud;
        this.tokens = tokens;
    }

    /** @param replayed vrai si la réponse est celle, stockée, d'une demande déjà reçue */
    public record Result(SwitchTransaction transaction, boolean replayed) {
    }

    public Result authorize(AuthorizationRequest request) {
        Result result = request.paysByWallet() ? authorizeWallet(request) : route(intake.open(request), request, false);
        if (!result.replayed()) {
            metrics.record(AuthorizationMetrics.Step.REQUEST, result.transaction());
        }
        return result;
    }

    /**
     * Paiement WALLET : doublon (même transactionId) → réponse du journal, SANS rappeler le token-service ;
     * sinon détokenisation (anti-rejeu) AVANT l'émetteur. QR rejoué, falsifié, expiré ou token inactif →
     * REFUSEE FRAUDE_SUSPECTEE, l'émetteur n'est jamais appelé et le solde jamais touché.
     */
    private Result authorizeWallet(AuthorizationRequest request) {
        Optional<AuthorizationIntake.Intake> known = intake.replayIfKnown(request);
        if (known.isPresent()) {
            return route(known.get(), request, true);
        }
        Detokenization outcome = tokens.detokenize(request.transactionId(), request.amount(), request.wallet());
        return switch (outcome) {
            case Detokenization.Accepted accepted -> {
                AuthorizationRequest withCard = request.withDetokenizedCard(accepted.card());
                yield route(intake.open(withCard), withCard, true);
            }
            case Detokenization.Refused refused -> {
                log.info("Paiement WALLET refusé par le token-service ({}) : FRAUDE_SUSPECTEE sans appel à l'émetteur",
                        refused.code());
                yield replayedOr(intake.openRefused(request, RefusalCode.FRAUDE_SUSPECTEE));
            }
            case Detokenization.Unavailable unavailable ->
                    replayedOr(intake.openRefused(request, RefusalCode.BANQUE_INDISPONIBLE));
        };
    }

    private static Result replayedOr(AuthorizationIntake.Intake opened) {
        return new Result(opened.transaction(), !opened.fresh());
    }

    private Result route(AuthorizationIntake.Intake opened, AuthorizationRequest request, boolean tokenized) {
        if (!opened.fresh()) {
            log.info("Demande déjà reçue : réponse du journal rejouée ({})", opened.transaction().getStatus());
            return new Result(opened.transaction(), true);
        }
        SwitchTransaction tx = opened.transaction();
        Optional<FraudRule> suspicious = fraud.evaluate(request);
        if (suspicious.isPresent()) {
            SwitchTransaction refused = journal.recordDecision(tx.getTransactionId(),
                    IssuerDecision.refused(RefusalCode.FRAUDE_SUSPECTEE), 0);
            log.info("Autorisation refusée par l'anti-fraude du switch ({}, {}) sans appel à {}",
                    suspicious.get(), refused.getMaskedPan(), refused.getIssuerId());
            return new Result(refused, false);
        }
        IssuerAuthorizationRequest forward = new IssuerAuthorizationRequest(request.transactionId(),
                request.amount(), request.currencyOrDefault(), request.channel(), request.merchantId(),
                request.merchantName(), request.merchantCountry(), request.card(), tokenized, request.requestedAt());
        long start = System.nanoTime();
        IssuerOutcome outcome = issuers.authorize(tx.getIssuerId(), forward);
        long latencyMs = elapsedMs(start);
        SwitchTransaction recorded = record(tx.getTransactionId(), outcome, latencyMs);
        log.info("Autorisation routée vers {} ({}) : {} {} en {} ms", recorded.getIssuerId(), recorded.getMaskedPan(),
                recorded.getStatus(), reasonOf(recorded), latencyMs);
        return new Result(recorded, false);
    }

    /**
     * Relais de l'OTP vers l'émetteur. Décision déjà prise (OTP déjà validé, refus) : l'état du journal est
     * renvoyé tel quel, l'émetteur n'est pas rappelé.
     */
    public SwitchTransaction submitOtp(UUID transactionId, String otp) {
        SwitchTransaction tx = journal.get(transactionId);
        if (!tx.isAwaitingOtp()) {
            if (tx.getStatus() != TransactionStatus.EN_ATTENTE) {
                return tx;
            }
            throw new OtpNotExpectedException();
        }
        long start = System.nanoTime();
        IssuerOutcome outcome = issuers.verifyOtp(tx.getIssuerId(), new OtpVerifyRequest(transactionId, otp));
        SwitchTransaction decided = record(transactionId, outcome, elapsedMs(start));
        metrics.record(AuthorizationMetrics.Step.OTP, decided);
        return decided;
    }

    private SwitchTransaction record(UUID transactionId, IssuerOutcome outcome, long latencyMs) {
        try {
            return switch (outcome) {
                case IssuerOutcome.Decided decided -> journal.recordDecision(transactionId, decided.decision(), latencyMs);
                case IssuerOutcome.TimedOut timedOut -> journal.recordIssuerTimeout(transactionId, latencyMs);
                case IssuerOutcome.Unavailable unavailable -> journal.recordIssuerUnavailable(transactionId, latencyMs);
                case IssuerOutcome.Rejected rejected -> recordRejection(transactionId, rejected, latencyMs);
            };
        } catch (IllegalTransitionException | OptimisticLockingFailureException concurrent) {
            // Une requête concurrente (même OTP soumis deux fois) a déjà enregistré la décision : on la renvoie
            log.info("Décision déjà enregistrée par une requête concurrente");
            return journal.get(transactionId);
        }
    }

    private SwitchTransaction recordRejection(UUID transactionId, IssuerOutcome.Rejected rejected, long latencyMs) {
        if (UNKNOWN_CARD.equals(rejected.code())) {
            return journal.recordDecision(transactionId, IssuerDecision.refused(RefusalCode.FRAUDE_SUSPECTEE), latencyMs);
        }
        if (rejected.httpStatus() == 409) {
            // L'émetteur connaît déjà ce transactionId (autre demande, décision déjà prise) : situation ambiguë,
            // le reversal tranchera ; surtout pas de refus sec qui laisserait une provision orpheline
            return journal.recordIssuerTimeout(transactionId, latencyMs);
        }
        log.error("Demande rejetée par l'émetteur ({} {}) : à corriger côté switch", rejected.httpStatus(), rejected.code());
        return journal.recordIssuerUnavailable(transactionId, latencyMs);
    }

    private static Object reasonOf(SwitchTransaction tx) {
        return tx.getRefusalCode() != null ? tx.getRefusalCode() : tx.getPendingReason() != null ? tx.getPendingReason() : "";
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}
