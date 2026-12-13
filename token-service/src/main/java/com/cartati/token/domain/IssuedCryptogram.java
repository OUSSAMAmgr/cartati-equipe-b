package com.cartati.token.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Cryptogramme émis pour un paiement : les données signées (token, montant, devise, ATC, horodatage), pas la
 * valeur du cryptogramme, recalculée à la vérification. Consommé une seule fois par une mise à jour
 * conditionnelle (IssuedCryptogramRepository.consume), jamais par lecture puis écriture.
 */
@Entity
@Table(name = "cryptograms")
public class IssuedCryptogram {

    @Id
    private UUID id;

    @Column(name = "token_id", nullable = false, updatable = false)
    private UUID tokenId;

    @Column(name = "atc", nullable = false, updatable = false)
    private long atc;

    @Column(name = "amount", nullable = false, updatable = false)
    private long amount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "used_at", insertable = false, updatable = false)
    private Instant usedAt;

    @Column(name = "transaction_id", insertable = false, updatable = false)
    private UUID transactionId;

    protected IssuedCryptogram() {
        // JPA
    }

    public static IssuedCryptogram issue(UUID tokenId, long atc, long amount, String currency, Instant issuedAt,
                                         Instant expiresAt) {
        if (amount <= 0) {
            throw new IllegalArgumentException("montant en centimes strictement positif");
        }
        IssuedCryptogram c = new IssuedCryptogram();
        c.id = UUID.randomUUID();
        c.tokenId = tokenId;
        c.atc = atc;
        c.amount = amount;
        c.currency = currency;
        c.issuedAt = issuedAt;
        c.expiresAt = expiresAt;
        return c;
    }

    public boolean isExpiredAt(Instant now) {
        return now.isAfter(expiresAt);
    }

    public boolean isUsed() {
        return usedAt != null;
    }

    /** Déjà consommé par ce même paiement : la détokenisation est rejouée à l'identique (idempotence). */
    public boolean isUsedBy(UUID transaction) {
        return usedAt != null && transactionId != null && transactionId.equals(transaction);
    }

    public UUID getId() { return id; }
    public UUID getTokenId() { return tokenId; }
    public long getAtc() { return atc; }
    public long getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public Instant getIssuedAt() { return issuedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getUsedAt() { return usedAt; }
    public UUID getTransactionId() { return transactionId; }
}
