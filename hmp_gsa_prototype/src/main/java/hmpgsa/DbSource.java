package hmpgsa;

import java.io.BufferedWriter;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Read-only PostgreSQL (e.g. Neon) source for transaction data.
 *
 * Connection string: environment variable HMP_DB_URL (or DATABASE_URL, or --db-url), in the usual form
 *   postgresql://user:password@host/dbname?sslmode=require
 * It is never written to disk or printed. Requires the PostgreSQL JDBC driver jar on the classpath (lib/, see
 * scripts/get_driver.*). The connection is read-only and only SELECT/WITH queries are accepted.
 *
 * Supported result shapes (detected from the result, so the same code handles different table layouts):
 *   - two or more columns  : (transaction id, item)  one row per item  ("long" format, extra columns ignored)
 *   - one column           : one row per transaction holding a list of items: a PostgreSQL array (int[] / text[]),
 *                            an array literal {a,b,"c d"}, or a text of items separated by space , ; |
 * Items that are all non-negative integers are used as they are; otherwise distinct strings are mapped to ints
 * 0..k-1 in sorted order and the mapping is kept (written next to a saved snapshot).
 */
public final class DbSource {
    private DbSource() {}

    public static final class Loaded {
        public final int[][] tx;
        public final String[] names;   // names[id] when items were text, else null
        public final long rows;
        Loaded(int[][] tx, String[] names, long rows) { this.tx = tx; this.names = names; this.rows = rows; }
    }

    public static final class Target {
        public final String jdbcUrl, host, db;
        public final Properties props;
        Target(String jdbcUrl, String host, String db, Properties props) { this.jdbcUrl = jdbcUrl; this.host = host; this.db = db; this.props = props; }
        @Override public String toString() { return jdbcUrl + " (user=" + props.getProperty("user") + ")"; }   // never prints the password
    }

    // ------------------------------------------------------------------ connection
    public static Target parseUri(String uri) {
        String u = uri == null ? "" : uri.trim();
        String rest;
        if (u.startsWith("postgresql://")) rest = u.substring("postgresql://".length());
        else if (u.startsWith("postgres://")) rest = u.substring("postgres://".length());
        else throw new IllegalArgumentException("connection string must look like postgresql://user:password@host/dbname?sslmode=require");
        String query = "";
        int q = rest.indexOf('?');
        if (q >= 0) { query = rest.substring(q + 1); rest = rest.substring(0, q); }
        String user = null, pass = null;
        int at = rest.lastIndexOf('@');
        if (at >= 0) {
            String ui = rest.substring(0, at);
            rest = rest.substring(at + 1);
            int c = ui.indexOf(':');
            if (c >= 0) { user = dec(ui.substring(0, c)); pass = dec(ui.substring(c + 1)); } else user = dec(ui);
        }
        int slash = rest.indexOf('/');
        String hostPort = slash >= 0 ? rest.substring(0, slash) : rest;
        String db = slash >= 0 && slash + 1 < rest.length() ? dec(rest.substring(slash + 1)) : "postgres";
        String host = hostPort; int port = 5432;
        int colon = hostPort.lastIndexOf(':');
        if (colon >= 0) { host = hostPort.substring(0, colon); port = Integer.parseInt(hostPort.substring(colon + 1)); }
        Properties p = new Properties();
        if (user != null) p.setProperty("user", user);
        if (pass != null) p.setProperty("password", pass);
        p.setProperty("sslmode", "require");
        p.setProperty("prepareThreshold", "0");      // safe with PgBouncer-style poolers (Neon "-pooler" hosts)
        p.setProperty("connectTimeout", "20");
        p.setProperty("ApplicationName", "hmpgsa");
        if (!query.isEmpty()) for (String kv : query.split("&")) {
            int e = kv.indexOf('=');
            if (e <= 0) continue;
            String k = dec(kv.substring(0, e)), v = dec(kv.substring(e + 1));
            if (k.equalsIgnoreCase("channel_binding")) continue;   // not a JDBC URL property; TLS + SCRAM are still used
            p.setProperty(k, v);
        }
        return new Target("jdbc:postgresql://" + host + ":" + port + "/" + db, host, db, p);
    }

    private static String dec(String s) { return URLDecoder.decode(s, StandardCharsets.UTF_8); }

    public static String uriFrom(Map<String, String> opts) {
        String u = opts.get("db-url");
        if (u == null) u = System.getenv("HMP_DB_URL");
        if (u == null) u = System.getenv("DATABASE_URL");
        if (u == null || u.isBlank()) throw new IllegalArgumentException(
            "No database connection string. Set it once in your shell, then run again:\n"
          + "  PowerShell:  $env:HMP_DB_URL = \"postgresql://USER:PASSWORD@HOST/DBNAME?sslmode=require\"\n"
          + "  bash/zsh:    export HMP_DB_URL='postgresql://USER:PASSWORD@HOST/DBNAME?sslmode=require'");
        return u;
    }

    public static Connection open(String uri) throws SQLException {
        Target t = parseUri(uri);
        try { Class.forName("org.postgresql.Driver"); }
        catch (ClassNotFoundException e) {
            throw new SQLException("PostgreSQL JDBC driver not found. Run scripts/get_driver.sh (or get_driver.ps1) once, "
                    + "then start Java with the classpath \"out:lib/*\" (Windows: \"out;lib/*\").");
        }
        Connection c = DriverManager.getConnection(t.jdbcUrl, t.props);
        c.setReadOnly(true);
        return c;
    }

    // ------------------------------------------------------------------ queries
    private static final Pattern IDENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)?");

    static String quote(String ident) {
        if (!IDENT.matcher(ident).matches()) throw new IllegalArgumentException("invalid table/column name: " + ident);
        StringBuilder sb = new StringBuilder();
        for (String part : ident.split("\\.")) { if (sb.length() > 0) sb.append('.'); sb.append('"').append(part).append('"'); }
        return sb.toString();
    }

    static void requireReadOnlySql(String sql) {
        String s = sql.trim().toLowerCase(Locale.ROOT);
        if (!(s.startsWith("select") || s.startsWith("with"))) throw new IllegalArgumentException("only SELECT/WITH queries are allowed");
        if (s.contains(";") && s.indexOf(';') < s.length() - 1) throw new IllegalArgumentException("a single statement is expected");
    }

    /** SQL for the --db-table options: long format when an item column is given with a tx column, else one column per row. */
    public static String queryFor(Map<String, String> o) {
        if (o.containsKey("db-query")) { requireReadOnlySql(o.get("db-query")); return o.get("db-query").trim().replaceAll(";\\s*$", ""); }
        String table = o.get("db-table");
        String tx = o.get("db-tx-col"), item = o.get("db-item-col");
        if (item == null) throw new IllegalArgumentException("with --db-table give --db-item-col (and --db-tx-col for one-row-per-item tables). "
                + "Run 'java -cp \"out:lib/*\" hmpgsa.DbTool list' to see the tables and columns.");
        String limit = o.get("db-limit");
        if (tx == null) return "SELECT " + quote(item) + " FROM " + quote(table) + (limit != null ? " LIMIT " + Long.parseLong(limit) : "");
        String base = "SELECT " + quote(tx) + ", " + quote(item) + " FROM " + quote(table);
        if (limit == null) return base + " ORDER BY " + quote(tx);
        return base + " WHERE " + quote(tx) + " IN (SELECT DISTINCT " + quote(tx) + " FROM " + quote(table) + " ORDER BY " + quote(tx)
                + " LIMIT " + Long.parseLong(limit) + ") ORDER BY " + quote(tx);
    }

    public static Loaded load(Connection c, String sql, boolean lower) throws SQLException {
        requireReadOnlySql(sql);
        c.setAutoCommit(false);                              // lets the driver stream rows with a cursor
        try (Statement st = c.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {
            st.setFetchSize(20000);
            try (ResultSet rs = st.executeQuery(sql)) { return readResultSet(rs, lower); }
        } finally { c.rollback(); }
    }

    /** Dataset from CLI options (--db-table/--db-query ...). Optionally saves a snapshot (--db-save FILE). */
    public static Dataset loadDataset(Map<String, String> o) throws SQLException, IOException {
        String sql = queryFor(o);
        boolean lower = o.containsKey("db-lower");
        Loaded l;
        try (Connection c = open(uriFrom(o))) { l = load(c, sql, lower); }
        String name = o.getOrDefault("name", o.getOrDefault("db-table", "db").replaceAll("[^A-Za-z0-9_]", "_"));
        System.err.printf(Locale.ROOT, "database: %d rows -> %d transactions (%s items)%n", l.rows, l.tx.length, l.names == null ? "integer" : "text->int mapped");
        if (o.containsKey("db-save")) { saveSnapshot(l, Paths.get(o.get("db-save"))); System.err.println("snapshot saved: " + o.get("db-save")); }
        return Dataset.of(name, l.tx);
    }

    public static void saveSnapshot(Loaded l, Path file) throws IOException {
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            for (int[] t : l.tx) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < t.length; i++) { if (i > 0) sb.append(' '); sb.append(t[i]); }
                w.write(sb.toString()); w.newLine();
            }
        }
        if (l.names != null) {
            Path map = Paths.get(file.toString().replaceAll("\\.[^.\\\\/]*$", "") + ".map.tsv");
            try (BufferedWriter w = Files.newBufferedWriter(map, StandardCharsets.UTF_8)) {
                for (int i = 0; i < l.names.length; i++) { w.write(i + "\t" + l.names[i]); w.newLine(); }
            }
        }
    }

    // ------------------------------------------------------------------ result handling (pure, unit-tested)
    public static Loaded readResultSet(ResultSet rs, boolean lower) throws SQLException {
        ResultSetMetaData md = rs.getMetaData();
        int nc = md.getColumnCount();
        if (nc < 1) throw new SQLException("query returned no columns");
        long rows = 0;
        List<List<String>> txs = new ArrayList<>();
        if (nc >= 2) {
            Map<String, List<String>> groups = new LinkedHashMap<>();
            while (rs.next()) {
                rows++;
                Object t = rs.getObject(1), it = rs.getObject(2);
                if (t == null || it == null) continue;
                groups.computeIfAbsent(String.valueOf(t), k -> new ArrayList<>()).add(norm(String.valueOf(it), lower));
            }
            txs.addAll(groups.values());
        } else {
            while (rs.next()) { rows++; txs.add(tokens(rs.getObject(1), lower)); }
        }
        return finish(txs, rows);
    }

    static Loaded finish(List<List<String>> rawTxs, long rows) {
        List<List<String>> txs = new ArrayList<>();
        boolean numeric = true;
        for (List<String> t : rawTxs) {
            List<String> u = new ArrayList<>(new LinkedHashSet<>(t));
            u.removeIf(String::isEmpty);
            if (u.isEmpty()) continue;
            txs.add(u);
            if (numeric) for (String s : u) if (!isInt(s)) { numeric = false; break; }
        }
        int[][] out = new int[txs.size()][];
        String[] names = null;
        if (numeric) {
            for (int i = 0; i < out.length; i++) { out[i] = txs.get(i).stream().mapToInt(Integer::parseInt).toArray(); }
        } else {
            TreeSet<String> all = new TreeSet<>();
            for (List<String> t : txs) all.addAll(t);
            names = all.toArray(new String[0]);
            Map<String, Integer> id = new java.util.HashMap<>();
            for (int i = 0; i < names.length; i++) id.put(names[i], i);
            for (int i = 0; i < out.length; i++) out[i] = txs.get(i).stream().mapToInt(id::get).toArray();
        }
        return new Loaded(out, names, rows);
    }

    private static boolean isInt(String s) {
        if (s.isEmpty() || s.length() > 10) return false;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) < '0' || s.charAt(i) > '9') return false;
        return Long.parseLong(s) <= Integer.MAX_VALUE;
    }

    private static String norm(String s, boolean lower) { s = s.trim(); return lower ? s.toLowerCase(Locale.ROOT) : s; }

    static List<String> tokens(Object v, boolean lower) throws SQLException {
        List<String> out = new ArrayList<>();
        if (v == null) return out;
        Object arr = v;
        if (v instanceof java.sql.Array a) arr = a.getArray();
        if (arr instanceof Object[] oa) { for (Object x : oa) if (x != null) out.add(norm(String.valueOf(x), lower)); return out; }
        if (arr instanceof int[] ia) { for (int x : ia) out.add(Integer.toString(x)); return out; }
        if (arr instanceof long[] la) { for (long x : la) out.add(Long.toString(x)); return out; }
        String s = String.valueOf(arr).trim();
        if (s.startsWith("{") && s.endsWith("}")) return parsePgArray(s.substring(1, s.length() - 1), lower);
        s = s.replaceAll("^[\\[(]|[\\])]$", "").replace("\"", "").replace("'", "");
        for (String p : s.split("[\\s,;|]+")) if (!p.isEmpty()) out.add(norm(p, lower));
        return out;
    }

    /** Body of a PostgreSQL array literal: elements separated by commas, optionally "quoted" with backslash escapes. */
    static List<String> parsePgArray(String body, boolean lower) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQ = false, wasQuoted = false;
        for (int i = 0; i < body.length(); i++) {
            char ch = body.charAt(i);
            if (inQ) {
                if (ch == '\\' && i + 1 < body.length()) cur.append(body.charAt(++i));
                else if (ch == '"') inQ = false;
                else cur.append(ch);
            } else if (ch == '"') { inQ = true; wasQuoted = true; }
            else if (ch == ',') { addElem(out, cur, wasQuoted, lower); cur.setLength(0); wasQuoted = false; }
            else cur.append(ch);
        }
        addElem(out, cur, wasQuoted, lower);
        return out;
    }

    private static void addElem(List<String> out, StringBuilder cur, boolean wasQuoted, boolean lower) {
        String s = cur.toString();
        if (!wasQuoted) { s = s.trim(); if (s.equalsIgnoreCase("NULL")) return; }
        if (!s.isEmpty()) out.add(norm(s, lower));
    }
}
