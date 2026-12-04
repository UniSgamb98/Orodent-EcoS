package com.orodent.ecos.misurazioni.markings;

import javafx.geometry.VPos;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.*;
import javafx.scene.text.*;

/** Vector artwork in printer points. Eight fixed-height slots, with no barcode resampling. */
public final class MarkingSheetPage {
    public static final double WIDTH = mm(297), HEIGHT = mm(210), MARGIN = mm(10);
    public static final double BODY_WIDTH = WIDTH - 2 * MARGIN, BODY_HEIGHT = HEIGHT - 2 * MARGIN;
    private static final double HEADER = 40, FOOTER = 14, CODE_COLUMN = mm(102), MODULE = .72;

    private MarkingSheetPage() {}

    private static double mm(double value) {
        return value * 72 / 25.4;
    }

    private static Text text(String value, double size, boolean bold) {
        var t = new Text(value);
        t.setFont(Font.font("Arial", bold ? FontWeight.BOLD : FontWeight.NORMAL, size));
        t.setTextOrigin(VPos.TOP);
        t.setFill(Color.BLACK);
        return t;
    }

    private static Text marking(MarkingSheet.Line line, double width, double height) {
        for (double size = 10; size >= 7; size -= .5) {
            var t = text(line.marking().replace("\r\n", "\n").replace('\r', '\n'), size, false);
            t.setWrappingWidth(width);
            if (t.getLayoutBounds().getHeight() <= height) return t;
        }
        throw new IllegalArgumentException(
                "La marcatura del disco "
                        + line.discNumber()
                        + " è troppo lunga per una riga del foglio a otto dischi per pagina. Il"
                        + " testo non verrà tagliato.");
    }

    private static Text heading(MarkingSheet sheet, double width) {
        String value =
                sheet.job().article()
                        + " · "
                        + sheet.job().name()
                        + " · Lotto "
                        + sheet.job().lot()
                        + " · "
                        + sheet.job().format();
        for (double size = 9; size >= 7.5; size -= .5) {
            var t = text(value, size, false);
            t.setWrappingWidth(width);
            if (t.getLayoutBounds().getHeight() <= HEADER - 22) return t;
        }
        throw new IllegalArgumentException(
                "L’intestazione del lavoro è troppo lunga per il foglio marcature.");
    }

    private static void dimensions(double width, double height) {
        if (width < mm(260) || height < mm(180))
            throw new IllegalArgumentException(
                    "Il foglio richiede A4 orizzontale con margini di circa 10 mm.");
    }

    public static void validate(MarkingSheet sheet, double width, double height) {
        dimensions(width, height);
        heading(sheet, width);
        double rowHeight = (height - HEADER - FOOTER) / MarkingSheet.ROWS_PER_PAGE;
        for (var line : sheet.lines()) {
            if (line.barcode().size() * MODULE > CODE_COLUMN - 12)
                throw new IllegalArgumentException(
                        "Identificativo Claricom troppo lungo per il codice a barre del disco "
                                + line.discNumber()
                                + ". Il barcode non verrà compresso sotto la dimensione"
                                + " leggibile.");
            if (text(line.code(), 9, false).getLayoutBounds().getWidth() > CODE_COLUMN - 12)
                throw new IllegalArgumentException(
                        "Identificativo Claricom troppo lungo per il foglio marcature: "
                                + line.code());
            marking(line, width - CODE_COLUMN - 16, rowHeight - 22);
        }
    }

    public static Pane barcode(MarkingSheet.Line line) {
        var pane = new Pane();
        double width = line.barcode().size() * MODULE, height = 29;
        pane.setMinSize(width, height);
        pane.setPrefSize(width, height);
        pane.setMaxSize(width, height);
        pane.resize(width, height);
        pane.setStyle("-fx-background-color:white;");
        pane.setId("marking-barcode");
        pane.setUserData(line);
        for (int i = 0; i < line.barcode().size(); ) {
            if (!line.barcode().black(i)) {
                i++;
                continue;
            }
            int start = i;
            while (i < line.barcode().size() && line.barcode().black(i)) i++;
            var bar = new Rectangle(start * MODULE, 0, (i - start) * MODULE, height);
            bar.setFill(Color.BLACK);
            pane.getChildren().add(bar);
        }
        return pane;
    }

    public static Pane content(MarkingSheet sheet, int page, double width, double height) {
        dimensions(width, height);
        var root = new Pane();
        root.setId("marking-sheet-content");
        root.setMinSize(width, height);
        root.setPrefSize(width, height);
        root.setMaxSize(width, height);
        root.resize(width, height);
        root.setStyle("-fx-background-color:white;");
        var title = text("Foglio marcature Claricom", 14, true);
        title.relocate(0, 0);
        root.getChildren().add(title);
        var heading = heading(sheet, width);
        heading.relocate(0, 20);
        root.getChildren().add(heading);
        double rowHeight = (height - HEADER - FOOTER) / MarkingSheet.ROWS_PER_PAGE;
        var lines = sheet.page(page);
        for (int i = 0; i < MarkingSheet.ROWS_PER_PAGE; i++) {
            double y = HEADER + i * rowHeight;
            var separator = new Line(0, y, width, y);
            separator.setStroke(Color.LIGHTGRAY);
            separator.setStrokeWidth(.4);
            root.getChildren().add(separator);
            if (i >= lines.size()) continue;
            var line = lines.get(i);
            var row = new Pane();
            row.setId("marking-sheet-row");
            row.setUserData(line);
            row.setMinSize(width, rowHeight);
            row.setPrefSize(width, rowHeight);
            row.setMaxSize(width, rowHeight);
            row.resize(width, rowHeight);
            row.relocate(0, y);
            var bars = barcode(line);
            bars.relocate((CODE_COLUMN - bars.getPrefWidth()) / 2, 5);
            var code = text(line.code(), 9, false);
            code.setId("marking-code");
            code.relocate((CODE_COLUMN - code.getLayoutBounds().getWidth()) / 2, 38);
            var number = text("Disco " + line.discNumber(), 9, true);
            number.relocate(CODE_COLUMN + 8, 4);
            var body = marking(line, width - CODE_COLUMN - 16, rowHeight - 22);
            body.setId("marking-text");
            body.relocate(CODE_COLUMN + 8, 17);
            row.getChildren().addAll(bars, code, number, body);
            root.getChildren().add(row);
        }
        var footer =
                text(
                        "Pagina "
                                + (page + 1)
                                + " / "
                                + sheet.pageCount()
                                + " · "
                                + sheet.lines().size()
                                + " dischi",
                        8,
                        false);
        footer.relocate(width - footer.getLayoutBounds().getWidth(), height - 10);
        root.getChildren().add(footer);
        return root;
    }

    public static Pane preview(MarkingSheet sheet, int page) {
        var paper = new Pane();
        paper.setId("marking-sheet-paper");
        paper.setMinSize(WIDTH, HEIGHT);
        paper.setPrefSize(WIDTH, HEIGHT);
        paper.setMaxSize(WIDTH, HEIGHT);
        paper.resize(WIDTH, HEIGHT);
        paper.setStyle("-fx-background-color:white;");
        var content = content(sheet, page, BODY_WIDTH, BODY_HEIGHT);
        content.relocate(MARGIN, MARGIN);
        paper.getChildren().add(content);
        return paper;
    }
}
