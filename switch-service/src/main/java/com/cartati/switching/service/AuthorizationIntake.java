package com.cartati.switching.service;

import java.time.Clock;
import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import com.cartati.commons.card.PanMasker;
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

    public Intake open(AuthorizationRequest request) {
        String maskedPan = PanMasker.mask(request.card().pan());
        String requestHash = RequestFingerprint.of(request, maskedPan);

        Optional<SwitchTransaction> existing = journal.find(request.transactionId());
        if (existing.isPresent()) {
            return replay(existing.get(), requestHash);
        }

        String issuerId = binRouter.issuerFor(request.card().pan());
        SwitchTransaction candidate = SwitchTransaction.create(new SwitchTransaction.Request(
                request.transactionId(), request.acquirerId(), request.merchantId(), request.merchantName(),
                request.merchantCountry(), request.channel(), request.amount(), request.currencyOrDefault(),
                maskedPan, request.requestedAt()), issuerId, requestHash, clock.instant());
        try {
            return new Intake(journal.insert(candidate), true);
        } catch (DataIntegrityViolationException race) {
            // Insertion concurrente du même transactionId : l'autre l'a emporté
            SwitchTransaction winner = journal.find(request.transactionId()).orElseThrow(() -> race);
            return replay(winner, requestHash);
        }
    }

    private static Intake replay(SwitchTransaction transaction, String requestHash) {
        if (!transaction.isSameRequest(requestHash)) {
            throw new IdempotencyConflictException();
        }
        return new Intake(transaction, false);
    }
}
