-- Preserve entered chroma inputs independently of rounded mass percentages.
-- Legacy layers remain NULL: their original input values cannot be inferred safely.
ALTER TABLE TON.COMPOSIZIONE_STRATI ADD COLUMN ppm_obiettivo DECIMAL(7,3);
ALTER TABLE TON.COMPOSIZIONE_STRATI ADD CONSTRAINT ck_ton_cs_ppm CHECK (ppm_obiettivo>=0 AND ppm_obiettivo<=2000);
ALTER TABLE TON.COMPOSIZIONE_INGREDIENTI ADD COLUMN tinta DECIMAL(7,4);
ALTER TABLE TON.COMPOSIZIONE_INGREDIENTI ADD CONSTRAINT ck_ton_ci_tinta CHECK (tinta>=0 AND tinta<=100);
