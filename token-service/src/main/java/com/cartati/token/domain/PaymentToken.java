package com.cartati.token.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Entrée du vault : token ↔ PAN chiffré, pour une carte sur un téléphone. Le PAN n'est jamais en clair dans
 * l'entité (chiffré par PanCipher avant {@link #create}). Pas de setters : les transitions sont des méthodes.
 */
@Entity
@Table(name = "tokens")
public class PaymentToken {

    @Id
    private UUID id;

    @Column(name = "token", nullable = false, unique = true, updatable = false, length = 16)
    private String token;

    @Column(name = "card_id", nullable = false, updatable = false)
    private UUID cardId;

    @Column(name = "cardholder_id", nullable = false, updatable = false)
    private UUID cardholderId;

    @Column(name = "user_id", updatable = false)
    private UUID userId;

    @Column(name = "device_id", nullable = false, updatable = false, length = 128)
    private String deviceId;

    @Column(name = "pan_ciphertext", nullable = false, updatable = false)
    private byte[] panCiphertext;

    @Column(name = "pan_hash", nullable = false, updatable = false, length = 64)
    private String panHash;

    @Column(name = "masked_pan", nullable = false, updatable = false, length = 19)
    private String maskedPan;

    @Column(name = "expiry_month", nullable = false, updatable = false)
    private int expiryMonth;

    @Column(name = "expiry_year", nullable = false, updatable = false)
    private int expiryYear;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private TokenStatus status;

    /** Dernier ATC attribué à un cryptogramme (strictement croissant). */
    @Column(name = "last_atc", nullable = false)
    private long lastAtc;

    /** Dernier ATC accepté par le switch : un cryptogramme d'ATC inférieur ou égal est un rejeu. */
    @Column(name = "last_accepted_atc", nullable = false)
    private long lastAcceptedAtc;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "suspended_at")
    private Instant suspendedAt;

    @Version
    private long version;

    protected PaymentToken() {
        // JPA
    }

    /** Carte à enregistrer, PAN déjà chiffré ({@code panCiphertext}) et masqué. */
    public record Card(UUID cardId, UUID cardholderId, UUID userId, String deviceId, byte[] panCiphertext,
                       String panHash, String maskedPan, int expiryMonth, int expiryYear) {
    }

    public static PaymentToken create(String token, Card card, Instant now) {
        PaymentToken t = new PaymentToken();
        t.id = UUID.randomUUID();
        t.token = token;
        t.cardId = card.cardId();
        t.cardholderId = card.cardholderId();
        t.userId = card.userId();
        t.deviceId = card.deviceId();
        t.panCiphertext = card.panCiphertext().clone();
        t.panHash = card.panHash();
        t.maskedPan = card.maskedPan();
        t.expiryMonth = card.expiryMonth();
        t.expiryYear = card.expiryYear();
        t.status = TokenStatus.ACTIVE;
        t.createdAt = now;
        t.updatedAt = now;
        return t;
    }

    /** Retrait du portefeuille ou téléphone perdu ; idempotent (déjà suspendu : rien ne change). */
    public boolean suspend(Instant now) {
        if (status == TokenStatus.SUSPENDED) {
            return false;
        }
        status = TokenStatus.SUSPENDED;
        suspendedAt = now;
        updatedAt = now;
        return true;
    }

    /**
     * ATC du prochain cryptogramme. Appelée sous verrou de la ligne (PaymentTokenRepository.lockByToken) : deux
     * demandes simultanées obtiennent deux ATC distincts.
     */
    public long nextAtc(Instant now) {
        if (!isActive()) {
            throw new IllegalStateException("token suspendu");
        }
        lastAtc++;
        updatedAt = now;
        return lastAtc;
    }

    public boolean isActive() {
        return status == TokenStatus.ACTIVE;
    }

    /** Vrai si l'utilisateur {@code userId} (claim sub) est le porteur de ce token. */
    public boolean isOwnedBy(UUID user) {
        return userId != null && userId.equals(user);
    }

    public UUID getId() { return id; }
    public String getToken() { return token; }
    public UUID getCardId() { return cardId; }
    public UUID getCardholderId() { return cardholderId; }
    public Optional<UUID> getUserId() { return Optional.ofNullable(userId); }
    public String getDeviceId() { return deviceId; }
    public byte[] getPanCiphertext() { return panCiphertext.clone(); }
    public String getPanHash() { return panHash; }
    public String getMaskedPan() { return maskedPan; }
    public int getExpiryMonth() { return expiryMonth; }
    public int getExpiryYear() { return expiryYear; }
    public TokenStatus getStatus() { return status; }
    public long getLastAtc() { return lastAtc; }
    public long getLastAcceptedAtc() { return lastAcceptedAtc; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getSuspendedAt() { return suspendedAt; }

    @Override
    public String toString() {
        // Ni le PAN chiffré ni le token complet dans les logs
        return "PaymentToken[id=" + id + ", card=" + cardId + ", " + maskedPan + ", " + status + "]";
    }
}
