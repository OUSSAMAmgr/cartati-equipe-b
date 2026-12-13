package com.cartati.token.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.cartati.token.domain.IssuedCryptogram;

public interface IssuedCryptogramRepository extends JpaRepository<IssuedCryptogram, UUID> {

    Optional<IssuedCryptogram> findByTokenIdAndAtc(UUID tokenId, long atc);

    /**
     * Consommation atomique : une seule détokenisation peut passer {@code used_at} de NULL à une date. La seconde
     * (même concurrente) attend le verrou de la ligne, relit la condition et modifie 0 ligne : rejeu.
     */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE IssuedCryptogram c SET c.usedAt = :now, c.transactionId = :transactionId "
            + "WHERE c.id = :id AND c.usedAt IS NULL")
    int consume(@Param("id") UUID id, @Param("transactionId") UUID transactionId, @Param("now") Instant now);
}
