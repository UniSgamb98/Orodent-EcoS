package com.orodent.ecos.misurazioni.markings;

import static org.junit.jupiter.api.Assertions.*;

import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.oned.Code128Reader;

import javafx.application.Platform;
import javafx.scene.*;
import javafx.scene.image.*;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.scene.transform.Scale;
import javafx.stage.Stage;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

public final class MarkingSheetUiProbe {
    public static void main(String[] args) {
        try {
            new MarkingSheetUiProbe().run();
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }

    void run() throws Exception {
        Platform.startup(() -> {});
        Platform.setImplicitExit(false);
        try {
            fx(
                    () -> {
                        assertEquals(List.of(0, 1, 2, 3), MarkingSheetPreview.selectedPages(4));
                        assertEquals(
                                List.of(1, 2),
                                MarkingSheetPreview.selectedPages(
                                        4, new javafx.print.PageRange(2, 3)));
                        assertEquals(
                                List.of(0, 2),
                                MarkingSheetPreview.selectedPages(
                                        4,
                                        new javafx.print.PageRange(1, 1),
                                        new javafx.print.PageRange(3, 3)));
                        assertThrows(
                                IllegalStateException.class,
                                () ->
                                        MarkingSheetPreview.selectedPages(
                                                4, new javafx.print.PageRange(5, 6)));
                        var sheet = MarkingSheetTest.sample(17);
                        assertEquals(3, sheet.pageCount());
                        MarkingSheetPage.validate(
                                sheet, MarkingSheetPage.BODY_WIDTH, MarkingSheetPage.BODY_HEIGHT);
                        var stage = new Stage();
                        var decoded = new HashSet<String>();
                        try {
                            for (int i = 0; i < sheet.pageCount(); i++) {
                                var page = MarkingSheetPage.preview(sheet, i);
                                stage.setScene(new Scene(page));
                                stage.show();
                                page.applyCss();
                                page.layout();
                                assertEquals(MarkingSheetPage.WIDTH, page.getWidth(), 1);
                                assertEquals(MarkingSheetPage.HEIGHT, page.getHeight(), 1);
                                var rows = page.lookupAll("#marking-sheet-row");
                                assertEquals(i < 2 ? 8 : 1, rows.size());
                                for (var node : rows) {
                                    var row = (Pane) node;
                                    var data = (MarkingSheet.Line) row.getUserData();
                                    var barcode = row.lookup("#marking-barcode");
                                    var params = new SnapshotParameters();
                                    params.setFill(Color.WHITE);
                                    params.setTransform(new Scale(4, 4));
                                    var image = barcode.snapshot(params, null);
                                    int width = (int) image.getWidth(),
                                            height = (int) image.getHeight();
                                    int[] pixels = new int[width * height];
                                    image.getPixelReader()
                                            .getPixels(
                                                    0,
                                                    0,
                                                    width,
                                                    height,
                                                    PixelFormat.getIntArgbInstance(),
                                                    pixels,
                                                    0,
                                                    width);
                                    var binary =
                                            new BinaryBitmap(
                                                    new HybridBinarizer(
                                                            new RGBLuminanceSource(
                                                                    width, height, pixels)));
                                    String payload = new Code128Reader().decode(binary).getText();
                                    assertEquals(data.code(), payload);
                                    assertTrue(decoded.add(payload));
                                    assertEquals(
                                            data.code(),
                                            ((Text) row.lookup("#marking-code")).getText());
                                    var body = row.lookup("#marking-text");
                                    assertTrue(
                                            body.getBoundsInParent().getMaxY()
                                                    <= row.getHeight() + .5);
                                    assertTrue(
                                            body.getBoundsInParent().getMaxX()
                                                    <= row.getWidth() + .5);
                                }
                                if (i == 0 || i == 2)
                                    save(
                                            page,
                                            Path.of(
                                                    "target/marking-sheet-page"
                                                            + (i + 1)
                                                            + ".png"));
                            }
                            assertEquals(17, decoded.size());
                            assertEquals(
                                    new HashSet<>(
                                            sheet.lines().stream()
                                                    .map(MarkingSheet.Line::code)
                                                    .toList()),
                                    decoded);
                            var first = sheet.lines().getFirst();
                            var longLine =
                                    new MarkingSheet.Line(
                                            first.discId(),
                                            first.discNumber(),
                                            first.code(),
                                            "Very long marking ".repeat(1000),
                                            first.barcode());
                            var bad = new MarkingSheet(sheet.job(), List.of(longLine));
                            assertThrows(
                                    IllegalArgumentException.class,
                                    () -> new MarkingSheetPreview(bad));
                            var job = sheet.job();
                            var longHeader =
                                    new com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.Job(
                                            job.key(),
                                            job.product(),
                                            "Long header ".repeat(1000),
                                            job.line(),
                                            job.article(),
                                            job.diameter(),
                                            job.height(),
                                            job.lot(),
                                            job.furnace(),
                                            job.finished(),
                                            job.finalTemperature(),
                                            job.readings());
                            assertThrows(
                                    IllegalArgumentException.class,
                                    () ->
                                            new MarkingSheetPreview(
                                                    new MarkingSheet(longHeader, sheet.lines())));
                            var preview = new MarkingSheetPreview(sheet);
                            var pagination =
                                    (javafx.scene.control.Pagination)
                                            preview.lookup("#marking-sheet-pages");
                            assertNull(pagination.getPageFactory().call(-1));
                            assertNull(pagination.getPageFactory().call(sheet.pageCount()));
                        } finally {
                            stage.close();
                        }
                        return null;
                    });
        } finally {
            Platform.exit();
        }
    }

    static void save(Node node, Path path) throws Exception {
        var image = node.snapshot(null, null);
        var out =
                new java.awt.image.BufferedImage(
                        (int) image.getWidth(),
                        (int) image.getHeight(),
                        java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < out.getHeight(); y++)
            for (int x = 0; x < out.getWidth(); x++)
                out.setRGB(x, y, image.getPixelReader().getArgb(x, y));
        javax.imageio.ImageIO.write(out, "png", path.toFile());
    }

    static <T> T fx(Callable<T> action) throws Exception {
        var f = new FutureTask<T>(action);
        Platform.runLater(f);
        return f.get(45, TimeUnit.SECONDS);
    }
}
