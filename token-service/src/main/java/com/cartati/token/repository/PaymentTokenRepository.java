package com.cartati.token.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cartati.token.domain.PaymentToken;
import com.cartati.token.domain.TokenStatus;

public interface PaymentTokenRepository extends JpaRepository<PaymentToken, UUID> {

    Optional<PaymentToken> findByToken(String token);

    /** Au plus un token actif par (carte, téléphone) : index unique partiel uk_tokens_active_card_device. */
    Optional<PaymentToken> findByCardIdAndDeviceIdAndStatus(UUID cardId, String deviceId, TokenStatus status);

    List<PaymentToken> findByUserIdOrderByCreatedAtDesc(UUID userId);

    List<PaymentToken> findByCardIdOrderByCreatedAtDesc(UUID cardId);

    List<PaymentToken> findAllByOrderByCreatedAtDesc();
}
