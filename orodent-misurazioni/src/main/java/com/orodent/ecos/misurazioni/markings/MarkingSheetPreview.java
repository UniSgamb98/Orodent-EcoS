package com.orodent.ecos.misurazioni.markings;

import com.orodent.ecos.documents.DocumentPaper;
import com.orodent.ecos.documents.PrinterPaper;

import javafx.geometry.Insets;
import javafx.print.*;
import javafx.scene.Group;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.transform.Scale;

/** Fixed paper preview and a single native print job for all selected pages. */
public final class MarkingSheetPreview extends BorderPane {
    private final MarkingSheet sheet;
    private final Pagination pages;

    public MarkingSheetPreview(MarkingSheet sheet) {
        this.sheet = sheet;
        MarkingSheetPage.validate(sheet, MarkingSheetPage.BODY_WIDTH, MarkingSheetPage.BODY_HEIGHT);
        pages = new Pagination(sheet.pageCount(), 0);
        pages.setId("marking-sheet-pages");
        pages.setMaxPageIndicatorCount(8);
        pages.setPageFactory(
                index -> {
                    if (index < 0 || index >= sheet.pageCount()) return null;
                    var paper = MarkingSheetPage.preview(sheet, index);
                    var scale = new Scale(1, 1, 0, 0);
                    paper.getTransforms().add(scale);
                    var frame = new StackPane(new Group(paper));
                    frame.setPadding(new Insets(14));
                    frame.setStyle("-fx-background-color:#e3edf3;");
                    var scroll = new ScrollPane(frame);
                    scroll.setFitToWidth(true);
                    scroll.setFitToHeight(true);
                    scroll.viewportBoundsProperty()
                            .addListener(
                                    (o, old, bounds) -> {
                                        double zoom =
                                                Math.min(
                                                        1.25,
                                                        Math.min(
                                                                (bounds.getWidth() - 28)
                                                                        / MarkingSheetPage.WIDTH,
                                                                (bounds.getHeight() - 28)
                                                                        / MarkingSheetPage.HEIGHT));
                                        scale.setX(Math.max(.25, zoom));
                                        scale.setY(Math.max(.25, zoom));
                                    });
                    return scroll;
                });
        setCenter(pages);
        setMinSize(0, 0);
    }

    public MarkingSheet sheet() {
        return sheet;
    }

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

    public boolean print() {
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
            if (!job.showPrintDialog(getScene() == null ? null : getScene().getWindow())) {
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
