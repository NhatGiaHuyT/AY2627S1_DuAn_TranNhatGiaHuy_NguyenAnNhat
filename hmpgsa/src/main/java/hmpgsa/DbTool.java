package hmpgsa;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Helper to find out what is in the database before running experiments.
 *   java -cp "out:lib/*" hmpgsa.DbTool test
 *   java -cp "out:lib/*" hmpgsa.DbTool list
 *   java -cp "out:lib/*" hmpgsa.DbTool preview --db-table NAME [--limit 5]
 *   java -cp "out:lib/*" hmpgsa.DbTool export --db-table T --db-tx-col A --db-item-col B --db-save data/x.txt [--db-lower]
 * (Windows: use "out;lib/*".) Connection string from HMP_DB_URL.
 */
public final class DbTool {
    public static void main(String[] a) throws Exception {
        try { run(a); }
        catch (IllegalArgumentException | SQLException e) { System.err.println("error: " + e.getMessage()); System.exit(1); }
    }

    static void run(String[] a) throws Exception {
        if (a.length == 0) { System.err.println("commands: test | list | preview --db-table T | export --db-table T --db-tx-col A --db-item-col B --db-save FILE"); return; }
        Map<String, String> o = new LinkedHashMap<>();
        for (int i = 1; i < a.length; i++) if (a[i].startsWith("--")) o.put(a[i].substring(2), i + 1 < a.length && !a[i + 1].startsWith("--") ? a[++i] : "true");
        String uri = DbSource.uriFrom(o);
        System.err.println("connecting to " + DbSource.parseUri(uri) + " ...");
        try (Connection c = DbSource.open(uri)) {
            switch (a[0]) {
                case "test": print(c, "SELECT current_database() AS db, current_user AS usr, version() AS server", 1); break;
                case "list": list(c); break;
                case "preview": {
                    String t = o.get("db-table");
                    if (t == null) throw new IllegalArgumentException("--db-table required");
                    print(c, "SELECT * FROM " + DbSource.quote(t) + " LIMIT " + Integer.parseInt(o.getOrDefault("limit", "5")), 5);
                    break;
                }
                case "export": {
                    if (!o.containsKey("db-save")) throw new IllegalArgumentException("--db-save FILE required");
                    DbSource.Loaded l = DbSource.load(c, DbSource.queryFor(o), o.containsKey("db-lower"));
                    DbSource.saveSnapshot(l, java.nio.file.Paths.get(o.get("db-save")));
                    System.err.println(l.rows + " rows -> " + l.tx.length + " transactions saved to " + o.get("db-save")
                            + (l.names != null ? " (+ .map.tsv with " + l.names.length + " item names)" : ""));
                    break;
                }
                default: throw new IllegalArgumentException("unknown command " + a[0]);
            }
        }
    }

    static void list(Connection c) throws SQLException {
        Map<String, Long> est = new LinkedHashMap<>();
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(
                "SELECT n.nspname || '.' || r.relname, r.reltuples::bigint FROM pg_class r JOIN pg_namespace n ON n.oid = r.relnamespace "
              + "WHERE r.relkind IN ('r','p') AND n.nspname NOT IN ('pg_catalog','information_schema') ORDER BY 1")) {
            while (rs.next()) est.put(rs.getString(1), rs.getLong(2));
        }
        String last = null;
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(
                "SELECT table_schema || '.' || table_name, column_name, data_type FROM information_schema.columns "
              + "WHERE table_schema NOT IN ('pg_catalog','information_schema') ORDER BY table_schema, table_name, ordinal_position")) {
            while (rs.next()) {
                String t = rs.getString(1);
                if (!t.equals(last)) { System.out.printf("%n%s   (~%s rows)%n", t, est.containsKey(t) ? est.get(t) : "?"); last = t; }
                System.out.printf("    %-28s %s%n", rs.getString(2), rs.getString(3));
            }
        }
        if (last == null) System.out.println("no user tables visible to this role");
    }

    static void print(Connection c, String sql, int maxRows) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            ResultSetMetaData md = rs.getMetaData();
            StringBuilder h = new StringBuilder();
            for (int i = 1; i <= md.getColumnCount(); i++) h.append(md.getColumnLabel(i)).append(" [").append(md.getColumnTypeName(i)).append("]  ");
            System.out.println(h);
            int n = 0;
            while (rs.next() && n++ < maxRows) {
                StringBuilder r = new StringBuilder();
                for (int i = 1; i <= md.getColumnCount(); i++) { String v = String.valueOf(rs.getObject(i)); r.append(v.length() > 90 ? v.substring(0, 90) + "..." : v).append("  |  "); }
                System.out.println(r);
            }
        }
    }
}
