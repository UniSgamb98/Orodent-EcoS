package com.orodent.ecos.misurazioni.markings;

import com.orodent.ecos.misurazioni.claricom.ClaricomDisc;
import com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.Job;

import java.util.*;

/** One saved snapshot; pagination is independent of the total disc count or current catalogue. */
public record MarkingSheet(Job job, List<Line> lines) {
    public static final int ROWS_PER_PAGE = 8;

    public record Line(
            long discId, int discNumber, String code, String marking, Code128Barcode barcode) {
        public Line {
            if (discId < 1
                    || discNumber < 1
                    || marking == null
                    || marking.isBlank()
                    || barcode == null
                    || !barcode.value().equals(code))
                throw new IllegalArgumentException("Riga del foglio marcature non valida.");
        }
    }

    public MarkingSheet {
        Objects.requireNonNull(job);
        lines = List.copyOf(lines);
        if (lines.isEmpty())
            throw new IllegalArgumentException(
                    "Nessuna marcatura salvata disponibile per questo lavoro. Completa e salva le"
                            + " misure e verifica la marcatura nella specifica storica.");
        var codes = new HashSet<String>();
        var ids = new HashSet<Long>();
        var numbers = new HashSet<Integer>();
        var readings =
                new HashMap<
                        Long, com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.Reading>();
        for (var reading : job.readings()) readings.put(reading.discId(), reading);
        for (var line : lines) {
            if (!codes.add(line.code())
                    || !ids.add(line.discId())
                    || !numbers.add(line.discNumber()))
                throw new IllegalArgumentException(
                        "Identificativo del disco duplicato nel foglio marcature.");
            var reading = readings.get(line.discId());
            if (reading == null
                    || !Objects.equals(reading.discNumber(), line.discNumber())
                    || !ClaricomDisc.identifier(job, reading).equals(line.code()))
                throw new IllegalArgumentException(
                        "Il codice a barre non corrisponde al disco del lavoro.");
        }
    }

    public int pageCount() {
        return (lines.size() + ROWS_PER_PAGE - 1) / ROWS_PER_PAGE;
    }

    public List<Line> page(int index) {
        Objects.checkIndex(index, pageCount());
        return lines.subList(
                index * ROWS_PER_PAGE, Math.min(lines.size(), (index + 1) * ROWS_PER_PAGE));
    }

    public int omitted() {
        return job.readings().size() - lines.size();
    }
}
