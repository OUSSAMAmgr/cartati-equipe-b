-- Remboursements relayés (lot L13) : un par refundId (clé primaire), inscrit à la confirmation de l'émetteur.
-- Sert au journal (cumul remboursé) et à la compensation du soir (L14). L'émetteur fait foi sur les montants.
CREATE TABLE refunds (
    refund_id       UUID         PRIMARY KEY,
    transaction_id  UUID         NOT NULL REFERENCES transactions (transaction_id),
    amount          BIGINT       NOT NULL,
    refunded_total  BIGINT       NOT NULL,
    status_after    VARCHAR(20)  NOT NULL,
    refunded_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_refunds_amount CHECK (amount > 0 AND refunded_total >= amount)
);
CREATE INDEX ix_refunds_transaction ON refunds (transaction_id);
CREATE INDEX ix_refunds_created_at ON refunds (created_at);
