package com.cartati.switching.fault;

import java.time.Instant;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** Panne active vers un émetteur (une au plus par émetteur, remplacée par la suivante). */
@Entity
@Table(name = "fault_modes")
public class FaultMode {

    @Id
    @Column(name = "issuer_id", length = 32)
    private String issuerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FaultType mode;

    @Column(name = "delay_ms")
    private Integer delayMs;

    @Column(name = "activated_at", nullable = false)
    private Instant activatedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "activated_by", length = 64)
    private String activatedBy;

    @Version
    private long version;

    protected FaultMode() {
        // JPA
    }

    public static FaultMode create(String issuerId, FaultType mode, Integer delayMs, Instant activatedAt,
                                   Instant expiresAt, String activatedBy) {
        FaultMode fault = new FaultMode();
        fault.issuerId = Objects.requireNonNull(issuerId, "issuerId");
        fault.replace(mode, delayMs, activatedAt, expiresAt, activatedBy);
        return fault;
    }

    /** Remplace la panne de l'émetteur (contrat : « Remplace la panne active de l'émetteur visé »). */
    public void replace(FaultType mode, Integer delayMs, Instant activatedAt, Instant expiresAt, String activatedBy) {
        if (mode == null || mode == FaultType.NONE) {
            throw new IllegalArgumentException("NONE n'est pas une panne : supprimer la ligne");
        }
        if ((mode == FaultType.SLOW_BANK) != (delayMs != null)) {
            throw new IllegalArgumentException("delayMs présent si et seulement si SLOW_BANK");
        }
        this.mode = mode;
        this.delayMs = delayMs;
        this.activatedAt = Objects.requireNonNull(activatedAt, "activatedAt");
        this.expiresAt = expiresAt;
        this.activatedBy = activatedBy;
    }

    public boolean isActiveAt(Instant now) {
        return expiresAt == null || now.isBefore(expiresAt);
    }

    public String getIssuerId() {
        return issuerId;
    }

    public FaultType getMode() {
        return mode;
    }

    public Integer getDelayMs() {
        return delayMs;
    }

    public Instant getActivatedAt() {
        return activatedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public String getActivatedBy() {
        return activatedBy;
    }
}
