-- Cryptogrammes à usage unique (lot L15, CFL-45). ATC (Application Transaction Counter) par token :
-- last_atc = dernier ATC attribué à un cryptogramme, last_accepted_atc = dernier ATC accepté par le switch.
-- Un cryptogramme n'est accepté que si son ATC est strictement supérieur à last_accepted_atc.
ALTER TABLE tokens ADD COLUMN last_atc          BIGINT NOT NULL DEFAULT 0;
ALTER TABLE tokens ADD COLUMN last_accepted_atc BIGINT NOT NULL DEFAULT 0;
ALTER TABLE tokens ADD CONSTRAINT ck_tokens_atc CHECK (last_accepted_atc <= last_atc);

-- La valeur du cryptogramme n'est PAS stockée : elle est recalculée (HMAC à clé secrète) à la vérification à
-- partir des données signées. used_at non nul = consommé ; la consommation est une mise à jour conditionnelle
-- (WHERE used_at IS NULL) : deux détokenisations simultanées → une seule réussit.
CREATE TABLE cryptograms (
    id              UUID        PRIMARY KEY,
    token_id        UUID        NOT NULL REFERENCES tokens (id),
    atc             BIGINT      NOT NULL,
    amount          BIGINT      NOT NULL,
    currency        VARCHAR(3)  NOT NULL,
    issued_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at         TIMESTAMP WITH TIME ZONE,
    -- Paiement qui l'a consommé (rejeu du même transactionId = même réponse)
    transaction_id  UUID,
    CONSTRAINT uk_cryptograms_token_atc UNIQUE (token_id, atc),
    CONSTRAINT ck_cryptograms_amount CHECK (amount > 0),
    CONSTRAINT ck_cryptograms_atc CHECK (atc > 0),
    CONSTRAINT ck_cryptograms_used CHECK ((used_at IS NULL) = (transaction_id IS NULL))
);
