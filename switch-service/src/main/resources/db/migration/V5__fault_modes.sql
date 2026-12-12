-- Mode panne (lot L11) : une panne au plus par émetteur, injectée par l'enseignant (rôle TEACHER). En base et
-- non en mémoire : toutes les répliques du switch appliquent la même panne. « ALL » est développé à
-- l'écriture en une ligne par émetteur configuré. expires_at nul = sans limite ; une ligne expirée est ignorée.
CREATE TABLE fault_modes (
    issuer_id     VARCHAR(32)  PRIMARY KEY,
    mode          VARCHAR(20)  NOT NULL,
    delay_ms      INTEGER,
    activated_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at    TIMESTAMP WITH TIME ZONE,
    activated_by  VARCHAR(64),
    version       BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT ck_fault_modes_mode CHECK (mode IN ('SLOW_BANK', 'BANK_DOWN', 'LOST_RESPONSE', 'DUPLICATE_MESSAGE')),
    CONSTRAINT ck_fault_modes_delay CHECK ((mode = 'SLOW_BANK') = (delay_ms IS NOT NULL)
        AND (delay_ms IS NULL OR delay_ms BETWEEN 0 AND 60000))
);
