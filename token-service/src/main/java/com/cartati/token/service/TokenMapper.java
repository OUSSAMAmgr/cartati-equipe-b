package com.cartati.token.service;

import com.cartati.token.domain.PaymentToken;
import com.cartati.token.dto.TokenView;

/** Entité → vue publique (jamais le PAN). */
final class TokenMapper {

    private TokenMapper() {
    }

    static TokenView toView(PaymentToken token) {
        return new TokenView(token.getToken(), token.getCardId(), token.getDeviceId(), token.getMaskedPan(),
                token.getStatus(), token.getLastAtc(), token.getCreatedAt());
    }
}
