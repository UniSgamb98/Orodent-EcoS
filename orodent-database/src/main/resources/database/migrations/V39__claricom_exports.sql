-- Durable desired operations: XLS replacement is idempotent and can be retried after a crash.
CREATE TABLE TON.CLARICOM_RIGHE (
    codice VARCHAR(180) NOT NULL PRIMARY KEY,
    disco_id BIGINT REFERENCES TON.DISCHI_PRODOTTI(disco_id),
    misura_revisione INTEGER,
    riferimento_ciff VARCHAR(255) NOT NULL,
    marcatura CLOB NOT NULL,
    stato VARCHAR(12) NOT NULL,
    inviato_il TIMESTAMP NOT NULL,
    marcato_il TIMESTAMP,
    operatore VARCHAR(150),
    CONSTRAINT ck_ton_claricom_stato CHECK(stato IN ('INVIA','PRESENTE','RIMUOVI','MARCATO','RITIRA','RITIRATO')),
    CONSTRAINT ck_ton_claricom_disco CHECK((disco_id IS NULL AND misura_revisione IS NULL) OR (disco_id IS NOT NULL AND misura_revisione>0))
);
CREATE INDEX ix_ton_claricom_disco ON TON.CLARICOM_RIGHE(disco_id);
CREATE TABLE TON.CLARICOM_EVENTI (
    evento_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    codice VARCHAR(180) NOT NULL,
    disco_id BIGINT REFERENCES TON.DISCHI_PRODOTTI(disco_id),
    misura_revisione INTEGER,
    azione VARCHAR(12) NOT NULL,
    marcatura CLOB NOT NULL,
    registrato_il TIMESTAMP NOT NULL,
    operatore VARCHAR(150),
    CONSTRAINT ck_ton_claricom_evento CHECK(azione IN ('INVIO','CONFERMA','RITIRO','ADOZIONE'))
);
