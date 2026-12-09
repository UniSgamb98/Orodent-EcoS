package com.orodent.ecos.misurazioni.markings;

import com.orodent.ecos.documents.DocumentPaper;
import com.orodent.ecos.documents.PrinterPaper;

import javafx.print.*;

/** Renders in memory and opens only the system print dialog. */
public final class MarkingSheetPrinter {
    private MarkingSheetPrinter() {}

    public static java.util.List<Integer> selectedPages(int count, PageRange... ranges) {
        var result = new java.util.ArrayList<Integer>();
        for (int i = 0; i < count; i++) {
            int page = i + 1;
            if (ranges == null
                    || ranges.length == 0
                    || java.util.Arrays.stream(ranges)
                            .anyMatch(r -> page >= r.getStartPage() && page <= r.getEndPage()))
                result.add(i);
        }
        if (result.isEmpty())
            throw new IllegalStateException(
                    "L’intervallo scelto non contiene pagine del foglio marcature.");
        return java.util.List.copyOf(result);
    }

    public static boolean print(MarkingSheet sheet, javafx.stage.Window owner) {
        MarkingSheetPage.validate(sheet, MarkingSheetPage.BODY_WIDTH, MarkingSheetPage.BODY_HEIGHT);
        var job = PrinterJob.createPrinterJob();
        if (job == null) throw new IllegalStateException("Nessuna stampante disponibile.");
        job.getJobSettings()
                .setJobName(
                        "Foglio marcature · " + sheet.job().article() + " · " + sheet.job().lot());
        try {
            try {
                PrinterPaper.configure(job, new DocumentPaper(297, 210, 10));
            } catch (IllegalStateException ignored) {
                /* The operator may select an A4 printer in the dialog. */
            }
            if (!job.showPrintDialog(owner)) {
                job.cancelJob();
                return false;
            }
            var layout = PrinterPaper.configure(job, new DocumentPaper(297, 210, 10));
            MarkingSheetPage.validate(
                    sheet, layout.getPrintableWidth(), layout.getPrintableHeight());
            var selected = selectedPages(sheet.pageCount(), job.getJobSettings().getPageRanges());
            // We submit only the selected source pages. Clear the driver's range filter so it
            // does not apply the original page numbers again to this shorter stream.
            job.getJobSettings().setPageRanges((PageRange[]) null);
            for (int index : selected) {
                var page =
                        MarkingSheetPage.content(
                                sheet,
                                index,
                                layout.getPrintableWidth(),
                                layout.getPrintableHeight());
                if (!job.printPage(layout, page))
                    throw new IllegalStateException(
                            "La stampante non ha accettato tutte le pagine del foglio marcature.");
            }
            if (!job.endJob())
                throw new IllegalStateException("La stampante non ha accettato il lavoro.");
            return true;
        } catch (RuntimeException e) {
            job.cancelJob();
            throw e;
        }
    }
}
