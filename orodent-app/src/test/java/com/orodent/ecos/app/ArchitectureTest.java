package com.orodent.ecos.app;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.source.tree.*;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.file.*;
import java.util.*;

import javax.tools.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

/** Local source-level boundaries, using the JDK parser rather than matching comments or text. */
class ArchitectureTest {
    private static final String APP = "orodent-app", LAUNCHER = "orodent-launcher";
    private static final Set<String> HIDDEN =
            Set.of(
                    "com.orodent.ecos.database.repository.impl",
                    "com.orodent.ecos.database.csv",
                    "com.orodent.ecos.database.discovery");
    private static final Set<String> JDBC_METHODS =
            Set.of(
                    "prepareStatement",
                    "prepareCall",
                    "createStatement",
                    "executeQuery",
                    "executeUpdate",
                    "executeLargeUpdate",
                    "executeBatch",
                    "executeLargeBatch",
                    "withConnection",
                    "withTransaction");

    @Test
    void productionSourcesRespectModuleAndLayerBoundaries() throws Exception {
        Path root = root();
        var paths = new ArrayList<Path>();
        try (var modules = Files.list(root)) {
            for (var module : modules.sorted().toList()) {
                var source = module.resolve("src/main/java");
                if (!Files.isDirectory(source)) continue;
                try (var files = Files.walk(source)) {
                    paths.addAll(
                            files.filter(p -> p.toString().endsWith(".java")).sorted().toList());
                }
            }
        }
        assertFalse(paths.isEmpty(), "No production sources found");
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "Architecture checks require a JDK, as does the Maven build");
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        try (var files = compiler.getStandardFileManager(diagnostics, null, null)) {
            var task =
                    (JavacTask)
                            compiler.getTask(
                                    null,
                                    files,
                                    diagnostics,
                                    List.of("-proc:none"),
                                    null,
                                    files.getJavaFileObjectsFromPaths(paths));
            var sources = new ArrayList<CompilationUnitTree>();
            task.parse().forEach(sources::add);
            assertTrue(
                    diagnostics.getDiagnostics().stream()
                            .noneMatch(d -> d.getKind() == Diagnostic.Kind.ERROR),
                    () -> diagnostics.getDiagnostics().toString());
            var appTypes = new HashSet<String>();
            for (var source : sources) {
                Path path = Path.of(source.getSourceFile().toUri());
                if (!root.relativize(path).getName(0).toString().equals(APP)
                        || source.getPackageName() == null) continue;
                for (var type : source.getTypeDecls())
                    if (type instanceof ClassTree declared)
                        appTypes.add(source.getPackageName() + "." + declared.getSimpleName());
            }
            var violations = new TreeSet<String>();
            for (var source : sources) {
                Path path = root.relativize(Path.of(source.getSourceFile().toUri()));
                violations.addAll(violations(path, source, appTypes));
            }
            assertTrue(violations.isEmpty(), () -> String.join("\n", violations));
        }
    }

    @Test
    void featurePomsDoNotDependOnTheApplication() throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var violations = new ArrayList<String>();
        try (var modules = Files.list(root())) {
            for (var module : modules.sorted().toList()) {
                String name = module.getFileName().toString();
                Path pom = module.resolve("pom.xml");
                if (name.equals(APP) || !Files.isRegularFile(pom)) continue;
                var dependencies =
                        factory.newDocumentBuilder()
                                .parse(pom.toFile())
                                .getElementsByTagName("dependency");
                for (int i = 0; i < dependencies.getLength(); i++) {
                    var dependency = (org.w3c.dom.Element) dependencies.item(i);
                    if (!value(dependency, "artifactId").equals(APP)
                            || value(dependency, "scope").equals("test")) continue;
                    if (name.equals(LAUNCHER) && value(dependency, "scope").equals("runtime"))
                        continue;
                    violations.add(
                            name
                                    + ": dependency on orodent-app (launcher assembly may use"
                                    + " runtime only)");
                }
            }
        }
        assertTrue(violations.isEmpty(), () -> String.join("\n", violations));
    }

    @Test
    void catchesImportsQualifiedReferencesAndJdbcCallsButIgnoresTextAndComments() throws Exception {
        assertFalse(
                sample(
                                "orodent-costi",
                                "com.example",
                                "import javafx.scene.layout.VBox; class Helper { void save() {"
                                    + " service.withTransaction(null); } }",
                                Set.of())
                        .isEmpty());
        assertFalse(
                sample(
                                "orodent-ton",
                                "com.example.view",
                                "import java.sql.*; class Screen {}",
                                Set.of())
                        .isEmpty());
        assertFalse(
                sample(
                                "orodent-ton",
                                "com.example",
                                "class ScreenView { void run(java.sql.Connection c) throws"
                                        + " Exception { c.prepareStatement(\"SELECT 1\"); } }",
                                Set.of())
                        .isEmpty());
        assertFalse(
                sample(
                                "orodent-ton",
                                "com.example.controller",
                                "class Screen { void save() { service.withTransaction(null); } }",
                                Set.of())
                        .isEmpty());
        assertFalse(
                sample(
                                "orodent-ton",
                                "com.example.service",
                                "class Service { void run() {"
                                        + " javafx.application.Platform.runLater(null); } }",
                                Set.of())
                        .isEmpty());
        assertFalse(
                sample(
                                "orodent-ton",
                                "com.example",
                                "import static com.example.MainApp.open; class Feature {}",
                                Set.of("com.example.MainApp"))
                        .isEmpty());
        assertFalse(
                sample(
                                "orodent-ton",
                                "com.example",
                                "class Feature { Object value = com.example.MainApp.VALUE; }",
                                Set.of("com.example.MainApp"))
                        .isEmpty());
        assertFalse(
                sample(
                                "orodent-ton",
                                "com.example",
                                "import com.orodent.ecos.database.repository.impl.*; class Feature"
                                        + " {}",
                                Set.of())
                        .isEmpty());
        assertTrue(
                sample(
                                "orodent-ton",
                                "com.example.view",
                                "class Screen { String hint = \"prepareStatement and"
                                    + " java.sql.Connection\"; /* javafx.application.Platform */ }",
                                Set.of())
                        .isEmpty());
        assertTrue(
                sample(
                                "orodent-ton",
                                "com.example.repository",
                                "import java.sql.Connection; class Repository {}",
                                Set.of())
                        .isEmpty());
    }

    @Test
    void sqlValuesAndErrorsDoNotCountAsDatabaseAccess() throws Exception {
        assertTrue(
                sample(
                                "orodent-ton",
                                "com.example.view",
                                "import java.sql.SQLException; class Screen { java.sql.Timestamp"
                                        + " when; }",
                                Set.of())
                        .isEmpty());
    }

    private static Set<String> violations(
            Path path, CompilationUnitTree source, Set<String> appTypes) {
        String module = path.getName(0).toString();
        String pkg = Objects.toString(source.getPackageName(), "");
        boolean ui =
                pkg.matches(".*\\.(view|controller)(\\..*)?")
                        || source.getImports().stream()
                                .anyMatch(
                                        i ->
                                                i.getQualifiedIdentifier()
                                                        .toString()
                                                        .startsWith("javafx."))
                        || source.getTypeDecls().stream()
                                .anyMatch(
                                        type ->
                                                type instanceof ClassTree declared
                                                        && declared.getSimpleName()
                                                                .toString()
                                                                .matches(
                                                                        ".*(View|Controller|Editor|Pane|Dialog)"));
        boolean logic = pkg.matches(".*\\.(service|repository|model|dto)(\\..*)?");
        var violations = new TreeSet<String>();
        new TreeScanner<Void, Void>() {
            void check(String reference) {
                if (ui
                        && (reference.startsWith("java.sql.") || reference.startsWith("javax.sql."))
                        && !reference.matches(
                                "java\\.sql\\.(Date|Time|Timestamp|[A-Za-z]*Exception|SQLWarning)(\\..*)?"))
                    report("JDBC belongs in repositories/services: " + reference);
                if (logic && reference.startsWith("javafx."))
                    report("JavaFX belongs in the UI: " + reference);
                if (!module.equals(APP)
                        && appTypes.stream()
                                .anyMatch(
                                        type ->
                                                reference.equals(type)
                                                        || reference.startsWith(type + ".")
                                                        || reference.equals(
                                                                type.substring(
                                                                                0,
                                                                                type.lastIndexOf(
                                                                                        '.'))
                                                                        + ".*")))
                    report("Modules cannot use application internals: " + reference);
                if (!module.equals("orodent-database")
                        && HIDDEN.stream().anyMatch(p -> reference.startsWith(p + ".")))
                    report("Database implementation is internal: " + reference);
            }

            void report(String message) {
                violations.add(path + ": " + message);
            }

            @Override
            public Void visitImport(ImportTree tree, Void ignored) {
                check(tree.getQualifiedIdentifier().toString());
                return super.visitImport(tree, ignored);
            }

            @Override
            public Void visitMemberSelect(MemberSelectTree tree, Void ignored) {
                check(tree.toString());
                return super.visitMemberSelect(tree, ignored);
            }

            @Override
            public Void visitMethodInvocation(MethodInvocationTree tree, Void ignored) {
                String name =
                        tree.getMethodSelect() instanceof MemberSelectTree member
                                ? member.getIdentifier().toString()
                                : tree.getMethodSelect().toString();
                if (ui && JDBC_METHODS.contains(name))
                    report("Database calls belong in services/repositories: " + name);
                return super.visitMethodInvocation(tree, ignored);
            }

            @Override
            public Void visitExports(ExportsTree tree, Void ignored) {
                String name = tree.getPackageName().toString();
                if (name.endsWith(".impl") || HIDDEN.contains(name))
                    report("Do not export implementation packages: " + name);
                return super.visitExports(tree, ignored);
            }

            @Override
            public Void visitRequires(RequiresTree tree, Void ignored) {
                if (!module.equals(APP)
                        && tree.getModuleName().toString().equals("com.orodent.ecos.app"))
                    report("Production code cannot require the application module");
                return super.visitRequires(tree, ignored);
            }
        }.scan(source, null);
        return violations;
    }

    private static Set<String> sample(String module, String pkg, String body, Set<String> appTypes)
            throws Exception {
        var compiler = ToolProvider.getSystemJavaCompiler();
        var input =
                new SimpleJavaFileObject(
                        URI.create("string:///Sample.java"), JavaFileObject.Kind.SOURCE) {
                    @Override
                    public CharSequence getCharContent(boolean ignoreErrors) {
                        return "package " + pkg + ";\n" + body;
                    }
                };
        try (var files = compiler.getStandardFileManager(null, null, null)) {
            var task =
                    (JavacTask)
                            compiler.getTask(
                                    null, files, null, List.of("-proc:none"), null, List.of(input));
            return violations(
                    Path.of(module, "Sample.java"), task.parse().iterator().next(), appTypes);
        }
    }

    private static String value(org.w3c.dom.Element parent, String tag) {
        var nodes = parent.getElementsByTagName(tag);
        return nodes.getLength() == 0 ? "" : nodes.item(0).getTextContent().strip();
    }

    private static Path root() {
        Path path = Path.of("").toAbsolutePath();
        while (path != null && !Files.isDirectory(path.resolve(APP))) path = path.getParent();
        return Objects.requireNonNull(path, "Run architecture checks from this Maven repository");
    }
}
