package com.cartati.switching.service;

import java.time.Clock;
import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import com.cartati.commons.card.PanMasker;
import com.cartati.commons.transaction.RefusalCode;
import com.cartati.switching.domain.SwitchTransaction;
import com.cartati.switching.dto.AuthorizationRequest;
import com.cartati.switching.exception.IdempotencyConflictException;

/**
 * Entrée d'une demande dans le journal, idempotente : un transactionId déjà vu n'est JAMAIS renvoyé à l'émetteur.
 * <ol>
 *   <li>Déjà au journal : même demande → entrée existante rejouée ; autre demande → 409 IDEMPOTENCY_CONFLICT.</li>
 *   <li>Sinon : routage BIN (422 BIN_INCONNU, rien n'est journalisé), puis inscription EN_ATTENTE.</li>
 *   <li>Deux répliques (ou deux threads) insèrent en même temps : la clé primaire n'en laisse passer qu'une ;
 *       l'autre relit l'entrée gagnante et la rejoue. Pas de verrou Java (il ne vaudrait que dans une JVM).</li>
 * </ol>
 * Pas de {@code @Transactional} ici : chaque appel au journal est sa propre transaction courte, et l'échec de
 * l'insertion n'emporte pas la relecture.
 */
@Component
public class AuthorizationIntake {

    /** Émetteur d'un paiement WALLET refusé par le token-service : aucun émetteur n'a été choisi ni appelé. */
    public static final String NO_ISSUER = "TOKEN_SERVICE";

    private final BinRouter binRouter;
    private final TransactionJournal journal;
    private final Clock clock;

    public AuthorizationIntake(BinRouter binRouter, TransactionJournal journal, Clock clock) {
        this.binRouter = binRouter;
        this.journal = journal;
        this.clock = clock;
    }

    /** L'entrée du journal et son origine : {@code fresh} = à envoyer à l'émetteur, sinon réponse à rejouer. */
    public record Intake(SwitchTransaction transaction, boolean fresh) {
    }

    /** Demande déjà au journal : sa réponse à rejouer (ou 409 si c'est une autre demande). */
    public Optional<Intake> replayIfKnown(AuthorizationRequest request) {
        return journal.find(request.transactionId()).map(existing -> replay(existing, RequestFingerprint.of(request)));
    }

    /** Demande avec carte (saisie, ou retrouvée par le token-service) : routage BIN puis inscription EN_ATTENTE. */
    public Intake open(AuthorizationRequest request) {
        String maskedPan = PanMasker.mask(request.card().pan());
        String requestHash = RequestFingerprint.of(request);

        Optional<SwitchTransaction> existing = journal.find(request.transactionId());
        if (existing.isPresent()) {
            return replay(existing.get(), requestHash);
        }

        String issuerId = binRouter.issuerFor(request.card().pan());
        return insert(SwitchTransaction.create(journalRequest(request, maskedPan), issuerId, requestHash,
                clock.instant()));
    }

    /**
     * Paiement WALLET refusé avant tout émetteur (cryptogramme rejoué ou invalide, token-service injoignable) :
     * inscrit directement REFUSEE, PAN inconnu (token masqué), émetteur {@link #NO_ISSUER}.
     */
    public Intake openRefused(AuthorizationRequest request, RefusalCode code) {
        String requestHash = RequestFingerprint.of(request);
        Optional<SwitchTransaction> existing = journal.find(request.transactionId());
        if (existing.isPresent()) {
            return replay(existing.get(), requestHash);
        }
        SwitchTransaction refused = SwitchTransaction.create(
                journalRequest(request, PanMasker.mask(request.wallet().token())), NO_ISSUER, requestHash, clock.instant());
        refused.refuseWithoutIssuer(code, null, clock.instant());
        return insert(refused);
    }

    private Intake insert(SwitchTransaction candidate) {
        try {
            return new Intake(journal.insert(candidate), true);
        } catch (DataIntegrityViolationException race) {
            // Insertion concurrente du même transactionId : l'autre l'a emporté
            SwitchTransaction winner = journal.find(candidate.getTransactionId()).orElseThrow(() -> race);
            return replay(winner, candidate.getRequestHash());
        }
    }

    private static SwitchTransaction.Request journalRequest(AuthorizationRequest request, String maskedPan) {
        return new SwitchTransaction.Request(request.transactionId(), request.acquirerId(), request.merchantId(),
                request.merchantName(), request.merchantCountry(), request.channel(), request.amount(),
                request.currencyOrDefault(), maskedPan, request.requestedAt());
    }

    private static Intake replay(SwitchTransaction transaction, String requestHash) {
        if (!transaction.isSameRequest(requestHash)) {
            throw new IdempotencyConflictException();
        }
        return new Intake(transaction, false);
    }
}
