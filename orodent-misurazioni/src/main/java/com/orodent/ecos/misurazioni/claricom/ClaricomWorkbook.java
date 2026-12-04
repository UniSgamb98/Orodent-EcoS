package com.orodent.ecos.misurazioni.claricom;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.*;

import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;

/** A genuine BIFF8 catalogue. External Excel formulas are read only as cached values. */
public final class ClaricomWorkbook implements AutoCloseable {
    public record Row(String code, String ciff, String marking) {
        public Row {
            if (code == null
                    || code.isBlank()
                    || code.length() > 180
                    || ciff == null
                    || ciff.isBlank()
                    || ciff.length() > 255
                    || marking == null
                    || marking.isBlank()
                    || marking.length() > 32767)
                throw new IllegalArgumentException(
                        "Claricom: riga senza codice, CIFF o marcatura valida (massimo 32767"
                            + " caratteri).");
        }
    }

    private final Path path;
    private final FileChannel lockChannel;
    private final FileLock lock;
    private final byte[] original;
    private final Map<String, Row> rows;

    public ClaricomWorkbook(Path path) throws IOException {
        if (!path.isAbsolute())
            throw new IOException(
                    "Il percorso Claricom deve essere assoluto. Configura la cartella di questa"
                        + " postazione.");
        this.path = path.normalize();
        Files.createDirectories(this.path.getParent());
        lockChannel =
                FileChannel.open(
                        this.path.resolveSibling(this.path.getFileName() + ".ecos.lock"),
                        StandardOpenOption.CREATE,
                        StandardOpenOption.WRITE);
        FileLock acquired = null;
        try {
            acquired = lockChannel.tryLock();
            if (acquired == null)
                throw new IOException(
                        "Il file Claricom è in aggiornamento su un’altra postazione.");
            lock = acquired;
            if (Files.exists(this.path) && Files.size(this.path) > 64L * 1024 * 1024)
                throw new IOException("Il file Claricom supera 64 MB.");
            original = Files.exists(this.path) ? Files.readAllBytes(this.path) : null;
            rows = read(original);
        } catch (IOException | RuntimeException e) {
            if (acquired != null) acquired.release();
            lockChannel.close();
            throw e;
        }
    }

    public Map<String, Row> rows() {
        return Collections.unmodifiableMap(rows);
    }

    private static Map<String, Row> read(byte[] bytes) throws IOException {
        var result = new LinkedHashMap<String, Row>();
        if (bytes == null) return result;
        try (var book = new HSSFWorkbook(new ByteArrayInputStream(bytes))) {
            if (book.getNumberOfSheets() != 1 || !book.getSheetName(0).equals("Foglio1"))
                throw new IOException(
                        "Formato Claricom inatteso: richiesto il solo foglio Foglio1.");
            var sheet = book.getSheetAt(0);
            var f = new DataFormatter(Locale.ITALY);
            f.setUseCachedValuesForFormulaCells(true);
            for (int col = 0; col < 3; col++)
                if (sheet.getRow(0) == null
                        || !f.formatCellValue(sheet.getRow(0).getCell(col))
                                .equals("Colonna" + (col + 1)))
                    throw new IOException(
                            "Intestazioni Claricom inattese: richieste Colonna1, Colonna2,"
                                + " Colonna3.");
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                var r = sheet.getRow(i);
                if (r == null) continue;
                String code = f.formatCellValue(r.getCell(0));
                if (code.isBlank() || code.equals("0")) continue; // Excel's unused formula rows.
                for (int col = 3; col < r.getLastCellNum(); col++)
                    if (!f.formatCellValue(r.getCell(col)).isBlank())
                        throw new IOException(
                                "Il file Claricom contiene colonne aggiuntive: aggiornamento"
                                    + " annullato.");
                var row =
                        new Row(
                                code,
                                f.formatCellValue(r.getCell(1)),
                                f.formatCellValue(r.getCell(2)));
                if (result.putIfAbsent(code, row) != null)
                    throw new IOException("Codice duplicato nel file Claricom: " + code);
            }
            return result;
        } catch (IllegalArgumentException e) {
            throw new IOException("File Claricom non valido: " + e.getMessage(), e);
        }
    }

    public void replace(Map<String, Row> updated) throws IOException {
        if (updated.equals(rows)) return;
        if (updated.size() > 65535)
            throw new IOException(
                    "Limite del formato XLS raggiunto: pulisci i lavori già marcati.");
        byte[] current = Files.exists(path) ? Files.readAllBytes(path) : null;
        if (!Arrays.equals(original, current))
            throw new IOException("Il file Claricom è cambiato durante l’operazione. Riprova.");
        Path temp = Files.createTempFile(path.getParent(), "DB_1-ecos-", ".xls");
        try {
            try (var book = new HSSFWorkbook()) {
                var sheet = book.createSheet("Foglio1");
                var header = sheet.createRow(0);
                for (int i = 0; i < 3; i++)
                    header.createCell(i, CellType.STRING).setCellValue("Colonna" + (i + 1));
                int i = 1;
                for (var r : updated.values()) {
                    var row = sheet.createRow(i++);
                    row.createCell(0, CellType.STRING).setCellValue(r.code());
                    row.createCell(1, CellType.STRING).setCellValue(r.ciff());
                    row.createCell(2, CellType.STRING).setCellValue(r.marking());
                }
                try (var out = Files.newOutputStream(temp)) {
                    book.write(out);
                }
            }
            try (var channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            if (original != null) {
                var backup = path.resolveSibling(path.getFileName() + ".ecos.bak");
                Files.copy(path, backup, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(
                    temp,
                    path,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    @Override
    public void close() throws IOException {
        try {
            lock.release();
        } finally {
            lockChannel.close();
        }
    }
}
