-- Table de routage : plage de BIN (6 premiers chiffres du PAN) → émetteur. Lue à chaque autorisation,
-- rarement modifiée : mise en cache dans Redis (cache « bin-routes », BinRangeLookup).
-- Plusieurs plages peuvent se chevaucher : la plus étroite l'emporte (un BIN précis prime sur une plage large).
CREATE TABLE bin_ranges (
    id          BIGSERIAL    PRIMARY KEY,
    range_low   INTEGER      NOT NULL,
    range_high  INTEGER      NOT NULL,
    issuer_id   VARCHAR(32)  NOT NULL,
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT ck_bin_ranges_bounds CHECK (range_low BETWEEN 0 AND 999999
        AND range_high BETWEEN 0 AND 999999 AND range_low <= range_high)
);
CREATE INDEX ix_bin_ranges_active ON bin_ranges (range_low, range_high) WHERE active;

-- Banque émettrice de l'équipe C (issuer-service, ISSUER_BIN=453210)
INSERT INTO bin_ranges (range_low, range_high, issuer_id) VALUES (453210, 453210, 'BANK_C');
