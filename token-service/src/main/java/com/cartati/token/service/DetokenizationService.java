package com.cartati.token.service;

import java.time.Instant;
import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.token.config.TokenProperties;
import com.cartati.token.crypto.CryptogramSigner;
import com.cartati.token.crypto.PanCipher;
import com.cartati.token.domain.IssuedCryptogram;
import com.cartati.token.domain.PaymentToken;
import com.cartati.token.dto.CardData;
import com.cartati.token.dto.DetokenizeRequest;
import com.cartati.token.dto.DetokenizeResponse;
import com.cartati.token.exception.CryptogramRejectedException;
import com.cartati.token.exception.TokenNotFoundException;
import com.cartati.token.repository.IssuedCryptogramRepository;
import com.cartati.token.repository.PaymentTokenRepository;

/**
 * Anti-rejeu, appelé par le switch AVANT l'émetteur. Contrôles dans l'ordre du contrat :
 * <ol>
 *   <li>token connu (404 TOKEN_INCONNU) et actif (TOKEN_INACTIF) ;</li>
 *   <li>cryptogramme valide pour ce token, cet ATC et CE montant : HMAC recalculé (CRYPTOGRAMME_INVALIDE) ;</li>
 *   <li>non expiré, 60 s (CRYPTOGRAMME_EXPIRE) ;</li>
 *   <li>jamais utilisé : consommation atomique {@code UPDATE ... WHERE used_at IS NULL} (CRYPTOGRAMME_REJOUE) ;</li>
 *   <li>ATC strictement supérieur au dernier ATC accepté : {@code UPDATE ... WHERE last_accepted_atc < :atc}
 *       (CRYPTOGRAMME_REJOUE : un QR plus ancien qu'un QR déjà payé).</li>
 * </ol>
 * Les deux mises à jour conditionnelles sont dans la même transaction : un échec de la seconde annule la
 * première (le vieux cryptogramme reste inutilisable de toute façon). Même transactionId déjà servi : même réponse.
 */
@Service
public class DetokenizationService {

    private static final Logger log = LoggerFactory.getLogger(DetokenizationService.class);

    private final PaymentTokenRepository tokens;
    private final IssuedCryptogramRepository cryptograms;
    private final CryptogramSigner signer;
    private final PanCipher cipher;
    private final TokenProperties properties;
    private final Clock clock;

    public DetokenizationService(PaymentTokenRepository tokens, IssuedCryptogramRepository cryptograms,
                                 CryptogramSigner signer, PanCipher cipher, TokenProperties properties, Clock clock) {
        this.tokens = tokens;
        this.cryptograms = cryptograms;
        this.signer = signer;
        this.cipher = cipher;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public DetokenizeResponse detokenize(DetokenizeRequest request, Caller caller) {
        caller.requireServiceAmong(properties.detokenizeClients());
        PaymentToken token = tokens.findByToken(request.token()).orElseThrow(TokenNotFoundException::new);
        if (!token.isActive()) {
            throw refused(token, request, CryptogramRejectedException.TOKEN_INACTIF, "Token suspendu");
        }
        IssuedCryptogram cryptogram = cryptograms.findByTokenIdAndAtc(token.getId(), request.atc())
                .filter(c -> signer.matches(request.cryptogram(), token.getToken(), request.amount(), c.getCurrency(),
                        c.getAtc(), c.getIssuedAt()))
                .filter(c -> c.getAmount() == request.amount())
                .orElseThrow(() -> refused(token, request, CryptogramRejectedException.INVALIDE,
                        "Cryptogramme invalide pour ce token, cet ATC et ce montant"));
        if (cryptogram.isUsedBy(request.transactionId())) {
            log.info("Détokenisation rejouée pour le même paiement ({}, ATC {})", token.getMaskedPan(), request.atc());
            return response(request, token);
        }
        Instant now = clock.instant();
        if (cryptogram.isExpiredAt(now)) {
            throw refused(token, request, CryptogramRejectedException.EXPIRE, "Cryptogramme expiré");
        }
        if (cryptogram.isUsed() || cryptograms.consume(cryptogram.getId(), request.transactionId(), now) == 0) {
            throw refused(token, request, CryptogramRejectedException.REJOUE, "Cryptogramme déjà utilisé");
        }
        if (tokens.acceptAtc(token.getId(), request.atc()) == 0) {
            throw refused(token, request, CryptogramRejectedException.REJOUE,
                    "ATC non croissant : un cryptogramme plus récent a déjà été utilisé");
        }
        log.info("Cryptogramme accepté et consommé ({}, ATC {})", token.getMaskedPan(), request.atc());
        return response(request, token);
    }

    private DetokenizeResponse response(DetokenizeRequest request, PaymentToken token) {
        CardData card = new CardData(cipher.decrypt(token.getPanCiphertext()), token.getExpiryMonth(),
                token.getExpiryYear(), null);
        return new DetokenizeResponse(request.transactionId(), token.getCardId(), card);
    }

    private static CryptogramRejectedException refused(PaymentToken token, DetokenizeRequest request, String code,
                                                       String message) {
        log.warn("Détokenisation refusée ({}) : {} ATC {}", code, token.getMaskedPan(), request.atc());
        return new CryptogramRejectedException(code, message);
    }
}
