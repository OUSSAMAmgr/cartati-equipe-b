-- Journal du switch : une ligne par transactionId (clé primaire = contrainte d'idempotence). Toute demande
-- y est inscrite EN_ATTENTE AVANT l'appel à l'émetteur ; la décision y est stockée et rejouée telle quelle
-- si la même demande arrive une seconde fois (retry de l'acquéreur, 2 répliques du switch).
-- Jamais de PAN complet, de CVV ni d'OTP : PAN masqué uniquement.
CREATE TABLE transactions (
    transaction_id     UUID         PRIMARY KEY,
    acquirer_id        VARCHAR(32),
    merchant_id        VARCHAR(64)  NOT NULL,
    merchant_name      VARCHAR(120),
    merchant_country   VARCHAR(2),
    channel            VARCHAR(10)  NOT NULL,
    amount             BIGINT       NOT NULL,
    currency           VARCHAR(3)   NOT NULL,
    masked_pan         VARCHAR(19)  NOT NULL,
    issuer_id          VARCHAR(32)  NOT NULL,
    -- Empreinte SHA-256 de la demande (PAN masqué, expiration, montant, canal, commerçant) : même
    -- transactionId avec une autre demande = 409 IDEMPOTENCY_CONFLICT
    request_hash       VARCHAR(64)  NOT NULL,
    status             VARCHAR(20)  NOT NULL,
    refusal_code       VARCHAR(30),
    pending_reason     VARCHAR(30),
    authorization_code VARCHAR(6),
    otp_expires_at     TIMESTAMP WITH TIME ZONE,
    otp_attempts_left  INTEGER,
    captured_amount    BIGINT       NOT NULL DEFAULT 0,
    refunded_amount    BIGINT       NOT NULL DEFAULT 0,
    -- NONE, PENDING (timeout : reversal à envoyer, L10), ACKNOWLEDGED (accusé de l'émetteur)
    reversal_status    VARCHAR(20)  NOT NULL,
    issuer_latency_ms  BIGINT,
    requested_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    responded_at       TIMESTAMP WITH TIME ZONE,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    version            BIGINT       NOT NULL,
    CONSTRAINT ck_transactions_amount CHECK (amount > 0),
    CONSTRAINT ck_transactions_refusal CHECK ((status = 'REFUSEE') = (refusal_code IS NOT NULL))
);
-- Console du switch (L23) et compensation (L14) : par date, par statut, par émetteur
CREATE INDEX ix_transactions_created_at ON transactions (created_at);
CREATE INDEX ix_transactions_status_created_at ON transactions (status, created_at);
CREATE INDEX ix_transactions_issuer_created_at ON transactions (issuer_id, created_at);
