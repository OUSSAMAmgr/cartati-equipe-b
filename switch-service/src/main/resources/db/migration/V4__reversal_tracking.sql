-- Suivi du reversal (lot L10) : envoyé dans la transaction du timeout (outbox), republié faute d'accusé de
-- l'émetteur après cartati.switch.reversal.retry-after. reversal_attempts : nombre d'envois.
ALTER TABLE transactions ADD COLUMN reversal_attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE transactions ADD COLUMN reversal_requested_at TIMESTAMP WITH TIME ZONE;
-- Reprise des reversals sans accusé : peu de lignes concernées, index partiel
CREATE INDEX ix_transactions_reversal_pending ON transactions (reversal_requested_at) WHERE reversal_status = 'PENDING';
