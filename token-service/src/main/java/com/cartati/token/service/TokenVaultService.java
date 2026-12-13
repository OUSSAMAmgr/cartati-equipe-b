package com.cartati.token.service;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.commons.card.PanMasker;
import com.cartati.token.config.TokenProperties;
import com.cartati.token.crypto.PanCipher;
import com.cartati.token.crypto.PanDigest;
import com.cartati.token.crypto.TokenNumberGenerator;
import com.cartati.token.domain.PaymentToken;
import com.cartati.token.domain.TokenStatus;
import com.cartati.token.dto.ProvisioningRequest;
import com.cartati.token.dto.TokenView;
import com.cartati.token.exception.ForbiddenOperationException;
import com.cartati.token.exception.TokenNotFoundException;
import com.cartati.token.repository.PaymentTokenRepository;

/**
 * Cycle de vie des tokens : provisioning (par l'émetteur, seul à connaître le PAN), liste, suppression.
 * <p>
 * Provisioning idempotent sur (carte, téléphone) sans verrou Java : l'index unique partiel
 * {@code uk_tokens_active_card_device} ne laisse passer qu'une insertion ; la demande perdante relit le token
 * gagnant. C'est pourquoi {@link #provision} n'est pas {@code @Transactional} : chaque {@code saveAndFlush}
 * est sa propre transaction, et son échec n'emporte pas la relecture.
 */
@Service
@Transactional(readOnly = true)
public class TokenVaultService {

    /** Tirages au plus en cas de collision de numéro de token (10^9 numéros possibles : quasi impossible). */
    private static final int MAX_ATTEMPTS = 3;
    private static final Logger log = LoggerFactory.getLogger(TokenVaultService.class);

    private final PaymentTokenRepository tokens;
    private final PanCipher cipher;
    private final PanDigest digest;
    private final TokenNumberGenerator numbers;
    private final TokenProperties properties;
    private final Clock clock;

    public TokenVaultService(PaymentTokenRepository tokens, PanCipher cipher, PanDigest digest,
                             TokenNumberGenerator numbers, TokenProperties properties, Clock clock) {
        this.tokens = tokens;
        this.cipher = cipher;
        this.digest = digest;
        this.numbers = numbers;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public TokenView provision(ProvisioningRequest request, Caller caller) {
        caller.requireServiceAmong(properties.provisioningClients());
        Optional<PaymentToken> existing = activeToken(request);
        if (existing.isPresent()) {
            log.info("Carte {} déjà dans le portefeuille de ce téléphone : token existant renvoyé", request.cardId());
            return TokenMapper.toView(existing.get());
        }
        String pan = request.card().pan();
        PaymentToken.Card card = new PaymentToken.Card(request.cardId(), request.cardholderId(), request.userId(),
                request.deviceId(), cipher.encrypt(pan), digest.of(pan), PanMasker.mask(pan),
                request.card().expiryMonth(), request.card().expiryYear());
        for (int attempt = 1; ; attempt++) {
            try {
                PaymentToken saved = tokens.saveAndFlush(PaymentToken.create(numbers.next(), card, clock.instant()));
                log.info("Token créé pour la carte {} ({})", request.cardId(), saved.getMaskedPan());
                return TokenMapper.toView(saved);
            } catch (DataIntegrityViolationException conflict) {
                // Provisioning concurrent de la même carte sur le même téléphone : l'autre l'a emporté
                Optional<PaymentToken> winner = activeToken(request);
                if (winner.isPresent()) {
                    return TokenMapper.toView(winner.get());
                }
                // Sinon : numéro de token déjà attribué, on en tire un autre
                if (attempt >= MAX_ATTEMPTS) {
                    throw conflict;
                }
            }
        }
    }

    /** Porteur : ses tokens (userId = son sub) ; émetteur, ADMIN, AGENT : tous, filtrés par carte. */
    public List<TokenView> list(UUID cardId, Caller caller) {
        List<PaymentToken> found;
        if (caller.isCardholder()) {
            found = tokens.findByUserIdOrderByCreatedAtDesc(caller.userId()).stream()
                    .filter(t -> cardId == null || cardId.equals(t.getCardId()))
                    .toList();
        } else if (caller.principal().isService() && !caller.isServiceAmong(properties.provisioningClients())) {
            throw new ForbiddenOperationException("Service non autorisé pour cette opération");
        } else {
            found = cardId == null ? tokens.findAllByOrderByCreatedAtDesc() : tokens.findByCardIdOrderByCreatedAtDesc(cardId);
        }
        return found.stream().map(TokenMapper::toView).toList();
    }

    /** Suppression (téléphone perdu, retrait) : le porteur propriétaire ou l'émetteur. Idempotente. */
    @Transactional
    public void suspend(String token, Caller caller) {
        PaymentToken found = tokens.findByToken(token).orElseThrow(TokenNotFoundException::new);
        if (caller.isCardholder()) {
            if (!found.isOwnedBy(caller.userId())) {
                throw new ForbiddenOperationException("Token d'un autre porteur");
            }
        } else {
            caller.requireServiceAmong(properties.provisioningClients());
        }
        if (found.suspend(clock.instant())) {
            log.info("Token de la carte {} ({}) suspendu", found.getCardId(), found.getMaskedPan());
        }
    }

    private Optional<PaymentToken> activeToken(ProvisioningRequest request) {
        return tokens.findByCardIdAndDeviceIdAndStatus(request.cardId(), request.deviceId(), TokenStatus.ACTIVE);
    }
}
