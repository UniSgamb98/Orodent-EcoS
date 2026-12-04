package com.orodent.ecos.documents;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.VBox;
import javafx.scene.web.WebView;
import javafx.stage.Stage;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.*;

@Tag("javafx")
class CanvasLabelPreviewTest {
    private static String model(double height, double lineHeight) {
        var paragraphs = new JsonArray();
        for (String text : List.of("(01)", "(10)", "(11)", "(17)"))
            paragraphs.add(
                    JsonParser.parseString(
                            "{\"type\":\"paragraph\",\"content\":[{\"type\":\"text\",\"text\":\""
                                    + text
                                    + "\"}]}"));
        var object =
                JsonParser.parseString(
                                """
{"type":"canvasObject","attrs":{"id":"obj-gs1-captions","kind":"text","x":200,"y":10,"width":40,"height":125,"z":0,"page":0,"fontFamily":"Arial","fontSize":"11pt","lineHeight":2,"color":"#000000","textAlign":"left","bold":false,"italic":false,"underline":false,"keepRatio":false,"groupId":""}}
""")
                        .getAsJsonObject();
        object.getAsJsonObject("attrs").addProperty("height", height);
        object.getAsJsonObject("attrs").addProperty("lineHeight", lineHeight);
        object.add("content", paragraphs);
        return "{\"schemaVersion\":8,\"purpose\":\"ETICHETTA\",\"title\":\"Test\",\"layout\":\"canvas\",\"page\":{\"format\":\"custom\",\"orientation\":\"landscape\",\"width\":102,\"height\":38,\"margin\":0,\"count\":1},\"content\":{\"type\":\"doc\",\"content\":["
                + object
                + "]}}";
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(15, TimeUnit.SECONDS);
    }

    private static double lineHeight(WebView web) {
        return ((Number)
                        web.getEngine()
                                .executeScript(
                                        "parseFloat(getComputedStyle(document.querySelector('.canvas-object-content"
                                            + " > p')).lineHeight)"))
                .doubleValue();
    }

    private static void linkedGs1Fields(DocumentEditorPane editor) throws Exception {
        String saved =
                fx(
                        () -> {
                            var engine = ((WebView) editor.getCenter()).getEngine();
                            engine.executeScript(
                                    """
(() => {
  const api = window.OrodentDocumentEditor;
  function change(id,value) {
    const input=document.getElementById(id);
    if (!input) throw Error('Missing control: '+id);
    input.value=value; input.dispatchEvent(new Event('change'));
  }
  function check() {
    const input=document.getElementById('field-gs1');
    if (!input) throw Error('Missing GS1 checkbox');
    input.checked=true; input.dispatchEvent(new Event('change'));
  }
  api.newModel('ETICHETTA'); api.setEditable(true);
  api.insert('gs1');
  api.insert('label:gtin'); check();
  api.insert('label:lot'); check();
  api.insert('label:productionDate'); change('date-format','mm/yy');
  api.insert('label:expiryDate'); change('date-format','mm/yy');
  api.insert('label:productionDate'); change('date-format','yymm00'); check();
  api.insert('label:expiryDate'); change('date-format','yymm00'); check();
})()
""");
                            assertEquals(
                                    "(01)09506000134352(10)260922(11)260900(17)310900",
                                    engine.executeScript(
                                            "document.querySelector('.gs1-matrix img').alt"));
                            // Change the selected expiry occurrence: the unchanged matrix node must
                            // rerender.
                            engine.executeScript(
                                    "document.getElementById('date-format').value='yymmdd';document.getElementById('date-format').dispatchEvent(new"
                                        + " Event('change'))");
                            assertEquals(
                                    "(01)09506000134352(10)260922(11)260900(17)310930",
                                    engine.executeScript(
                                            "document.querySelector('.gs1-matrix img').alt"));
                            engine.executeScript(
                                    "document.getElementById('date-format').value='mm/yy';document.getElementById('date-format').dispatchEvent(new"
                                        + " Event('input'))");
                            assertEquals(
                                    "true",
                                    engine.executeScript(
                                            "document.getElementById('date-format').getAttribute('aria-invalid')"));
                            assertEquals(
                                    "310930",
                                    engine.executeScript(
                                            "document.querySelectorAll('[data-label-value=expiryDate]')[1].textContent"));
                            engine.executeScript(
                                    "document.getElementById('date-format').value='yymm00';document.getElementById('date-format').dispatchEvent(new"
                                        + " Event('change'))");
                            // A duplicate has the same date mask, but must not duplicate the GS1
                            // source.
                            engine.executeScript(
                                    "document.querySelector('[data-object=duplicate]').click()");
                            assertEquals(
                                    false,
                                    engine.executeScript(
                                            "document.getElementById('field-gs1').checked"));
                            engine.executeScript(
                                    "document.querySelector('[data-object=delete]').click()");
                            return editor.serialize();
                        });
        var json = JsonParser.parseString(saved).getAsJsonObject();
        assertEquals(10, json.get("schemaVersion").getAsInt());
        fx(
                () -> {
                    editor.restore(saved);
                    var engine = ((WebView) editor.getCenter()).getEngine();
                    assertEquals(
                            "(01)09506000134352(10)260922(11)260900(17)310900",
                            engine.executeScript("document.querySelector('.gs1-matrix img').alt"));
                    String payload =
                            """
{"gtin":"08054154272228","lot":"260922","productionDate":"05/12/2026","expiryDate":"05/12/2031","productionDateGs1":"261205","expiryDateGs1":"311205"}
""";
                    String printed = editor.renderLabel(saved, payload);
                    assertTrue(
                            printed.contains("(01)08054154272228(10)260922(11)261200(17)311200"));
                    assertTrue(printed.contains(">12/26<"));
                    assertTrue(printed.contains(">12/31<"));
                    return null;
                });
    }

    private static void medicalSymbols(DocumentEditorPane editor) throws Exception {
        String saved =
                fx(
                        () -> {
                            var engine = ((WebView) editor.getCenter()).getEngine();
                            engine.executeScript(
                                    """
(()=>{
  const api=window.OrodentDocumentEditor;
  api.newModel('ETICHETTA');api.setEditable(true);
  for(const key of ['md','cataloguenumber','batchcode','ce'])api.insert('symbol:'+key);
  document.getElementById('ce-number').value='0051';
  document.getElementById('ce-number').dispatchEvent(new Event('change'));
})()
""");
                            var doc =
                                    JsonParser.parseString(editor.serialize())
                                            .getAsJsonObject()
                                            .getAsJsonObject("content")
                                            .getAsJsonArray("content");
                            assertEquals(4, doc.size());
                            for (int index = 1; index < 3; index++)
                                assertEquals(
                                        doc.get(0)
                                                .getAsJsonObject()
                                                .getAsJsonObject("attrs")
                                                .get("width")
                                                .getAsDouble(),
                                        doc.get(index)
                                                .getAsJsonObject()
                                                .getAsJsonObject("attrs")
                                                .get("width")
                                                .getAsDouble(),
                                        1e-8);
                            assertEquals(
                                    "0051",
                                    engine.executeScript(
                                            "document.querySelector('.ce-number').textContent"));
                            double font =
                                    ((Number)
                                                    engine.executeScript(
                                                            "parseFloat(getComputedStyle(document.querySelector('.ce-number')).fontSize)"))
                                            .doubleValue();
                            engine.executeScript(
                                    "document.getElementById('object-height').value='60';document.getElementById('object-height').dispatchEvent(new"
                                        + " Event('change'))");
                            double enlarged =
                                    ((Number)
                                                    engine.executeScript(
                                                            "parseFloat(getComputedStyle(document.querySelector('.ce-number')).fontSize)"))
                                            .doubleValue();
                            assertEquals(font * 60 / (8 * 96 / 25.4), enlarged, .05);
                            assertEquals(
                                    328.0 / 234,
                                    ((Number)
                                                    engine.executeScript(
                                                            "(()=>{const"
                                                                + " r=document.querySelector('.ce-numbered-symbol"
                                                                + " img').getBoundingClientRect();return"
                                                                + " r.width/r.height;})()"))
                                            .doubleValue(),
                                    .01);
                            return editor.serialize();
                        });
        fx(
                () -> {
                    editor.restore(saved);
                    assertTrue(editor.renderLabel(saved, "{}").contains("0051"));
                    var engine = ((WebView) editor.getCenter()).getEngine();
                    assertEquals(
                            "0051",
                            engine.executeScript(
                                    "document.querySelector('.ce-number').textContent"));
                    assertTrue(
                            engine.executeScript(
                                            "document.querySelector('.ce-numbered-symbol').outerHTML")
                                    .toString()
                                    .contains("data-ce-number=\"0051\""));
                    return null;
                });
    }

    @Test
    void editorAndPrintHonorTheSameLineHeightAndDetectRealClipping() throws Exception {
        var started = new CompletableFuture<Void>();
        Platform.startup(
                () -> {
                    Platform.setImplicitExit(false);
                    started.complete(null);
                });
        started.get(15, TimeUnit.SECONDS);
        final Stage[] stage = {null};
        var editor = fx(DocumentEditorPane::new);
        var preview = fx(LabelPreviewPane::new);
        try {
            var ready = new CompletableFuture<Void>();
            fx(
                    () -> {
                        stage[0] = new Stage();
                        stage[0].setScene(new Scene(new VBox(editor, preview), 1000, 900));
                        stage[0].show();
                        editor.start(
                                () -> ready.complete(null),
                                e -> ready.completeExceptionally(new AssertionError(e)));
                        return null;
                    });
            ready.get(20, TimeUnit.SECONDS);
            double editorHeight =
                    fx(
                            () -> {
                                editor.restore(model(125, 2));
                                editor.editable(false);
                                return lineHeight((WebView) editor.getCenter());
                            });
            var rendered = new CompletableFuture<String>();
            fx(
                    () -> {
                        preview.render(
                                model(125, 2),
                                "{}",
                                rendered::complete,
                                e -> rendered.completeExceptionally(new AssertionError(e)));
                        return null;
                    });
            rendered.get(20, TimeUnit.SECONDS);
            fx(
                    () -> {
                        var web = (WebView) preview.getCenter();
                        assertEquals(
                                editorHeight,
                                lineHeight(web),
                                .1,
                                "Editor and issued label must use identical spacing");
                        assertEquals(2 * 11 * 96.0 / 72, lineHeight(web), .1);
                        assertTrue(CanvasPrintLayout.fits(web));
                        return null;
                    });
            var clipped = new CompletableFuture<String>();
            fx(
                    () -> {
                        preview.render(
                                model(78.25, 2),
                                "{}",
                                value -> clipped.complete("unexpected success"),
                                clipped::complete);
                        return null;
                    });
            assertTrue(clipped.get(20, TimeUnit.SECONDS).contains("altezza"));
            var fixed = new CompletableFuture<String>();
            fx(
                    () -> {
                        preview.render(
                                model(78.25, 1.2),
                                "{}",
                                fixed::complete,
                                e -> fixed.completeExceptionally(new AssertionError(e)));
                        return null;
                    });
            fixed.get(20, TimeUnit.SECONDS);
            assertTrue(fx(preview::printable));
            linkedGs1Fields(editor);
            medicalSymbols(editor);
        } finally {
            fx(
                    () -> {
                        preview.close();
                        editor.dispose();
                        if (stage[0] != null) stage[0].close();
                        return null;
                    });
            Platform.exit();
        }
    }
}
