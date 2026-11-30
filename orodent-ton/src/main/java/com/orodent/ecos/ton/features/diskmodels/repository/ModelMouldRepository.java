package com.orodent.ecos.ton.features.diskmodels.repository;

import static com.orodent.ecos.ton.features.diskmodels.model.DiskModels.*;

import com.orodent.ecos.ton.features.equipment.model.Equipment.Kind;
import com.orodent.ecos.ton.features.equipment.repository.EquipmentRepository;

import java.sql.*;
import java.util.*;

/** Per-model snapshots stay independent of subsequent equipment edits. */
public final class ModelMouldRepository {
    private final Connection c;

    public ModelMouldRepository(Connection c) {
        this.c = c;
    }

    public List<Mould> choices() throws SQLException {
        var items = new ArrayList<Mould>();
        try (var q = c.createStatement();
                var r =
                        q.executeQuery(
                                "SELECT"
                                    + " m.stampo_id,m.versione_modifica,m.codice,m.nome,v.diametro_mm,v.stampo_versione_id,v.numero_versione"
                                    + " FROM TON.STAMPI m JOIN TON.STAMPO_VERSIONI v ON"
                                    + " v.stampo_id=m.stampo_id WHERE m.attivo=TRUE AND"
                                    + " v.stato='APPROVATA' AND NOT EXISTS (SELECT 1 FROM"
                                    + " TON.STAMPO_VERSIONI newer WHERE newer.stampo_id=v.stampo_id"
                                    + " AND newer.stato='APPROVATA' AND"
                                    + " newer.numero_versione>v.numero_versione) ORDER BY"
                                    + " m.codice")) {
            while (r.next()) items.add(map(r));
        }
        return List.copyOf(items);
    }

    static Mould map(ResultSet r) throws SQLException {
        return new Mould(
                r.getLong(1),
                r.getInt(2),
                r.getString(3),
                r.getString(4),
                r.getBigDecimal(5),
                r.getObject(6, Long.class),
                r.getObject(7, Integer.class));
    }

    /** Only new model drafts are pinned. Previously approved snapshots remain unchanged. */
    public Draft pin(Draft draft) throws SQLException {
        var groups = new ArrayList<DiameterGroup>();
        for (var group : draft.diameters()) {
            var admitted = new ArrayList<Mould>();
            for (var m : group.moulds().admitted()) admitted.add(pin(m));
            groups.add(
                    new DiameterGroup(
                            group.articleDiameter(),
                            group.grams(),
                            new Moulds(pin(group.moulds().reference()), admitted)));
        }
        return new Draft(
                draft.code(),
                draft.pressure(),
                draft.top(),
                draft.bottom(),
                draft.notes(),
                draft.layers(),
                draft.ranges(),
                groups);
    }

    private Mould pin(Mould m) throws SQLException {
        if (m.diameterVersionId() != null) return m;
        try (var q =
                c.prepareStatement(
                        "SELECT stampo_versione_id,numero_versione FROM TON.STAMPO_VERSIONI WHERE"
                                + " stampo_id=? AND stato='APPROVATA' ORDER BY numero_versione DESC"
                                + " FETCH FIRST ROW ONLY")) {
            q.setLong(1, m.id());
            try (var r = q.executeQuery()) {
                if (r.next())
                    return new Mould(
                            m.id(),
                            m.revision(),
                            m.code(),
                            m.name(),
                            m.diameter(),
                            r.getLong(1),
                            r.getInt(2));
            }
        }
        throw invalid(m.code() + ": approva prima una versione del diametro dello stampo.");
    }

    public Moulds load(long id) throws SQLException {
        var reference = rows("MODELLO_STAMPO_RIF", id);
        if (reference.isEmpty()) return null;
        return new Moulds(reference.getFirst(), rows("MODELLO_STAMPI_AMMESSI", id));
    }

    private List<Mould> rows(String table, long id) throws SQLException {
        var items = new ArrayList<Mould>();
        try (var q =
                c.prepareStatement(
                        "SELECT"
                            + " m.stampo_id,m.stampo_revisione,m.codice,m.nome,m.diametro_mm,m.stampo_versione_id,v.numero_versione"
                            + " FROM TON."
                                + table
                                + " m LEFT JOIN TON.STAMPO_VERSIONI v ON"
                                + " v.stampo_versione_id=m.stampo_versione_id WHERE m.modello_id=?"
                                + " ORDER BY m.stampo_id")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                while (r.next()) items.add(map(r));
            }
        }
        return items;
    }

    public void delete(long id) throws SQLException {
        for (String table : List.of("MODELLO_STAMPI_AMMESSI", "MODELLO_STAMPO_RIF"))
            try (var q = c.prepareStatement("DELETE FROM TON." + table + " WHERE modello_id=?")) {
                q.setLong(1, id);
                q.executeUpdate();
            }
    }

    public void insert(long id, Moulds moulds) throws SQLException {
        if (moulds == null) return;
        insert("MODELLO_STAMPO_RIF", id, List.of(moulds.reference()));
        insert("MODELLO_STAMPI_AMMESSI", id, moulds.admitted());
    }

    private void insert(String table, long id, List<Mould> entries) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO TON."
                                + table
                                + "(modello_id,stampo_id,stampo_revisione,codice,nome,diametro_mm,stampo_versione_id)"
                                + " VALUES (?,?,?,?,?,?,?)")) {
            for (var m : entries) {
                q.setLong(1, id);
                q.setLong(2, m.id());
                q.setInt(3, m.revision());
                q.setString(4, m.code());
                q.setString(5, m.name());
                q.setBigDecimal(6, m.diameter());
                q.setObject(7, m.diameterVersionId(), Types.BIGINT);
                q.addBatch();
            }
            q.executeBatch();
        }
    }

    public void validate(List<DiameterGroup> groups, boolean approve) throws SQLException {
        if (groups.isEmpty()) throw invalid("Configura almeno un diametro articolo.");
        var selected = new TreeMap<Long, Mould>();
        for (var group : groups)
            for (var m : group.moulds().all()) {
                var previous = selected.putIfAbsent(m.id(), m);
                if (previous != null
                        && (!Objects.equals(previous.diameterVersionId(), m.diameterVersionId())
                                || previous.diameter().compareTo(m.diameter()) != 0))
                    throw invalid(
                            m.code()
                                    + ": seleziona la stessa versione del diametro dello stampo nei"
                                    + " diversi diametri.");
            }
        var equipment = new EquipmentRepository(c);
        for (var m : selected.values()) {
            try (var q =
                    c.prepareStatement(
                            "UPDATE TON.STAMPI SET versione_modifica=versione_modifica WHERE"
                                    + " stampo_id=?")) {
                q.setLong(1, m.id());
                if (q.executeUpdate() != 1)
                    throw invalid("Uno stampo selezionato non è più disponibile.");
            }
            var actual = equipment.load(Kind.MOULDS, m.id());
            if (m.diameterVersionId() == null)
                throw invalid(m.code() + ": seleziona una versione approvata del diametro.");
            var version = com.orodent.ecos.database.MouldVersions.load(c, m.diameterVersionId());
            var latest =
                    com.orodent.ecos.database.MouldVersions.list(c, m.id()).stream()
                            .filter(v -> v.state().equals("APPROVATA"))
                            .findFirst()
                            .orElse(null);
            if (version.mouldId() != m.id()
                    || !version.state().equals("APPROVATA")
                    || !Objects.equals(version.number(), m.diameterVersion())
                    || version.diameter().compareTo(m.diameter()) != 0
                    || latest == null
                    || latest.id() != version.id())
                throw invalid(
                        m.code()
                                + ": diametro dello stampo aggiornato. Ricarica l’elenco"
                                + " e riseleziona la versione approvata.");
            if (approve && !actual.active())
                throw invalid(
                        m.code()
                                + ": stampo archiviato. Rimuovilo dalla selezione prima di"
                                + " approvare.");
        }
    }
}
