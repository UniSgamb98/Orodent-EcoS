-- Functional revision numbers are distinct from optimistic-lock counters.
ALTER TABLE TON.MODELLI_MARCATURA ADD COLUMN nome VARCHAR(150) NOT NULL DEFAULT '';
UPDATE TON.MODELLI_MARCATURA SET nome=(SELECT v.nome FROM TON.MARCATURA_VERSIONI v WHERE v.modello_id=TON.MODELLI_MARCATURA.modello_id AND NOT EXISTS(SELECT 1 FROM TON.MARCATURA_VERSIONI n WHERE n.modello_id=v.modello_id AND (n.numero_versione>v.numero_versione OR (n.numero_versione=v.numero_versione AND n.numero_revisione>v.numero_revisione)))) WHERE EXISTS(SELECT 1 FROM TON.MARCATURA_VERSIONI v WHERE v.modello_id=TON.MODELLI_MARCATURA.modello_id);
ALTER TABLE TON.PROGRAMMI_FAMIGLIE ADD COLUMN nome VARCHAR(200) NOT NULL DEFAULT '';
INSERT INTO TON.PROGRAMMI_FAMIGLIE(codice) SELECT DISTINCT p.codice FROM TON.PROGRAMMI_COTTURA p WHERE p.famiglia_id IS NULL AND NOT EXISTS(SELECT 1 FROM TON.PROGRAMMI_FAMIGLIE f WHERE f.codice=p.codice);
UPDATE TON.PROGRAMMI_COTTURA SET famiglia_id=(SELECT f.famiglia_id FROM TON.PROGRAMMI_FAMIGLIE f WHERE f.codice=TON.PROGRAMMI_COTTURA.codice) WHERE famiglia_id IS NULL;
UPDATE TON.PROGRAMMI_FAMIGLIE SET nome=(SELECT v.nome FROM TON.PROGRAMMI_COTTURA v WHERE v.famiglia_id=TON.PROGRAMMI_FAMIGLIE.famiglia_id AND NOT EXISTS(SELECT 1 FROM TON.PROGRAMMI_COTTURA n WHERE n.famiglia_id=v.famiglia_id AND (n.numero_versione>v.numero_versione OR (n.numero_versione=v.numero_versione AND n.numero_revisione>v.numero_revisione)))) WHERE EXISTS(SELECT 1 FROM TON.PROGRAMMI_COTTURA v WHERE v.famiglia_id=TON.PROGRAMMI_FAMIGLIE.famiglia_id);
ALTER TABLE TON.COMPOSIZIONI ADD COLUMN numero_revisione INTEGER NOT NULL DEFAULT 1;
ALTER TABLE TON.COMPOSIZIONI DROP CONSTRAINT uq_ton_comp_versione;
ALTER TABLE TON.COMPOSIZIONI ADD CONSTRAINT uq_ton_comp_versione UNIQUE(prodotto_id,numero_versione,numero_revisione);
ALTER TABLE TON.COMPOSIZIONI ADD CONSTRAINT ck_ton_comp_rev_tecnica CHECK(numero_revisione>0);
ALTER TABLE TON.MODELLI_DISCO ADD COLUMN numero_revisione INTEGER NOT NULL DEFAULT 1;
ALTER TABLE TON.MODELLI_DISCO DROP CONSTRAINT uq_ton_md_versione;
ALTER TABLE TON.MODELLI_DISCO ADD CONSTRAINT uq_ton_md_versione UNIQUE(codice,numero_versione,numero_revisione);
ALTER TABLE TON.MODELLI_DISCO ADD CONSTRAINT ck_ton_md_rev_tecnica CHECK(numero_revisione>0);
ALTER TABLE TON.CONFIGURAZIONI_PRODOTTO ADD COLUMN numero_revisione INTEGER NOT NULL DEFAULT 1;
ALTER TABLE TON.CONFIGURAZIONI_PRODOTTO DROP CONSTRAINT uq_ton_cfg_pro_ver;
ALTER TABLE TON.CONFIGURAZIONI_PRODOTTO ADD CONSTRAINT uq_ton_cfg_pro_ver UNIQUE(prodotto_id,numero_versione,numero_revisione);
ALTER TABLE TON.CONFIGURAZIONI_PRODOTTO ADD CONSTRAINT ck_ton_cfg_pro_rev_tecnica CHECK(numero_revisione>0);

CREATE TABLE TON.OPERAZIONI_TECNICHE (
    operazione_id VARCHAR(36) NOT NULL PRIMARY KEY,
    origine_tipo VARCHAR(30),
    origine_id BIGINT,
    origine_versione INTEGER,
    origine VARCHAR(300) NOT NULL,
    creata_il TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_ton_opt_origine CHECK((origine_tipo IS NULL AND origine_id IS NULL AND origine_versione IS NULL) OR (origine_tipo IS NOT NULL AND origine_id>0))
);
CREATE TABLE TON.STORICO_TECNICO (
    tipo VARCHAR(30) NOT NULL,
    entita_id BIGINT NOT NULL,
    famiglia VARCHAR(100) NOT NULL,
    versione INTEGER,
    revisione INTEGER,
    stato VARCHAR(20) NOT NULL,
    descrizione VARCHAR(300) NOT NULL,
    operazione_id VARCHAR(36) NOT NULL REFERENCES TON.OPERAZIONI_TECNICHE(operazione_id),
    origine_evento VARCHAR(300) NOT NULL DEFAULT 'Storico precedente · origine non disponibile',
    creato_il TIMESTAMP NOT NULL,
    approvato_il TIMESTAMP,
    approvazione_operazione_id VARCHAR(36) REFERENCES TON.OPERAZIONI_TECNICHE(operazione_id),
    dati CLOB NOT NULL,
    CONSTRAINT pk_ton_storico_tecnico PRIMARY KEY(tipo,entita_id),
    CONSTRAINT ck_ton_storico_num CHECK(entita_id>0 AND (versione IS NULL OR versione>0) AND (revisione IS NULL OR revisione>0))
);
CREATE INDEX idx_ton_storico_fam ON TON.STORICO_TECNICO(tipo,famiglia,versione,revisione);
CREATE TABLE TON.SERIALIZZAZIONE_TECNICA (id INTEGER NOT NULL PRIMARY KEY, contatore INTEGER NOT NULL);
INSERT INTO TON.SERIALIZZAZIONE_TECNICA(id,contatore) VALUES (1,1);
CREATE TABLE TON.CORRENTI_TECNICHE (
    tipo VARCHAR(30) NOT NULL,
    famiglia VARCHAR(100) NOT NULL,
    entita_id BIGINT NOT NULL,
    CONSTRAINT pk_ton_correnti PRIMARY KEY(tipo,famiglia),
    CONSTRAINT fk_ton_corrente_storico FOREIGN KEY(tipo,entita_id) REFERENCES TON.STORICO_TECNICO(tipo,entita_id)
);

-- Diameter versions belong to the stable physical mould identity.
CREATE TABLE TON.STAMPO_VERSIONI (
    stampo_versione_id BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    stampo_id BIGINT NOT NULL REFERENCES TON.STAMPI(stampo_id),
    numero_versione INTEGER NOT NULL,
    stato VARCHAR(20) NOT NULL,
    diametro_mm DECIMAL(10,3) NOT NULL,
    versione_modifica INTEGER NOT NULL DEFAULT 1,
    creato_il TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    approvato_il TIMESTAMP,
    CONSTRAINT uq_ton_stampo_versione UNIQUE(stampo_id,numero_versione),
    CONSTRAINT ck_ton_stampo_versione CHECK(numero_versione>0 AND versione_modifica>0 AND diametro_mm>0 AND stato IN ('BOZZA','APPROVATA','RITIRATA')),
    CONSTRAINT ck_ton_stampo_approv CHECK((stato='BOZZA' AND approvato_il IS NULL) OR (stato<>'BOZZA' AND approvato_il IS NOT NULL))
);
INSERT INTO TON.STAMPO_VERSIONI(stampo_id,numero_versione,stato,diametro_mm,approvato_il)
SELECT stampo_id,1,'APPROVATA',diametro_mm,CURRENT_TIMESTAMP FROM TON.STAMPI;

-- Legacy model diameter snapshots remain authoritative. No historical version is guessed.
ALTER TABLE TON.MODELLO_DIAMETRI ADD COLUMN stampo_versione_id BIGINT REFERENCES TON.STAMPO_VERSIONI(stampo_versione_id);
ALTER TABLE TON.MODELLO_DIAM_STAMPI ADD COLUMN stampo_versione_id BIGINT REFERENCES TON.STAMPO_VERSIONI(stampo_versione_id);
ALTER TABLE TON.MODELLO_STAMPO_RIF ADD COLUMN stampo_versione_id BIGINT REFERENCES TON.STAMPO_VERSIONI(stampo_versione_id);
ALTER TABLE TON.MODELLO_STAMPI_AMMESSI ADD COLUMN stampo_versione_id BIGINT REFERENCES TON.STAMPO_VERSIONI(stampo_versione_id);

CREATE TABLE TON.ARTICOLO_STATI (
    articolo_stato_id BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    articolo_id BIGINT NOT NULL,
    numero_revisione INTEGER NOT NULL,
    specifica_prodotto_id BIGINT REFERENCES TON.CONFIGURAZIONI_PRODOTTO(configurazione_id),
    creato_il TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_ton_articolo_stato UNIQUE(articolo_id,numero_revisione),
    CONSTRAINT fk_ton_articolo_stato FOREIGN KEY(articolo_id,numero_revisione) REFERENCES TON.ARTICOLI_REVISIONI(articolo_id,numero_revisione)
);
