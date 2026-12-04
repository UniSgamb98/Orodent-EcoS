package com.orodent.ecos.misurazioni.markings;

import com.google.zxing.common.BitArray;
import com.google.zxing.oned.Code128Reader;
import com.google.zxing.oned.Code128Writer;

/** Plain Code 128 (no GS1/FNC1), including a ten-module quiet zone at both ends. */
public final class Code128Barcode {
    private final String value;
    private final boolean[] modules;

    private Code128Barcode(String value, boolean[] modules) {
        this.value = value;
        this.modules = modules.clone();
    }

    public static Code128Barcode encode(String value) {
        if (value == null
                || value.isBlank()
                || value.length() > 80
                || value.chars().anyMatch(c -> c < 32 || c > 126))
            throw new IllegalArgumentException(
                    "Identificativo Claricom non stampabile in Code 128: usa da 1 a 80 caratteri"
                        + " ASCII stampabili, senza modificare il codice del disco.");
        var encoded = new Code128Writer().encode(value);
        var padded = new boolean[encoded.length + 20];
        System.arraycopy(encoded, 0, padded, 10, encoded.length);
        var row = new BitArray(padded.length);
        for (int i = 0; i < padded.length; i++) if (padded[i]) row.set(i);
        try {
            if (!new Code128Reader().decodeRow(0, row, null).getText().equals(value))
                throw new IllegalArgumentException(
                        "Il codice a barre non corrisponde all’identificativo Claricom.");
        } catch (com.google.zxing.ReaderException e) {
            throw new IllegalArgumentException(
                    "Impossibile verificare il codice a barre Claricom: " + value, e);
        }
        return new Code128Barcode(value, padded);
    }

    public String value() {
        return value;
    }

    public int size() {
        return modules.length;
    }

    public boolean black(int index) {
        return modules[index];
    }
}
