-- Token vault : un token (numéro de substitution à 16 chiffres) par carte et par téléphone. Le PAN n'y est
-- que chiffré (AES-256-GCM) ; pan_hash (HMAC-SHA256 à clé) permet de retrouver les tokens d'une carte sans
-- déchiffrer ; masked_pan est le seul affichage possible. Jamais de CVV.
CREATE TABLE tokens (
    id                UUID         PRIMARY KEY,
    token             VARCHAR(16)  NOT NULL,
    card_id           UUID         NOT NULL,
    cardholder_id     UUID         NOT NULL,
    -- Compte utilisateur du porteur (claim sub du JWT CLIENT) : propriétaire du token côté app
    user_id           UUID,
    device_id         VARCHAR(128) NOT NULL,
    pan_ciphertext    BYTEA        NOT NULL,
    pan_hash          VARCHAR(64)  NOT NULL,
    masked_pan        VARCHAR(19)  NOT NULL,
    expiry_month      INTEGER      NOT NULL,
    expiry_year       INTEGER      NOT NULL,
    -- ACTIVE, SUSPENDED (téléphone perdu, retrait du portefeuille : définitif)
    status            VARCHAR(12)  NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    suspended_at      TIMESTAMP WITH TIME ZONE,
    version           BIGINT       NOT NULL,
    CONSTRAINT uk_tokens_token UNIQUE (token),
    CONSTRAINT ck_tokens_status CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    CONSTRAINT ck_tokens_expiry CHECK (expiry_month BETWEEN 1 AND 12)
);
-- Provisioning idempotent : au plus un token ACTIF par (carte, téléphone) ; deux demandes simultanées
-- → une seule insertion, l'autre relit le token gagnant
CREATE UNIQUE INDEX uk_tokens_active_card_device ON tokens (card_id, device_id) WHERE status = 'ACTIVE';
CREATE INDEX ix_tokens_user ON tokens (user_id);
CREATE INDEX ix_tokens_card ON tokens (card_id);
CREATE INDEX ix_tokens_pan_hash ON tokens (pan_hash);
