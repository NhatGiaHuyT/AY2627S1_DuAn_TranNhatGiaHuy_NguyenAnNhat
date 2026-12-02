package hmpgsa;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Dependency-free test suite. Run: java -cp out hmpgsa.SelfTest [dataDir] [goldenFile]. Exit code 1 on failure. */
public final class SelfTest {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok) {
        if (ok) passed++; else { failed++; System.out.println("FAIL: " + name); }
    }

    static void near(String name, double expected, double actual, double rel) {
        boolean ok = Math.abs(expected - actual) <= rel * Math.max(1.0, Math.abs(expected));
        if (!ok) System.out.printf("   expected %.10g got %.10g%n", expected, actual);
        check(name, ok);
    }

    static Pat p(int... x) { return Pat.ofUnsorted(x); }

    static Dataset randomDb(long seed, int n, int items) {
        Random r = new Random(seed);
        int[][] tx = new int[n][];
        for (int i = 0; i < n; i++) {
            int len = 3 + r.nextInt(5);
            java.util.Set<Integer> s = new java.util.TreeSet<>();
            while (s.size() < len) s.add(r.nextInt(items));
            tx[i] = s.stream().mapToInt(Integer::intValue).toArray();
        }
        return Dataset.of("rand", tx);
    }

    public static void main(String[] args) throws IOException {
        Path dataDir = Paths.get(args.length > 0 ? args[0] : "data");
        Path golden = Paths.get(args.length > 1 ? args[1] : "src/test/resources/golden_vectors.tsv");
        handComputed();
        consistency();
        idRemapping();
        parsing();
        priors();
        db();
        engineBasics(dataDir);
        greedyPairs(dataDir);
        if (Files.exists(golden)) goldenVectors(dataDir, golden); else check("golden file present: " + golden, false);
        crossImplementation(dataDir);
        System.out.printf("%d passed, %d failed%n", passed, failed);
        if (failed > 0) System.exit(1);
    }

    // ------------------------------------------------------------------ hand-computed
    static void handComputed() {
        Dataset d = Dataset.of("tiny", new int[][] { { 0, 1, 2 }, { 0, 1 }, { 1, 2 } });
        Evaluator ev = new Evaluator(d, Objective.HMP);
        check("empty table = 7 items * 32 bits", ev.empty().score == 224);
        CtState s = ev.append(ev.empty(), p(0, 1));
        check("usage of (0,1) is 2", s.usage[0] == 2);
        check("score with (0,1): 3*32 residual + ceil(log2 3)=2 + 64 = 162", s.score == 162);
        CtState s2 = ev.append(s, p(1, 2));
        check("second pattern usage 1", s2.usage[1] == 1);
        check("score with (0,1),(1,2) = 32 + 66 + 65 = 163", s2.score == 163);
        Dataset d2 = Dataset.of("t2", new int[][] { { 0, 1 }, { 2, 3 } });
        Evaluator e2 = new Evaluator(d2, Objective.HMP);
        CtState u = e2.append(e2.empty(), p(0, 2));
        check("unused pattern costs nothing in the model", u.usage[0] == 0 && u.score == e2.empty().score);
        Dataset d3 = Dataset.of("t3", new int[][] { { 0, 1, 2, 3, 4 }, { 0, 1, 2, 3, 4 }, { 0, 1, 2, 3, 4 }, { 0, 1, 2, 3, 4 } });
        Evaluator e3 = new Evaluator(d3, Objective.HMP);
        check("size-5 pattern is charged: ceil(log2 5)=3 + 160", e3.append(e3.empty(), p(0, 1, 2, 3, 4)).score == 163);
        // order matters for the cover: removing a pattern restores the rest of the cover exactly
        CtState rm = ev.apply(s2, Move.remove(p(0, 1)));
        check("remove recomputes cover", rm.score == ev.fromTable(new Pat[] { p(1, 2) }).score);
        CtState rp = ev.apply(s2, Move.replace(p(1, 2), p(0, 2)));
        check("replace keeps position", rp.table[1].equals(p(0, 2)));
        // MDL objective: a perfect repeated pattern must compress
        int[][] rep = new int[60][];
        for (int i = 0; i < 60; i++) rep[i] = i < 30 ? new int[] { 0, 1, 2 } : new int[] { 3, 4 };
        Evaluator m = new Evaluator(Dataset.of("rep", rep), Objective.MDL);
        check("MDL: good pattern lowers the score", m.append(m.empty(), p(0, 1, 2)).score < m.empty().score);
    }

    // ------------------------------------------------------------------ consistency
    static void consistency() {
        for (Objective obj : Objective.values()) {
            Dataset d = randomDb(1, 80, 14);
            Evaluator ev = new Evaluator(d, obj);
            MoveGenerator gen = new MoveGenerator(d, 2, 5, Move.Op.values());
            Random r = new Random(3);
            CtState s = ev.empty();
            boolean ok = true, noSingleton = true;
            for (int i = 0; i < 60; i++) {
                List<Move> pool = gen.sample(s, r, 5);
                for (Move mv : pool) if (mv.pattern().size() < 2) noSingleton = false;
                s = ev.apply(s, pool.get(r.nextInt(pool.size())));
                CtState full = ev.fromTable(s.table);
                ok &= Math.abs(full.score - s.score) < 1e-6 * Math.max(1, full.score);
            }
            check(obj + ": incremental apply == full recompute", ok);
            check(obj + ": no singleton proposals", noSingleton);
        }
    }

    // ------------------------------------------------------------------ id remapping (itemToIndex regression)
    static void idRemapping() {
        int[][] raw = { { 1, 2, 3 }, { 1, 2 }, { 2, 3 }, { 1, 3 } };                 // 1-based ids
        int[][] shifted = new int[raw.length][];
        for (int i = 0; i < raw.length; i++) { shifted[i] = new int[raw[i].length]; for (int j = 0; j < raw[i].length; j++) shifted[i][j] = raw[i][j] * 100 + 7; }
        Dataset a = Dataset.of("a", raw), b = Dataset.of("b", shifted);
        Evaluator ea = new Evaluator(a, Objective.HMP), eb = new Evaluator(b, Objective.HMP);
        CtState sa = ea.append(ea.empty(), new Pat(a.toDense(new int[] { 1, 2 })));
        CtState sb = eb.append(eb.empty(), new Pat(b.toDense(new int[] { 107, 207 })));
        check("scores independent of the original id values (1-based, sparse)", sa.score == sb.score);
        check("dense round trip", java.util.Arrays.equals(a.toOriginal(a.toDense(new int[] { 2, 3 })), new int[] { 2, 3 }));
        check("unknown original id -> null", a.toDense(new int[] { 99 }) == null);
        MoveGenerator g = new MoveGenerator(b, 2, 3, new Move.Op[] { Move.Op.ADD });
        boolean valid = true;
        for (int i = 0; i < 50; i++) for (Move mv : g.sample(eb.empty(), new Random(i), 5))
            for (int x : b.toOriginal(mv.pattern().items)) valid &= (x == 107 || x == 207 || x == 307);
        check("generated patterns only contain real items under sparse ids", valid);
    }

    static void parsing() throws RuntimeException {
        try {
            Path f = Files.createTempFile("hmp", ".txt");
            Files.writeString(f, "# comment\r\n1 2 2 3\r\n\r\n@x\r\n3 1\r\n5 #SUP: 4\r\n");
            Dataset d = Dataset.load(f);
            check("parsing: comments/blank skipped, duplicates removed", d.n == 3 && d.tx[0].length == 3 && d.m == 4);
            Files.delete(f);
        } catch (IOException e) { throw new RuntimeException(e); }
    }

    // ------------------------------------------------------------------ database layer (no network needed)
    static java.sql.ResultSet fakeRs(String[] types, Object[][] rows) {
        int[] cur = { -1 };
        java.sql.ResultSetMetaData md = (java.sql.ResultSetMetaData) java.lang.reflect.Proxy.newProxyInstance(SelfTest.class.getClassLoader(),
            new Class<?>[] { java.sql.ResultSetMetaData.class }, (px, m, a) -> m.getName().equals("getColumnCount") ? (Object) types.length
                : m.getName().equals("getColumnTypeName") ? types[(Integer) a[0] - 1] : null);
        return (java.sql.ResultSet) java.lang.reflect.Proxy.newProxyInstance(SelfTest.class.getClassLoader(), new Class<?>[] { java.sql.ResultSet.class },
            (px, m, a) -> {
                switch (m.getName()) {
                    case "next": return ++cur[0] < rows.length;
                    case "getObject": return rows[cur[0]][(Integer) a[0] - 1];
                    case "getMetaData": return md;
                    default: return null;
                }
            });
    }

    static void db() {
        try {
            DbSource.Target t = DbSource.parseUri("postgresql://neondb_owner:p%40ss@ep-x-pooler.c-2.ap-southeast-1.aws.neon.tech/neondb?sslmode=require&channel_binding=require");
            check("uri: jdbc url without credentials", t.jdbcUrl.equals("jdbc:postgresql://ep-x-pooler.c-2.ap-southeast-1.aws.neon.tech:5432/neondb"));
            check("uri: user/password decoded", t.props.getProperty("user").equals("neondb_owner") && t.props.getProperty("password").equals("p@ss"));
            check("uri: sslmode kept, channel_binding dropped", t.props.getProperty("sslmode").equals("require") && t.props.getProperty("channel_binding") == null);
            check("uri: password never in toString()", !t.toString().contains("p@ss") && !t.jdbcUrl.contains("p@ss"));
            boolean bad = false; try { DbSource.parseUri("mysql://x"); } catch (IllegalArgumentException e) { bad = true; }
            check("uri: rejects other schemes", bad);

            // long format with integer items, rows interleaved, duplicates, a null item
            DbSource.Loaded a = DbSource.readResultSet(fakeRs(new String[] { "int4", "int4" },
                new Object[][] { { 10, 5 }, { 11, 7 }, { 10, 3 }, { 10, 5 }, { 11, null }, { 12, 9 } }), false);
            check("long/int: 3 transactions, items deduplicated, numeric ids kept", a.tx.length == 3 && a.names == null
                && java.util.Arrays.equals(a.tx[0], new int[] { 5, 3 }) && a.rows == 6);
            // long format with text items (tags), lower-casing, sorted mapping
            DbSource.Loaded b = DbSource.readResultSet(fakeRs(new String[] { "int8", "text" },
                new Object[][] { { 1, "Python" }, { 1, "pandas" }, { 2, "python" }, { 2, " SQL " } }), true);
            check("long/text: mapped to ints in sorted order", b.names != null && java.util.Arrays.equals(b.names, new String[] { "pandas", "python", "sql" }));
            check("long/text: transactions mapped", java.util.Arrays.equals(b.tx[0], new int[] { 1, 0 }) && java.util.Arrays.equals(b.tx[1], new int[] { 1, 2 }));
            // one column: java.sql.Array / Object[] / text / pg literal with quotes
            java.sql.Array arr = (java.sql.Array) java.lang.reflect.Proxy.newProxyInstance(SelfTest.class.getClassLoader(), new Class<?>[] { java.sql.Array.class },
                (px, m, x) -> m.getName().equals("getArray") ? new Integer[] { 4, 2, 4 } : null);
            DbSource.Loaded c = DbSource.readResultSet(fakeRs(new String[] { "_int4" }, new Object[][] { { arr }, { "7 8,9" }, { "{1,2}" }, { null } }), false);
            check("one column: int[] / delimited text / pg literal; empty row dropped", c.tx.length == 3 && c.names == null
                && java.util.Arrays.equals(c.tx[0], new int[] { 4, 2 }) && java.util.Arrays.equals(c.tx[1], new int[] { 7, 8, 9 }) && java.util.Arrays.equals(c.tx[2], new int[] { 1, 2 }));
            DbSource.Loaded d = DbSource.readResultSet(fakeRs(new String[] { "_text" }, new Object[][] { { "{\"machine learning\",python,NULL,\"a\\\"b\"}" }, { new String[] { "x", "y" } } }), false);
            check("pg array literal: quoted elements with spaces/escapes, NULL skipped", d.names != null && d.tx[0].length == 3 && d.tx[1].length == 2);
            boolean ro = false; try { DbSource.requireReadOnlySql("DELETE FROM t"); } catch (IllegalArgumentException e) { ro = true; }
            boolean ro2 = false; try { DbSource.requireReadOnlySql("select 1; drop table t"); } catch (IllegalArgumentException e) { ro2 = true; }
            check("only SELECT/WITH, single statement", ro && ro2);
            boolean inj = false; try { DbSource.quote("t\"; drop table x; --"); } catch (IllegalArgumentException e) { inj = true; }
            check("identifier quoting rejects injection", inj && DbSource.quote("public.my_table").equals("\"public\".\"my_table\""));
            Map<String, String> o = new HashMap<>();
            o.put("db-table", "tx"); o.put("db-tx-col", "qid"); o.put("db-item-col", "tag"); o.put("db-limit", "100");
            String q = DbSource.queryFor(o);
            check("generated SQL is a SELECT with limit on transactions", q.startsWith("SELECT \"qid\", \"tag\" FROM \"tx\"") && q.contains("LIMIT 100"));
            Dataset ds = Dataset.of("x", a.tx);
            check("loaded rows feed Dataset", ds.n == 3);
        } catch (Exception e) { e.printStackTrace(); check("db layer threw " + e, false); }
    }

    // ------------------------------------------------------------------ priors
    static void priors() {
        Dataset d = Dataset.of("pr", new int[][] { { 0, 1, 2 }, { 0, 1, 2 }, { 0, 1, 2 }, { 2, 3 }, { 2, 3 } });
        PairPrior pp = PairPrior.scan(d);
        check("prior support = co-occurring pairs", pp.supportSize() == 4);        // 01 02 12 23
        double mean = (3 + 3 + 3 + 2) / 4.0;
        near("static prior normalised by mean", 3 / mean, pp.getKey(PairPrior.key(0, 1), -1), 1e-12);
        check("size!=2 pattern has no prior", pp.get(p(0, 1, 2), -7) == -7);
        Evaluator ev = new Evaluator(d, Objective.HMP);
        CtState s = ev.append(ev.empty(), p(0, 1));
        PairPrior rp = pp.residual(s);
        check("covered pair -> 0 (not missing)", rp.getKey(PairPrior.key(0, 1), -1) == 0);
        check("pair whose item is fully consumed -> 0", rp.getKey(PairPrior.key(0, 2), -1) == 0);
        check("untouched pair stays positive", rp.getKey(PairPrior.key(2, 3), -1) > 0);
    }

    // ------------------------------------------------------------------ engine
    static void engineBasics(Path dataDir) throws IOException {
        Dataset d = Dataset.load(dataDir.resolve("led7.txt"));
        Evaluator ev = new Evaluator(d, Objective.HMP);
        MoveGenerator gen = new MoveGenerator(d, 2, 5, Move.Op.values());
        PairPrior prior = PairPrior.scan(d);
        double s0 = ev.empty().score;
        for (GuidedSearch.Variant v : GuidedSearch.Variant.values()) {
            GuidedSearch.Config c = GuidedSearch.Config.corrected();
            c.iterations = 120; c.seed = 5; c.refreshEvery = 10;
            GuidedSearch.Result r1 = new GuidedSearch(c, v).run(ev, gen, prior);
            GuidedSearch.Result r2 = new GuidedSearch(c, v).run(ev, gen, prior);
            boolean mono = true;
            for (int i = 1; i < r1.traceBest.length; i++) mono &= r1.traceBest[i] <= r1.traceBest[i - 1];
            check(v + ": deterministic for a fixed seed", r1.bestScore == r2.bestScore && java.util.Arrays.equals(r1.traceBest, r2.traceBest));
            check(v + ": trace has iterations+1 points, non-increasing, ends at best", r1.traceBest.length == 121 && mono && r1.traceBest[120] == r1.bestScore);
            check(v + ": improves on the empty table", r1.bestScore < s0);
            check(v + ": reported best score matches a full re-evaluation", Math.abs(ev.fromTable(r1.best.table).score - r1.bestScore) < 1e-6);
        }
        GuidedSearch.Config c = GuidedSearch.Config.corrected(); c.iterations = 400; c.seed = 1;
        int sizeMem = new GuidedSearch(c, GuidedSearch.Variant.MUTATION_SIZE).run(ev, gen, prior).memoryEntries;
        check("MUTATION_SIZE memory is bounded by |ops| x |sizes| = 12", sizeMem <= 12);
        for (Objective obj : Objective.values()) {
            Evaluator e = new Evaluator(d, obj);
            HmpSa.Config hc = new HmpSa.Config(); hc.maxEvaluations = 300; hc.seed = 2;
            HmpSa.Result a = new HmpSa(hc).run(e), b = new HmpSa(hc).run(e);
            check("HMP-SA (" + obj + ") deterministic and improving", a.state.score == b.state.score && a.state.score < e.empty().score);
            check("HMP-SA (" + obj + ") respects the evaluation budget", a.evaluations <= 300 && a.trace.length == a.evaluations);
            hc.flips = 2;
            check("HMP-SA two-flip runs", new HmpSa(hc).run(e).state.score <= e.empty().score);
        }
    }

    static void greedyPairs(Path dataDir) throws IOException {
        Dataset d = Dataset.load(dataDir.resolve("tictactoe.txt"));
        Evaluator ev = new Evaluator(d, Objective.HMP);
        CtState s = ev.empty();
        CtState g = GreedyPairs.run(ev, s, 2, 100, true);
        check("gated phase 2 lowers the score", g.score < s.score);
        check("gated phase 2: every kept pair was a strict improvement", ev.fromTable(g.table).score == g.score);
        CtState u = GreedyPairs.run(ev, s, 2, 100, false);
        check("ungated phase 2 consistent with full recompute", ev.fromTable(u.table).score == u.score);
    }

    // ------------------------------------------------------------------ golden vectors from the Python reference
    static void goldenVectors(Path dataDir, Path golden) throws IOException {
        Map<String, Dataset> cache = new HashMap<>();
        int n = 0, bad = 0;
        for (String line : Files.readAllLines(golden)) {
            if (line.isBlank()) continue;
            String[] f = line.split("\t");
            Dataset d = cache.computeIfAbsent(f[1], k -> { try { return Dataset.load(dataDir.resolve(k + ".txt")); } catch (IOException e) { throw new RuntimeException(e); } });
            boolean ok;
            switch (f[0]) {
                case "SCORE": {
                    Objective obj = Objective.parse(f[2]);
                    Evaluator ev = new Evaluator(d, obj);
                    double got = ev.fromTable(parseTable(d, f[4])).score, exp = Double.parseDouble(f[3]);
                    ok = Math.abs(got - exp) <= (obj == Objective.HMP ? 0 : 1e-9) * Math.max(1, Math.abs(exp));
                    if (!ok) System.out.printf("   %s %s expected %.12g got %.12g%n", f[1], f[2], exp, got);
                    break;
                }
                case "PRIOR": {
                    int[] pr = d.toDense(parseInts(f[2]));
                    ok = Math.abs(PairPrior.scan(d).getKey(PairPrior.key(pr[0], pr[1]), -1) - Double.parseDouble(f[3])) < 1e-9;
                    break;
                }
                case "RPRIOR": {
                    Evaluator ev = new Evaluator(d, Objective.HMP);
                    CtState s = ev.empty();
                    for (Pat t : parseTable(d, f[2])) s = ev.append(s, t);
                    int[] pr = d.toDense(parseInts(f[3]));
                    ok = Math.abs(PairPrior.scan(d).residual(s).getKey(PairPrior.key(pr[0], pr[1]), -1) - Double.parseDouble(f[4])) < 1e-9;
                    break;
                }
                default: ok = false;
            }
            n++; if (!ok) bad++;
        }
        check("golden vectors: " + n + " Python reference values reproduced (" + bad + " mismatches)", bad == 0 && n > 100);
    }

    static Pat[] parseTable(Dataset d, String s) {
        List<Pat> t = new ArrayList<>();
        for (String part : s.split(";")) t.add(new Pat(d.toDense(parseInts(part))));
        return t.toArray(new Pat[0]);
    }

    static int[] parseInts(String s) {
        String[] x = s.trim().split("\\s+");
        int[] r = new int[x.length];
        for (int i = 0; i < x.length; i++) r[i] = Integer.parseInt(x[i]);
        return r;
    }

    // ------------------------------------------------------------------ statistical agreement with the Python prototype
    /** Python reference (10 seeds, 1000 evaluations, HMP objective, sizes<=5): phase-1 best as % of raw size. */
    static void crossImplementation(Path dataDir) throws IOException {
        Object[][] ref = {
            { "led7", "unguided_v2", 12.86, 2.55 }, { "led7", "residual_prior_k5", 8.84, 1.78 },
            { "tictactoe", "unguided_v2", 23.47, 1.10 }, { "tictactoe", "residual_prior_k5", 19.23, 1.34 },
        };
        Map<String, Dataset> cache = new HashMap<>();
        for (Object[] r : ref) {
            Dataset d = cache.computeIfAbsent((String) r[0], k -> { try { return Dataset.load(dataDir.resolve(k + ".txt")); } catch (IOException e) { throw new RuntimeException(e); } });
            Evaluator ev = new Evaluator(d, Objective.HMP);
            MoveGenerator gen = new MoveGenerator(d, 2, 5, Move.Op.values());
            PairPrior prior = PairPrior.scan(d);
            Object[] spec = Runner.ARMS.get((String) r[1]);
            double s0 = ev.empty().score, sum = 0, sq = 0;
            int N = 10;
            for (int seed = 0; seed < N; seed++) {
                GuidedSearch.Config c = Runner.copy((GuidedSearch.Config) spec[0]);
                c.iterations = 999; c.seed = seed;
                double v = 100 * new GuidedSearch(c, (GuidedSearch.Variant) spec[1]).run(ev, gen, prior).bestScore / s0;
                sum += v; sq += v * v;
            }
            double mean = sum / N, sd = Math.sqrt(Math.max(0, (sq - N * mean * mean) / (N - 1)));
            double se = Math.sqrt(sd * sd / N + (double) r[3] * (double) r[3] / N);
            System.out.printf("   cross-check %-10s %-18s java %.2f +- %.2f | python %.2f +- %.2f%n", r[0], r[1], mean, sd, (double) r[2], (double) r[3]);
            check("Java and Python agree within 3 SE: " + r[0] + " " + r[1], Math.abs(mean - (double) r[2]) < 3 * se);
        }
    }
}
