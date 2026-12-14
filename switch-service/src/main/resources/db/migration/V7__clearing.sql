-- Compensation du soir (lot L14). Un fichier par émetteur et par journée de compensation, regénérable
-- (sequence + 1). Les montants qui circulent sont les captures et les remboursements, horodatés par l'émetteur
-- (qui fait foi) : l'émetteur rapproche donc le fichier de ses propres opérations sur les mêmes instants.

-- Date de la capture donnée par l'émetteur (CaptureResponse.capturedAt). Lignes déjà capturées : date de
-- dernière modification, la meilleure approximation disponible.
ALTER TABLE transactions ADD COLUMN captured_at TIMESTAMP WITH TIME ZONE;
UPDATE transactions SET captured_at = updated_at WHERE status IN ('CAPTUREE', 'REMBOURSEE');
ALTER TABLE transactions ADD CONSTRAINT ck_transactions_capture_state
    CHECK ((status IN ('CAPTUREE', 'REMBOURSEE')) = (captured_at IS NOT NULL));
CREATE INDEX ix_transactions_issuer_captured_at ON transactions (issuer_id, captured_at) WHERE captured_at IS NOT NULL;
CREATE INDEX ix_refunds_refunded_at ON refunds (refunded_at);

-- Fichiers produits. GENERATING pendant le job, READY une fois le contenu écrit et l'événement
-- clearing.file.ready mis dans l'outbox (même transaction), FAILED si le job échoue.
CREATE TABLE clearing_files (
    id              UUID         PRIMARY KEY,
    issuer_id       VARCHAR(32)  NOT NULL,
    business_date   DATE         NOT NULL,
    sequence        INTEGER      NOT NULL,
    trigger_type    VARCHAR(10)  NOT NULL,
    status          VARCHAR(12)  NOT NULL,
    period_start    TIMESTAMP WITH TIME ZONE NOT NULL,
    period_end      TIMESTAMP WITH TIME ZONE NOT NULL,
    line_count      INTEGER      NOT NULL DEFAULT 0,
    capture_count   INTEGER      NOT NULL DEFAULT 0,
    capture_total   BIGINT       NOT NULL DEFAULT 0,
    refund_count    INTEGER      NOT NULL DEFAULT 0,
    refund_total    BIGINT       NOT NULL DEFAULT 0,
    net_amount      BIGINT       NOT NULL DEFAULT 0,
    checksum        VARCHAR(64),
    content         TEXT,
    error           VARCHAR(500),
    generated_at    TIMESTAMP WITH TIME ZONE,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    version         BIGINT       NOT NULL,
    CONSTRAINT uk_clearing_files_sequence UNIQUE (issuer_id, business_date, sequence),
    CONSTRAINT ck_clearing_files_period CHECK (period_start < period_end),
    CONSTRAINT ck_clearing_files_ready CHECK ((status = 'READY') = (content IS NOT NULL AND checksum IS NOT NULL))
);
-- Batch planifié lancé par chaque réplique du switch : un seul fichier SCHEDULED par émetteur et par journée
CREATE UNIQUE INDEX uk_clearing_files_scheduled ON clearing_files (issuer_id, business_date) WHERE trigger_type = 'SCHEDULED';

-- Lignes extraites par l'étape « chunk » du job (lecture du journal → écriture ici), puis mises en forme CSV.
CREATE TABLE clearing_file_lines (
    file_id             UUID         NOT NULL REFERENCES clearing_files (id),
    line_no             INTEGER      NOT NULL,
    line_type           VARCHAR(10)  NOT NULL,
    transaction_id      UUID         NOT NULL,
    refund_id           UUID,
    acquirer_id         VARCHAR(32),
    merchant_id         VARCHAR(64)  NOT NULL,
    masked_pan          VARCHAR(19)  NOT NULL,
    amount              BIGINT       NOT NULL,
    currency            VARCHAR(3)   NOT NULL,
    occurred_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    authorization_code  VARCHAR(6),
    PRIMARY KEY (file_id, line_no),
    CONSTRAINT ck_clearing_file_lines_amount CHECK (amount > 0),
    CONSTRAINT ck_clearing_file_lines_refund CHECK ((line_type = 'REFUND') = (refund_id IS NOT NULL))
);
