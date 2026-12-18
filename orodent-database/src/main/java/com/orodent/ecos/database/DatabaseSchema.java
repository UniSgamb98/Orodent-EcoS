package com.orodent.ecos.database;

import com.orodent.ecos.core.ConnectionProvider;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;

/** Applies the shared schema once on the HOST; CLIENT checks never modify it. */
public final class DatabaseSchema {
    public static final int CURRENT_VERSION = currentVersion();
    private static final String HISTORY = "ECOS_SCHEMA_HISTORY";
    private static final SchemaMigration BASELINE =
            new SchemaMigration(1, "Shared customers and sales baseline", "/database/schema.sql");
    private static final SchemaMigration DOMAINS =
            new SchemaMigration(
                    2,
                    "Separate ecosystem, master data and sales schemas",
                    "/database/migrations/V2__domain_schemas.sql");
    private static final SchemaMigration TON_PRODUCTS =
            new SchemaMigration(
                    3,
                    "TON technical product catalogue",
                    "/database/migrations/V3__ton_products.sql");
    private static final SchemaMigration TON_DOMAIN =
            new SchemaMigration(
                    4,
                    "TON versioned specifications, production, firing and documents",
                    "/database/migrations/V4__ton_domain.sql");
    private static final SchemaMigration TON_POWDER_COLORS =
            new SchemaMigration(
                    5, "TON powder colors", "/database/migrations/V5__ton_powder_colors.sql");
    private static final SchemaMigration TON_CATALOGUES =
            new SchemaMigration(
                    6,
                    "TON catalogue hierarchy and history",
                    "/database/migrations/V6__ton_catalogue_history.sql");
    private static final SchemaMigration COSTS_POWDER_PRICES =
            new SchemaMigration(
                    7,
                    "Costs manual powder prices and lot snapshots",
                    "/database/migrations/V7__costs_powder_prices.sql");
    private static final SchemaMigration COSTS_PRODUCT_PARAMETERS =
            new SchemaMigration(
                    8,
                    "Costs product transformation parameters",
                    "/database/migrations/V8__costs_product_parameters.sql");
    private static final SchemaMigration COSTS_STOCK =
            new SchemaMigration(
                    9,
                    "Costs minimum stock policies",
                    "/database/migrations/V9__costs_minimum_stock.sql");
    private static final SchemaMigration WAREHOUSE_ORDERS =
            new SchemaMigration(
                    10,
                    "Warehouse base totals and expected powder orders",
                    "/database/migrations/V10__warehouse_and_purchase_orders.sql");
    private static final SchemaMigration COST_SCENARIOS =
            new SchemaMigration(
                    11,
                    "Versioned cost scenarios and frozen bases",
                    "/database/migrations/V11__cost_scenarios.sql");
    private static final SchemaMigration TON_POWDER_SUPPLIER =
            new SchemaMigration(
                    12, "TON powder supplier", "/database/migrations/V12__ton_powder_supplier.sql");
    private static final SchemaMigration CRM =
            new SchemaMigration(
                    13,
                    "CRM leads, operators and commercial activity",
                    "/database/migrations/V13__crm.sql");
    private static final SchemaMigration CRM_OPERATORS =
            new SchemaMigration(
                    14,
                    "CRM operator management and removal of placeholder user",
                    "/database/migrations/V14__crm_operators.sql");
    private static final SchemaMigration TON_PRODUCTION_PLANS =
            new SchemaMigration(
                    15,
                    "TON requested production plans and frozen work documents",
                    "/database/migrations/V15__ton_production_plans.sql");
    private static final SchemaMigration TON_COMPOSITION_CHROMA =
            new SchemaMigration(
                    16,
                    "TON per-layer chroma inputs and tint ratios",
                    "/database/migrations/V16__ton_composition_chroma.sql");
    private static final SchemaMigration TON_DERIVED_COMPOSITION_CHROMA =
            new SchemaMigration(
                    17,
                    "TON derive chroma from saved recipe percentages",
                    "/database/migrations/V17__ton_derived_composition_chroma.sql");
    private static final SchemaMigration TON_EQUIPMENT =
            new SchemaMigration(
                    18,
                    "TON presses and moulds catalogues",
                    "/database/migrations/V18__ton_equipment_catalogues.sql");
    private static final SchemaMigration TON_MODEL_MOULDS =
            new SchemaMigration(
                    19,
                    "TON versioned model reference and admitted moulds",
                    "/database/migrations/V19__ton_model_moulds.sql");
    private static final SchemaMigration TON_MODEL_DIAMETERS =
            new SchemaMigration(
                    20,
                    "TON model configurations by nominal article diameter",
                    "/database/migrations/V20__ton_model_diameters.sql");
    private static final SchemaMigration TON_PRODUCT_SPECIFICATIONS =
            new SchemaMigration(
                    21,
                    "TON product-owned production specifications",
                    "/database/migrations/V21__ton_product_specifications.sql");
    private static final SchemaMigration SUPPLIERS =
            new SchemaMigration(
                    22,
                    "Shared supplier catalogue",
                    "/database/migrations/V22__supplier_catalogue.sql");
    private static final SchemaMigration AVAILABILITY =
            new SchemaMigration(
                    23,
                    "TON article availability snapshots",
                    "/database/migrations/V23__ton_availability.sql");
    private static final SchemaMigration CRM_AUDIT =
            new SchemaMigration(
                    24,
                    "Transactional CRM activity register",
                    "/database/migrations/V24__crm_audit.sql");
    private static final SchemaMigration AVAILABILITY_WAREHOUSES =
            new SchemaMigration(
                    25,
                    "TON availability by warehouse",
                    "/database/migrations/V25__availability_warehouses.sql");
    private static final SchemaMigration CUBATURE_RULES =
            new SchemaMigration(
                    26,
                    "TON cubature rules and production specification references",
                    "/database/migrations/V26__ton_cubature_rules.sql");
    private static final SchemaMigration CUBATURE_FORMULAS =
            new SchemaMigration(
                    27,
                    "Versioned cubature formulas and pinned specifications",
                    "/database/migrations/V27__cubature_formula_versions.sql");
    private static final SchemaMigration DISK_MARKING =
            new SchemaMigration(
                    28,
                    "Versioned disk marking templates",
                    "/database/migrations/V28__disk_marking_templates.sql");
    private static final SchemaMigration PRODUCED_DISCS =
            new SchemaMigration(
                    29,
                    "Produced discs and traceable furnace loads",
                    "/database/migrations/V29__produced_discs_and_furnace_loads.sql");
    private static final SchemaMigration CONFIRMED_OUTPUT =
            new SchemaMigration(
                    30,
                    "Confirm all production output atomically",
                    "/database/migrations/V30__confirm_production_output.sql");
    private static final SchemaMigration FIRING_PROGRAMS =
            new SchemaMigration(
                    31,
                    "Immutable revisions of firing programs",
                    "/database/migrations/V31__versioned_firing_programs.sql");
    private static final SchemaMigration FIRING_LOAD_PROGRAM =
            new SchemaMigration(
                    32,
                    "Load-specific firing temperature and exact program version",
                    "/database/migrations/V32__firing_load_program_temperature.sql");
    private static final SchemaMigration DISC_MEASUREMENTS =
            new SchemaMigration(
                    33,
                    "Resumable versioned readings per produced disc",
                    "/database/migrations/V33__resumable_disc_measurements.sql");
    private static final SchemaMigration LABELS =
            new SchemaMigration(
                    34,
                    "Versioned labels and article GTIN",
                    "/database/migrations/V34__versioned_labels_and_gtin.sql");
    private static final SchemaMigration SPECIFICATION_MARKING =
            new SchemaMigration(
                    35,
                    "Production specification marking snapshot",
                    "/database/migrations/V35__production_specification_marking.sql");
    private static final SchemaMigration TECHNICAL_HISTORY =
            new SchemaMigration(
                    36,
                    "Technical history, functional revisions and mould diameter versions",
                    "/database/migrations/V36__technical_history_and_revisions.sql");
    private static final SchemaMigration PRODUCT_VERSIONS =
            new SchemaMigration(
                    37,
                    "Unified product metadata and production versions",
                    "/database/migrations/V37__unified_product_versions.sql");
    private static final SchemaMigration DISC_TRACEABILITY =
            new SchemaMigration(
                    38,
                    "Frozen article states, lot disc numbers and immutable markings",
                    "/database/migrations/V38__disc_traceability.sql");
    private static final SchemaMigration CLARICOM =
            new SchemaMigration(
                    39,
                    "Claricom exports and confirmed markings",
                    "/database/migrations/V39__claricom_exports.sql");
    private static final SchemaMigration COMPOSITION_INPUTS =
            new SchemaMigration(
                    40,
                    "Preserve entered composition chroma and tint",
                    "/database/migrations/V40__composition_chroma_inputs.sql");
    private static final SchemaMigration COMPOSITION_GRAY_PPM =
            new SchemaMigration(
                    41,
                    "Per-layer grey powder contribution to ppm",
                    "/database/migrations/V41__composition_gray_ppm.sql");
    private static final List<SchemaMigration> MIGRATIONS =
            List.of(
                    BASELINE,
                    DOMAINS,
                    TON_PRODUCTS,
                    TON_DOMAIN,
                    TON_POWDER_COLORS,
                    TON_CATALOGUES,
                    COSTS_POWDER_PRICES,
                    COSTS_PRODUCT_PARAMETERS,
                    COSTS_STOCK,
                    WAREHOUSE_ORDERS,
                    COST_SCENARIOS,
                    TON_POWDER_SUPPLIER,
                    CRM,
                    CRM_OPERATORS,
                    TON_PRODUCTION_PLANS,
                    TON_COMPOSITION_CHROMA,
                    TON_DERIVED_COMPOSITION_CHROMA,
                    TON_EQUIPMENT,
                    TON_MODEL_MOULDS,
                    TON_MODEL_DIAMETERS,
                    TON_PRODUCT_SPECIFICATIONS,
                    SUPPLIERS,
                    AVAILABILITY,
                    CRM_AUDIT,
                    AVAILABILITY_WAREHOUSES,
                    CUBATURE_RULES,
                    CUBATURE_FORMULAS,
                    DISK_MARKING,
                    PRODUCED_DISCS,
                    CONFIRMED_OUTPUT,
                    FIRING_PROGRAMS,
                    FIRING_LOAD_PROGRAM,
                    DISC_MEASUREMENTS,
                    LABELS,
                    SPECIFICATION_MARKING,
                    TECHNICAL_HISTORY,
                    PRODUCT_VERSIONS,
                    DISC_TRACEABILITY,
                    CLARICOM,
                    COMPOSITION_INPUTS,
                    COMPOSITION_GRAY_PPM);
    static final String INCOMPATIBLE_SCHEMA = "XEC01";
    private static final List<Column> CUSTOMERS =
            List.of(
                    varchar("CODICE_CLIENTE", 50),
                    varchar("CODICE_ISO", 10),
                    varchar("CATEGORIA", 100),
                    varchar("LISTINO", 100),
                    varchar("AGENTE", 150),
                    varchar("TIPO_CLIENTE", 50),
                    varchar("RAGIONE_SOCIALE", 500),
                    timestamp("IMPORTATO_IL"));
    private static final List<Column> SALES =
            List.of(
                    identity("VENDITA_ID"),
                    varchar("SORGENTE", 30),
                    varchar("DOCUMENTO_ID", 100),
                    varchar("NUMERO_DOCUMENTO", 50),
                    column("NUMERO_RIGA", Types.INTEGER),
                    column("DATA_VENDITA", Types.DATE),
                    varchar("CODICE_CLIENTE", 50),
                    varchar("CODICE_PRODOTTO", 50),
                    varchar("DESCRIZIONE_PRODOTTO", 250),
                    varchar("CATEGORIA_PRODOTTO", 100),
                    decimal("QUANTITA", 15, 3),
                    decimal("PREZZO_UNITARIO", 15, 4),
                    decimal("SCONTO_PERCENTUALE", 7, 4),
                    decimal("SCONTO_IMPORTO", 15, 2),
                    decimal("IMPORTO_NETTO", 15, 2),
                    varchar("TIPO_OPERAZIONE", 20),
                    varchar("CANALE", 50),
                    varchar("AGENTE", 150),
                    timestamp("IMPORTATO_IL"));
    private static final List<Column> PRODUCTS =
            List.of(
                    identity("PRODOTTO_ID"),
                    varchar("CODICE", 50),
                    varchar("DESCRIZIONE", 200),
                    column("ATTIVO", Types.BOOLEAN),
                    column("VERSIONE_MODIFICA", Types.INTEGER),
                    timestamp("CREATO_IL"),
                    timestamp("AGGIORNATO_IL"));

    private final ConnectionProvider connectionProvider;

    private static int currentVersion() {
        try (var input = DatabaseSchema.class.getResourceAsStream("/database/version.properties")) {
            if (input == null)
                throw new IllegalStateException("Versione database non configurata.");
            Properties properties = new Properties();
            properties.load(input);
            int version = Integer.parseInt(properties.getProperty("current"));
            if (version < 1) throw new IllegalStateException("Versione database non valida.");
            return version;
        } catch (IOException | NumberFormatException failure) {
            throw new IllegalStateException("Impossibile leggere la versione database.", failure);
        }
    }

    public DatabaseSchema(ConnectionProvider connectionProvider) {
        this.connectionProvider = Objects.requireNonNull(connectionProvider, "connectionProvider");
    }

    /** Applies only pending immutable migrations, in a single transaction. */
    public void initialize() {
        initialize(connection -> null);
    }

    /** The HOST supplies a consistent backup; no schema writes precede this callback. */
    void initialize(ConnectionProvider.ConnectionWork<Void> beforeMigration) {
        connectionProvider.withConnection(
                connection -> {
                    int version = existingVersion(connection);
                    if (version < CURRENT_VERSION
                            && (version > 0
                                    || tableExists(connection, "APP", "CLIENTI")
                                    || tableExists(connection, "APP", "VENDITE_DETTAGLIO"))) {
                        beforeMigration.execute(connection);
                    }
                    return null;
                });
        connectionProvider.withTransaction(
                connection -> {
                    connection.setSchema("APP");
                    int version = existingVersion(connection);
                    if (version == CURRENT_VERSION) return null;
                    if (!tableExists(connection, "ECOS", HISTORY)) {
                        migrateLegacy(connection);
                        version = DOMAINS.version();
                    }
                    for (SchemaMigration migration : MIGRATIONS) {
                        if (migration.version() > version) {
                            migration.apply(connection, false);
                            if (migration.version() == WAREHOUSE_ORDERS.version())
                                WarehouseMigration.apply(connection);
                            if (migration.version() == TON_PRODUCT_SPECIFICATIONS.version())
                                ProductSpecificationMigration.apply(connection);
                            if (migration.version() == SUPPLIERS.version())
                                SupplierMigration.apply(connection);
                            if (migration.version() == CRM_AUDIT.version())
                                CrmAuditMigration.apply(connection);
                            if (migration.version() == AVAILABILITY_WAREHOUSES.version())
                                AvailabilityWarehouseMigration.apply(connection);
                            if (migration.version() == CONFIRMED_OUTPUT.version())
                                ProducedDiscs.upgradePrepared(connection);
                            if (migration.version() == DISC_TRACEABILITY.version())
                                DiscTraceability.migrate(connection);
                            if (migration.version() == TECHNICAL_HISTORY.version())
                                TechnicalHistoryMigration.apply(connection);
                            recordMigration(connection, "ECOS", migration);
                        }
                    }
                    verifyCompatible(connection);
                    return null;
                });
    }

    private static void migrateLegacy(Connection connection) throws SQLException {
        // A failed transaction rolls its DDL back. Pre-existing target tables need investigation,
        // rather than an implicit merge or replacement of either copy of the user's data.
        if (tableExists(connection, "ANAGRAFICHE", "CLIENTI")
                || tableExists(connection, "VENDITE", "VENDITE_DETTAGLIO")) {
            throw incompatible(
                    "Schemi di destinazione già presenti senza uno storico valido: migrazione"
                            + " annullata.");
        }
        if (tableExists(connection, "APP", HISTORY)) {
            verifyHistory(connection, "APP", 1);
            verifyTables(connection, "APP", "APP");
        } else {
            BASELINE.apply(connection, true);
            verifyTables(connection, "APP", "APP");
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate(
                        """
                        CREATE TABLE APP.ECOS_SCHEMA_HISTORY (
                            version INTEGER PRIMARY KEY,
                            description VARCHAR(200) NOT NULL,
                            checksum CHAR(64) NOT NULL,
                            applied_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                        )
                        """);
            }
            recordMigration(connection, "APP", BASELINE);
        }
        DOMAINS.apply(connection, false);
        DomainSchemaMigration.copyData(connection);
        recordMigration(connection, "ECOS", DOMAINS);
        verifyTables(connection, "ANAGRAFICHE", "VENDITE");
        DomainSchemaMigration.removeLegacyTables(connection);
    }

    private static int existingVersion(Connection connection) throws SQLException {
        if (tableExists(connection, "ECOS", HISTORY)) {
            int version;
            try (var statement = connection.createStatement();
                    var rows = statement.executeQuery("SELECT MAX(version) FROM ECOS." + HISTORY)) {
                rows.next();
                version = rows.getInt(1);
            }
            if (version < DOMAINS.version())
                throw incompatible("Storico migrazioni incompleto o non valido.");
            verifyHistory(connection, "ECOS", version);
            verifyTables(connection, "ANAGRAFICHE", "VENDITE");
            if (version >= TON_PRODUCTS.version())
                verifyColumns(connection, "TON", "PRODOTTI", PRODUCTS);
            if (version >= TON_DOMAIN.version()) TonSchema.verify(connection, version);
            if (version >= COSTS_POWDER_PRICES.version()) CostsSchema.verify(connection);
            if (version >= COSTS_PRODUCT_PARAMETERS.version())
                ProductCostsSchema.verify(connection);
            if (version >= COSTS_STOCK.version()) StockPolicySchema.verify(connection);
            if (version >= WAREHOUSE_ORDERS.version()) WarehouseSchema.verify(connection);
            if (version >= COST_SCENARIOS.version()) ScenarioSchema.verify(connection);
            if (version >= CRM.version()) CrmSchema.verify(connection);
            if (version >= CRM_OPERATORS.version()) CrmSchema.verifyOperators(connection);
            if (version >= TON_PRODUCTION_PLANS.version()) ProductionPlanSchema.verify(connection);
            if (version == TON_COMPOSITION_CHROMA.version())
                CompositionChromaSchema.verify(connection);
            if (version >= COMPOSITION_INPUTS.version())
                CompositionChromaSchema.verifyInputs(connection);
            if (version >= COMPOSITION_GRAY_PPM.version())
                CompositionChromaSchema.verifyGrayRule(connection);
            if (version >= TON_EQUIPMENT.version()) EquipmentSchema.verify(connection);
            if (version >= TON_MODEL_MOULDS.version()) ModelMouldSchema.verify(connection);
            if (version >= TON_MODEL_DIAMETERS.version()) ModelDiameterSchema.verify(connection);
            if (version >= TON_PRODUCT_SPECIFICATIONS.version())
                ProductSpecificationSchema.verify(connection);
            if (version >= SUPPLIERS.version()) SupplierSchema.verify(connection);
            if (version >= TECHNICAL_HISTORY.version()) TechnicalHistorySchema.verify(connection);
            if (version >= PRODUCT_VERSIONS.version()) ProductVersions.verifySchema(connection);
            if (version >= DISC_TRACEABILITY.version()) DiscTraceability.verifySchema(connection);
            if (version >= AVAILABILITY.version()) AvailabilitySchema.verify(connection);
            if (version >= CRM_AUDIT.version()) CrmAuditMigration.verify(connection);
            if (version >= AVAILABILITY_WAREHOUSES.version())
                AvailabilityWarehouseMigration.verify(connection);
            return version;
        }
        if (tableExists(connection, "APP", HISTORY)) {
            verifyHistory(connection, "APP", BASELINE.version());
            verifyTables(connection, "APP", "APP");
            return BASELINE.version();
        }
        return 0;
    }

    /** CLIENT probes never baseline or migrate a remote HOST. */
    public static void verifyCompatible(Connection connection) throws SQLException {
        if (!tableExists(connection, "ECOS", HISTORY)) {
            throw incompatible(
                    "Schema database "
                            + CURRENT_VERSION
                            + " richiesto: aggiornare e riavviare l'HOST.");
        }
        if (existingVersion(connection) != CURRENT_VERSION)
            throw incompatible(
                    "Schema database "
                            + CURRENT_VERSION
                            + " richiesto: aggiornare e riavviare l'HOST.");
    }

    private static void verifyHistory(Connection connection, String schema, int expectedVersion)
            throws SQLException {
        int expected = 1;
        try (Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(3);
            try (var rows =
                    statement.executeQuery(
                            "SELECT version, checksum FROM "
                                    + schema
                                    + "."
                                    + HISTORY
                                    + " ORDER BY version")) {
                while (rows.next()) {
                    int version = rows.getInt("version");
                    if (version > expectedVersion || version > CURRENT_VERSION) {
                        throw incompatible("Versione schema database non supportata: " + version);
                    }
                    if (version != expected || version < 1) {
                        throw incompatible("Storico migrazioni incompleto o non valido.");
                    }
                    if (!MIGRATIONS
                            .get(version - 1)
                            .checksum()
                            .equals(rows.getString("checksum"))) {
                        throw incompatible(
                                "La migrazione registrata non corrisponde alla versione"
                                        + " dell'applicazione.");
                    }
                    expected++;
                }
            }
        } catch (SQLException failure) {
            if (INCOMPATIBLE_SCHEMA.equals(failure.getSQLState())) throw failure;
            if (failure.getSQLState() != null && failure.getSQLState().startsWith("42")) {
                throw new SQLException(
                        "Struttura dello storico migrazioni non valida.",
                        INCOMPATIBLE_SCHEMA,
                        failure);
            }
            throw failure;
        }
        if (expected != expectedVersion + 1)
            throw incompatible("Storico migrazioni incompleto o non valido.");
    }

    private static void recordMigration(
            Connection connection, String schema, SchemaMigration migration) throws SQLException {
        try (var statement =
                connection.prepareStatement(
                        "INSERT INTO "
                                + schema
                                + "."
                                + HISTORY
                                + "(version, description, checksum) VALUES (?, ?, ?)")) {
            statement.setInt(1, migration.version());
            statement.setString(2, migration.description());
            statement.setString(3, migration.checksum());
            statement.executeUpdate();
        }
    }

    private static void verifyTables(
            Connection connection, String customersSchema, String salesSchema) throws SQLException {
        verifyColumns(connection, customersSchema, "CLIENTI", CUSTOMERS);
        verifyColumns(connection, salesSchema, "VENDITE_DETTAGLIO", SALES);
    }

    private static void verifyColumns(
            Connection connection, String schema, String table, List<Column> expected)
            throws SQLException {
        Map<String, Column> actual = new java.util.HashMap<>();
        try (var columns = connection.getMetaData().getColumns(null, schema, table, null)) {
            while (columns.next()) {
                actual.put(
                        columns.getString("COLUMN_NAME"),
                        new Column(
                                columns.getString("COLUMN_NAME"),
                                columns.getInt("DATA_TYPE"),
                                columns.getInt("COLUMN_SIZE"),
                                columns.getInt("DECIMAL_DIGITS"),
                                "YES".equals(columns.getString("IS_AUTOINCREMENT")),
                                columns.getString("COLUMN_DEF")));
            }
        }
        if ("APP".equals(schema) && actual.size() != expected.size()) {
            throw incompatible(
                    "Colonne legacy non previste in APP."
                            + table
                            + ": migrazione annullata per conservarne i dati.");
        }
        for (Column column : expected) {
            Column existing = actual.get(column.name());
            if (existing == null
                    || existing.type() != column.type()
                    || column.precision() > 0 && existing.precision() < column.precision()
                    || column.type() == Types.DECIMAL && existing.scale() != column.scale()
                    || column.autoIncrement() && !existing.autoIncrement()
                    || column.defaultExpression() != null
                            && !column.defaultExpression()
                                    .equals(normalizeExpression(existing.defaultExpression()))) {
                throw incompatible(
                        "Schema incompatibile: " + schema + "." + table + "." + column.name());
            }
        }
    }

    private static boolean tableExists(Connection connection, String schema, String table)
            throws SQLException {
        try (var tables =
                connection.getMetaData().getTables(null, schema, table, new String[] {"TABLE"})) {
            return tables.next();
        }
    }

    private static SQLException incompatible(String message) {
        return new SQLException(message, INCOMPATIBLE_SCHEMA);
    }

    private static Column column(String name, int type) {
        return new Column(name, type, 0, 0, false, null);
    }

    private static Column varchar(String name, int length) {
        return new Column(name, Types.VARCHAR, length, 0, false, null);
    }

    private static Column decimal(String name, int precision, int scale) {
        return new Column(name, Types.DECIMAL, precision, scale, false, null);
    }

    private static Column identity(String name) {
        return new Column(name, Types.BIGINT, 0, 0, true, null);
    }

    private static Column timestamp(String name) {
        return new Column(name, Types.TIMESTAMP, 0, 0, false, "CURRENT_TIMESTAMP");
    }

    private static String normalizeExpression(String expression) {
        return expression == null ? null : expression.trim().toUpperCase(Locale.ROOT);
    }

    private record Column(
            String name,
            int type,
            int precision,
            int scale,
            boolean autoIncrement,
            String defaultExpression) {}
}
