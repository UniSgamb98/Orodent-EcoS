package com.orodent.ecos.misurazioni.claricom;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;

public record ClaricomSettings(Path file, String ciff, int days) {
    public ClaricomSettings {
        if (file == null || !file.toString().toLowerCase(java.util.Locale.ROOT).endsWith(".xls"))
            throw new IllegalArgumentException("Claricom: scegli un file .xls.");
        if (ciff == null || ciff.isBlank() || ciff.length() > 255)
            throw new IllegalArgumentException("Claricom: riferimento CIFF non valido.");
        if (days < 1 || days > 3650)
            throw new IllegalArgumentException(
                    "Claricom: permanenza richiesta tra 1 e 3650 giorni.");
    }

    public static ClaricomSettings from(Properties p) {
        try {
            return new ClaricomSettings(
                    Path.of(
                            p.getProperty(
                                            "misurazioni.claricom.file",
                                            "C:/CLARICOMDATA/Database/DB_1.xls")
                                    .strip()),
                    p.getProperty("misurazioni.claricom.ciff", "produzione.ciff").strip(),
                    Integer.parseInt(p.getProperty("misurazioni.claricom.giorni", "3").strip()));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Claricom: numero di giorni non valido.");
        }
    }

    public Duration retention() {
        return Duration.ofDays(days);
    }
}
