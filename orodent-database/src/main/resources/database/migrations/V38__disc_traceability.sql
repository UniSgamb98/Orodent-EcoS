ALTER TABLE TON.DISCHI_PRODOTTI ALTER COLUMN articolo_codice SET DATA TYPE VARCHAR(80);
-- Known article states come from the frozen production row, never today's catalogue.
ALTER TABLE TON.DISCHI_PRODOTTI ADD COLUMN articolo_stato_id BIGINT REFERENCES TON.ARTICOLO_STATI(articolo_stato_id);
UPDATE TON.DISCHI_PRODOTTI SET articolo_stato_id=(
    SELECT s.articolo_stato_id FROM TON.PIANO_PRODOTTO_RIGHE r JOIN TON.ARTICOLO_STATI s
    ON s.articolo_id=r.articolo_id AND s.numero_revisione=r.articolo_revisione
    WHERE r.piano_id=TON.DISCHI_PRODOTTI.piano_id AND r.numero_riga=TON.DISCHI_PRODOTTI.numero_riga
    AND r.articolo_id=TON.DISCHI_PRODOTTI.articolo_id
);
UPDATE TON.DISCHI_PRODOTTI SET articolo_stato_id=(
    SELECT s.articolo_stato_id FROM TON.CONFIGURAZIONI_ARTICOLO r JOIN TON.ARTICOLO_STATI s
    ON s.articolo_id=r.articolo_id AND s.numero_revisione=r.articolo_revisione
    WHERE r.configurazione_id=TON.DISCHI_PRODOTTI.specifica_articolo_id AND r.articolo_id=TON.DISCHI_PRODOTTI.articolo_id
) WHERE articolo_stato_id IS NULL AND specifica_articolo_id IS NOT NULL;
CREATE TABLE TON.LOTTO_ARTICOLI (
    lotto_articolo_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    articolo_codice VARCHAR(80) NOT NULL,
    lotto_codice VARCHAR(80) NOT NULL,
    dati_comuni CLOB NOT NULL,
    omogeneo BOOLEAN NOT NULL DEFAULT TRUE,
    creato_il TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_ton_lotto_articolo UNIQUE(articolo_codice,lotto_codice)
);
CREATE TABLE TON.ARTICOLO_LOTTO_DISCHI (
    disco_id BIGINT NOT NULL PRIMARY KEY REFERENCES TON.DISCHI_PRODOTTI(disco_id),
    lotto_articolo_id BIGINT NOT NULL REFERENCES TON.LOTTO_ARTICOLI(lotto_articolo_id),
    numero_disco INTEGER,
    origine VARCHAR(20) NOT NULL,
    assegnato_il TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_ton_numero_disco UNIQUE(lotto_articolo_id,numero_disco),
    CONSTRAINT ck_ton_numero_disco CHECK(numero_disco IS NULL OR numero_disco>0),
    CONSTRAINT ck_ton_numero_origine CHECK((origine='MIGRAZIONE' AND numero_disco IS NULL) OR (origine='ASSEGNAZIONE' AND numero_disco IS NOT NULL))
);
CREATE TABLE TON.DISCO_ELABORAZIONI (
    disco_id BIGINT NOT NULL,
    misura_revisione INTEGER NOT NULL,
    marcatura_versione_id BIGINT REFERENCES TON.MARCATURA_VERSIONI(marcatura_versione_id),
    calcolo_versione_id BIGINT REFERENCES TON.REGOLA_CUBATURA_VERSIONI(calcolo_versione_id),
    mappatura VARCHAR(1000) NOT NULL,
    ingressi CLOB,
    risultati CLOB,
    marcatura CLOB,
    stato VARCHAR(20) NOT NULL,
    errore VARCHAR(1000),
    creato_il TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_ton_disco_elaborazioni PRIMARY KEY(disco_id,misura_revisione),
    CONSTRAINT fk_ton_elaborazione_misura FOREIGN KEY(disco_id,misura_revisione) REFERENCES TON.DISCO_MISURE_REVISIONI(disco_id,numero_revisione),
    CONSTRAINT ck_ton_elaborazione_stato CHECK(stato IN ('COMPLETA','PARZIALE','ERRORE'))
);
