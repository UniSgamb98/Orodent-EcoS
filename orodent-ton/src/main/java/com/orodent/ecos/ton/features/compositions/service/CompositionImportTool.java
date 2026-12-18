package com.orodent.ecos.ton.features.compositions.service;

import static com.orodent.ecos.ton.features.compositions.model.Compositions.*;

import com.google.gson.*;
import com.orodent.ecos.database.*;
import com.orodent.ecos.ton.features.compositions.repository.CompositionRepository;

import java.math.BigDecimal;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** Read-only preparation by default. Writes go through the application's atomic import service. */
public final class CompositionImportTool {
    private CompositionImportTool() {}

    public static List<Draft> prepare(Connection c, String source) throws SQLException {
        if (source.length() > 2_000_000) throw invalid("File ricette troppo grande.");
        var root = JsonParser.parseString(source).getAsJsonObject();
        if (root.get("format").getAsInt() != 1) throw invalid("Formato ricette non supportato.");
        var recipes = array(root, "recipes");
        if (recipes.isEmpty() || recipes.size() > 100)
            throw invalid("Inserisci da 1 a 100 ricette.");
        var repo = new CompositionRepository(c);
        var powders = new TreeMap<String, PowderRef>();
        for (var powder : repo.choices("", 0, Integer.MAX_VALUE).rows())
            if (powders.put(key(powder.code()), powder) != null)
                throw invalid("Codice polvere ambiguo: " + powder.code());
        var result = new ArrayList<Draft>();
        var products = new HashSet<Long>();
        for (var element : recipes) {
            var recipe = element.getAsJsonObject();
            String line = text(recipe, "line"), name = text(recipe, "product");
            if (recipe.has("whiteValuesVerified")
                    && !recipe.get("whiteValuesVerified").getAsBoolean())
                throw invalid(name + ": i decimali delle bianche non sono ancora confermati.");
            long product = product(c, line, name);
            if (!products.add(product)) throw invalid("Ricetta duplicata per " + name);
            if (!repo.product(product).available())
                throw invalid(name + ": prodotto o linea inattivi/incompleti.");
            boolean grayIncluded =
                    switch (text(recipe, "grayTreatment")) {
                        case "subtract_gray_from_ppm" -> true;
                        case "add_gray_separately" -> false;
                        default -> throw invalid(name + ": regola delle grigie non riconosciuta.");
                    };
            String prefix = text(recipe, "powderPrefixToRemove");
            var layers = new ArrayList<Layer>();
            for (var item : array(recipe, "layers")) {
                var layer = item.getAsJsonObject();
                int number = layer.get("number").getAsInt();
                var parts = new ArrayList<ChromaPart>();
                parts(parts, layer, "white", ChromaGroup.BIANCA, prefix, powders);
                parts(parts, layer, "gray", ChromaGroup.GRIGIA, prefix, powders);
                parts(parts, layer, "tints", ChromaGroup.CROMATICA, prefix, powders);
                var chroma = new Chroma(decimal(layer, "ppm"), parts, grayIncluded);
                var calculation = CompositionChroma.calculate(chroma, 4);
                var ingredients = calculation.ingredients();
                var positive = new HashSet<Long>();
                ingredients.forEach(i -> positive.add(i.powderRevisionId()));
                var tints = new TreeMap<Long, BigDecimal>();
                parts.stream()
                        .filter(
                                p ->
                                        p.group() == ChromaGroup.CROMATICA
                                                && positive.contains(p.powderRevisionId()))
                        .forEach(p -> tints.put(p.powderRevisionId(), p.value()));
                layers.add(
                        new Layer(
                                number,
                                "",
                                ingredients,
                                new ChromaInputs(chroma.ppm(), tints, grayIncluded)));
            }
            var draft = new Draft(product, "Importazione ricetta Excel", layers);
            draft.requireApprovable();
            var versions = repo.versions(product, 0, 1).rows();
            if (repo.hasDraft(product)
                    && (versions.isEmpty()
                            || !repo.load(versions.getFirst().id()).data().layers().equals(layers)))
                throw invalid(
                        name
                                + ": esiste già una bozza differente; conservarla o risolverla"
                                + " prima dell'importazione.");
            result.add(draft);
        }
        return List.copyOf(result);
    }

    private static long product(Connection c, String line, String name) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT p.prodotto_id FROM TON.PRODOTTI p JOIN TON.LINEE l ON"
                            + " l.linea_id=p.linea_id WHERE UPPER(TRIM(l.nome))=? AND"
                            + " UPPER(TRIM(p.descrizione))=?")) {
            q.setString(1, key(line));
            q.setString(2, key(name));
            try (var r = q.executeQuery()) {
                if (!r.next()) throw invalid("Prodotto non trovato: " + line + " / " + name);
                long id = r.getLong(1);
                if (r.next()) throw invalid("Prodotto ambiguo: " + line + " / " + name);
                return id;
            }
        }
    }

    private static void parts(
            List<ChromaPart> target,
            JsonObject layer,
            String field,
            ChromaGroup group,
            String prefix,
            Map<String, PowderRef> powders) {
        for (var element : array(layer, field)) {
            var row = element.getAsJsonObject();
            String source = text(row, "code"), normalized = source;
            if (!prefix.isEmpty() && source.startsWith(prefix))
                normalized = source.substring(prefix.length());
            var exact = powders.get(key(source));
            var alias = powders.get(key(normalized));
            if (exact != null && alias != null && exact.id() != alias.id())
                throw invalid("Corrispondenza ambigua: " + source + " / " + normalized);
            var powder = exact != null ? exact : alias;
            if (powder == null)
                throw invalid(
                        "Manca una versione approvata attiva della polvere "
                                + source
                                + " ("
                                + normalized
                                + ").");
            if (CompositionChroma.group(powder) != group)
                throw invalid(
                        "Colore della polvere incompatibile con la ricetta: " + powder.code());
            target.add(new ChromaPart(powder.id(), group, decimal(row, "percent")));
        }
    }

    private static String key(String value) {
        return value.strip().toUpperCase(Locale.ROOT);
    }

    private static String text(JsonObject object, String field) {
        if (!object.has(field) || !object.get(field).isJsonPrimitive())
            throw invalid("Campo mancante: " + field);
        return object.get(field).getAsString().strip();
    }

    private static BigDecimal decimal(JsonObject object, String field) {
        return new BigDecimal(text(object, field).replace(',', '.'));
    }

    private static JsonArray array(JsonObject object, String field) {
        if (!object.has(field) || !object.get(field).isJsonArray())
            throw invalid("Elenco mancante: " + field);
        return object.getAsJsonArray(field);
    }

    private static void report(Connection c, List<Draft> drafts) throws SQLException {
        var repo = new CompositionRepository(c);
        System.out.println("ANTEPRIMA - Nessuna scrittura sul database");
        for (var draft : drafts) {
            System.out.println("\n" + repo.product(draft.productId()).label());
            var refs = repo.powders(CompositionService.references(draft));
            for (var layer : draft.layers()) {
                System.out.printf(
                        "  Strato %d: %s ppm; grigie %s nei ppm; totale %s%%%n",
                        layer.number(),
                        layer.chroma().ppm().toPlainString(),
                        layer.chroma().grayIncluded() ? "incluse" : "NON incluse",
                        layer.total().toPlainString());
                for (var ingredient : layer.ingredients()) {
                    var powder = refs.get(ingredient.powderRevisionId());
                    var tint = layer.chroma().tints().get(powder.id());
                    System.out.printf(
                            "    %s v%d [id %d]: %s%%%s%n",
                            powder.code(),
                            powder.number(),
                            powder.id(),
                            ingredient.mass().toPlainString(),
                            tint == null ? "" : " - tinta " + tint.toPlainString() + "%");
                }
            }
        }
        System.out.println(
                "\nRicette: "
                        + drafts.size()
                        + "; strati: "
                        + drafts.stream().mapToInt(d -> d.layers().size()).sum());
    }

    public static void main(String[] args) {
        try {
            Path file = null;
            String host = "127.0.0.1";
            int port = 1528;
            boolean apply = false;
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--file" -> file = Path.of(args[++i]);
                    case "--host" -> host = args[++i];
                    case "--port" -> port = Integer.parseInt(args[++i]);
                    case "--apply" -> apply = true;
                    default -> throw invalid("Argomento non riconosciuto: " + args[i]);
                }
            }
            if (file == null || Files.size(file) > 2_000_000)
                throw invalid("Specificare --file con il JSON delle ricette (massimo 2 MB).");
            var db = DerbyClient.forHost(InetAddress.getByName(host), port, 5000);
            var identity = db.verify(); // Read-only: never initializes or migrates a remote DB.
            System.out.println("Database HOST " + host + ":" + port + " - identita " + identity);
            String source = Files.readString(file, StandardCharsets.UTF_8);
            var drafts =
                    db.withTransaction(
                            c -> {
                                c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                                c.setReadOnly(true);
                                TechnicalApprovals.readLock(c);
                                var result = prepare(c, source);
                                report(c, result);
                                return result;
                            });
            if (!apply) {
                System.out.println("\nPer creare le bozze eseguire nuovamente con --apply.");
                return;
            }
            var result = new CompositionService(db, Runnable::run).importDrafts(drafts).join();
            System.out.println(
                    "\nImportazione completata: "
                            + result.created().size()
                            + " nuove bozze, "
                            + result.unchanged().size()
                            + " ricette gia presenti e identiche.");
            System.out.println("In EcoS: Dati tecnici > Composizioni > Aggiorna.");
        } catch (Exception failure) {
            Throwable cause = failure;
            while (cause instanceof java.util.concurrent.CompletionException
                    && cause.getCause() != null) cause = cause.getCause();
            System.err.println("Importazione non completata: " + cause.getMessage());
            System.exit(1);
        }
    }
}
