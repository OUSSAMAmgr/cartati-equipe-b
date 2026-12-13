package com.cartati.token.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.cartati.token.domain.PaymentToken;
import com.cartati.token.domain.TokenStatus;

public interface PaymentTokenRepository extends JpaRepository<PaymentToken, UUID> {

    Optional<PaymentToken> findByToken(String token);

    /** Lecture avec verrou de la ligne (SELECT ... FOR UPDATE) : attribution de l'ATC sans doublon. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM PaymentToken t WHERE t.token = :token")
    Optional<PaymentToken> lockByToken(@Param("token") String token);

    /**
     * Anti-rejeu par ATC, atomique : accepte {@code atc} seulement s'il dépasse le dernier ATC accepté.
     * 0 ligne modifiée = un cryptogramme plus récent a déjà servi (rejeu d'un ancien QR).
     */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE PaymentToken t SET t.lastAcceptedAtc = :atc WHERE t.id = :id AND t.lastAcceptedAtc < :atc")
    int acceptAtc(@Param("id") UUID id, @Param("atc") long atc);

    /** Au plus un token actif par (carte, téléphone) : index unique partiel uk_tokens_active_card_device. */
    Optional<PaymentToken> findByCardIdAndDeviceIdAndStatus(UUID cardId, String deviceId, TokenStatus status);

    List<PaymentToken> findByUserIdOrderByCreatedAtDesc(UUID userId);

    List<PaymentToken> findByCardIdOrderByCreatedAtDesc(UUID cardId);

    List<PaymentToken> findAllByOrderByCreatedAtDesc();
}
