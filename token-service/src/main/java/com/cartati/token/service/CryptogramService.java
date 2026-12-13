package com.cartati.token.service;

import java.time.Clock;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.token.config.TokenProperties;
import com.cartati.token.crypto.CryptogramSigner;
import com.cartati.token.domain.IssuedCryptogram;
import com.cartati.token.domain.PaymentToken;
import com.cartati.token.dto.CryptogramRequest;
import com.cartati.token.dto.CryptogramView;
import com.cartati.token.exception.ForbiddenOperationException;
import com.cartati.token.exception.TokenInactiveException;
import com.cartati.token.exception.TokenNotFoundException;
import com.cartati.token.repository.IssuedCryptogramRepository;
import com.cartati.token.repository.PaymentTokenRepository;

/**
 * Émission d'un cryptogramme à usage unique pour le porteur propriétaire du token : ATC incrémenté sous verrou
 * de la ligne du token (deux demandes simultanées → deux ATC distincts), validité {@code cryptogram-ttl} (60 s).
 */
@Service
public class CryptogramService {

    private static final Logger log = LoggerFactory.getLogger(CryptogramService.class);

    private final PaymentTokenRepository tokens;
    private final IssuedCryptogramRepository cryptograms;
    private final CryptogramSigner signer;
    private final TokenProperties properties;
    private final Clock clock;

    public CryptogramService(PaymentTokenRepository tokens, IssuedCryptogramRepository cryptograms,
                             CryptogramSigner signer, TokenProperties properties, Clock clock) {
        this.tokens = tokens;
        this.cryptograms = cryptograms;
        this.signer = signer;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public CryptogramView generate(String tokenNumber, CryptogramRequest request, Caller caller) {
        PaymentToken token = tokens.lockByToken(tokenNumber).orElseThrow(TokenNotFoundException::new);
        if (!token.isOwnedBy(caller.userId())) {
            throw new ForbiddenOperationException("Token d'un autre porteur");
        }
        if (!token.isActive()) {
            throw new TokenInactiveException();
        }
        Instant issuedAt = clock.instant();
        Instant expiresAt = issuedAt.plus(properties.cryptogramTtl());
        long atc = token.nextAtc(issuedAt);
        String currency = request.currencyOrDefault();
        cryptograms.save(IssuedCryptogram.issue(token.getId(), atc, request.amount(), currency, issuedAt, expiresAt));
        log.info("Cryptogramme émis pour {} : ATC {}, {} centimes, valable jusqu'à {}", token.getMaskedPan(), atc,
                request.amount(), expiresAt);
        return new CryptogramView(token.getToken(), signer.sign(token.getToken(), request.amount(), currency, atc, issuedAt),
                atc, request.amount(), issuedAt, expiresAt);
    }
}
