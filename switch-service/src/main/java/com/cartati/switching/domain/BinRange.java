package com.cartati.switching.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Plage de BIN [rangeLow, rangeHigh] (6 chiffres) servie par un émetteur. Alimentée par migration Flyway. */
@Entity
@Table(name = "bin_ranges")
public class BinRange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "range_low", nullable = false)
    private int rangeLow;

    @Column(name = "range_high", nullable = false)
    private int rangeHigh;

    @Column(name = "issuer_id", nullable = false, length = 32)
    private String issuerId;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected BinRange() {
    }

    public static BinRange create(int rangeLow, int rangeHigh, String issuerId, Instant now) {
        if (rangeLow < 0 || rangeHigh > 999_999 || rangeLow > rangeHigh) {
            throw new IllegalArgumentException("plage de BIN invalide");
        }
        BinRange range = new BinRange();
        range.rangeLow = rangeLow;
        range.rangeHigh = rangeHigh;
        range.issuerId = issuerId;
        range.active = true;
        range.createdAt = now;
        return range;
    }

    public boolean contains(int bin) {
        return active && bin >= rangeLow && bin <= rangeHigh;
    }

    public Long getId() { return id; }
    public int getRangeLow() { return rangeLow; }
    public int getRangeHigh() { return rangeHigh; }
    public String getIssuerId() { return issuerId; }
    public boolean isActive() { return active; }
}
