-- Default preserves the existing calculation. Stored per layer, including technical snapshots.
ALTER TABLE TON.COMPOSIZIONE_STRATI ADD COLUMN grigio_nei_ppm SMALLINT DEFAULT 1 NOT NULL;
ALTER TABLE TON.COMPOSIZIONE_STRATI ADD CONSTRAINT ck_ton_cs_grigio_ppm CHECK (grigio_nei_ppm IN (0,1));
