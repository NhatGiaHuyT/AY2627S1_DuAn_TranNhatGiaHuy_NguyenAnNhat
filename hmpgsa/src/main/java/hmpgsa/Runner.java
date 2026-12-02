package hmpgsa;

import java.io.BufferedWriter;
import java.io.IOException;
import java.util.Locale;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Command line experiment runner. One JSON object per run (same schema as the Python prototype's runs.jsonl, so the
 * analysis scripts work on both).
 *
 * java -cp out hmpgsa.Runner --data data/led7.txt --arm unguided_v2,residual_prior_k5,hmp_sa --seeds 0-9 --evals 1000
 *      [--objective hmp|mdl] [--maxsize 5] [--phase2 none|gated|ungated] [--out results/led7.jsonl]
 */
public final class Runner {

    /** Named experiment arms (names match the Python prototype). */
    static final Map<String, Object[]> ARMS = new LinkedHashMap<>();
    static {
        GuidedSearch.Config legacy = GuidedSearch.Config.legacy();
        GuidedSearch.Config corrected = GuidedSearch.Config.corrected();
        GuidedSearch.Variant[] v = GuidedSearch.Variant.values();
        ARMS.put("hmp_sa", new Object[] { null, null });
        ARMS.put("unguided_legacy", new Object[] { legacy, GuidedSearch.Variant.UNGUIDED });
        ARMS.put("prior_only_legacy", new Object[] { legacy, GuidedSearch.Variant.PRIOR_ONLY });
        ARMS.put("A_legacy", new Object[] { legacy, GuidedSearch.Variant.SUCCESSFUL_FEATURE });
        ARMS.put("B_legacy", new Object[] { legacy, GuidedSearch.Variant.GOOD_SOLUTION_FREQUENCY });
        ARMS.put("C_legacy", new Object[] { legacy, GuidedSearch.Variant.MUTATION_FEATURE });
        GuidedSearch.Config relOnly = GuidedSearch.Config.legacy();
        relOnly.temperatureStart = 0.001; relOnly.temperatureEnd = 2e-5; relOnly.relativeTemperature = true;
        ARMS.put("unguided_v2", new Object[] { relOnly, GuidedSearch.Variant.UNGUIDED });
        ARMS.put("prior_only_v2", new Object[] { corrected, GuidedSearch.Variant.PRIOR_ONLY });
        ARMS.put("A_v2", new Object[] { corrected, GuidedSearch.Variant.SUCCESSFUL_FEATURE });
        ARMS.put("B_v2", new Object[] { corrected, GuidedSearch.Variant.GOOD_SOLUTION_FREQUENCY });
        ARMS.put("C_v2", new Object[] { corrected, GuidedSearch.Variant.MUTATION_FEATURE });
        ARMS.put("C_item_v2", new Object[] { corrected, GuidedSearch.Variant.MUTATION_ITEM });
        ARMS.put("C_size_v2", new Object[] { corrected, GuidedSearch.Variant.MUTATION_SIZE });
        GuidedSearch.Config k5 = GuidedSearch.Config.corrected(); k5.refreshEvery = 5;
        GuidedSearch.Config k25 = GuidedSearch.Config.corrected(); k25.refreshEvery = 25;
        ARMS.put("residual_prior_k5", new Object[] { k5, GuidedSearch.Variant.RESIDUAL_PRIOR });
        ARMS.put("residual_prior_k25", new Object[] { k25, GuidedSearch.Variant.RESIDUAL_PRIOR });
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> o = parse(args);
        boolean fromDb = o.containsKey("db-table") || o.containsKey("db-query");
        if (o.containsKey("help") || (!o.containsKey("data") && !fromDb)) { usage(); return; }
        Dataset d;
        try { d = fromDb ? DbSource.loadDataset(o) : Dataset.load(Paths.get(o.get("data"))); }
        catch (IllegalArgumentException | java.sql.SQLException e) { System.err.println("error: " + e.getMessage()); System.exit(1); return; }
        String name = o.getOrDefault("name", d.name);
        Objective obj = Objective.parse(o.getOrDefault("objective", "hmp"));
        int evals = Integer.parseInt(o.getOrDefault("evals", "1000"));
        int maxSize = Integer.parseInt(o.getOrDefault("maxsize", "5"));
        String phase2 = o.getOrDefault("phase2", "none");
        int pairMin = Integer.parseInt(o.getOrDefault("pairmin", "2"));
        int pairMax = Integer.parseInt(o.getOrDefault("pairmax", "200"));
        int flips = Integer.parseInt(o.getOrDefault("flips", "1"));
        List<String> arms = o.getOrDefault("arm", "all").equals("all")
                ? new ArrayList<>(ARMS.keySet()) : Arrays.asList(o.get("arm").split(","));
        long[] seeds = parseSeeds(o.getOrDefault("seeds", "0"));
        List<Move.Op> opList = new ArrayList<>();
        for (String s : o.getOrDefault("ops", "add,remove,replace").split(","))
            opList.add(Move.Op.valueOf(s.trim().toUpperCase(Locale.ROOT)));

        Evaluator ev = new Evaluator(d, obj);
        MoveGenerator gen = new MoveGenerator(d, 2, maxSize, opList.toArray(new Move.Op[0]));
        PairPrior prior = null;

        BufferedWriter out = null, tables = null;
        if (o.containsKey("out")) {
            Path p = Paths.get(o.get("out"));
            if (p.getParent() != null) Files.createDirectories(p.getParent());
            out = Files.newBufferedWriter(p, StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                    o.containsKey("append") ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);
            if (o.containsKey("tables"))
                tables = Files.newBufferedWriter(Paths.get(o.get("tables")), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        }
        double s0 = ev.empty().score;
        System.err.printf(Locale.ROOT, "%s: |D|=%d items=%d S0=%.0f objective=%s%n", name, d.n, d.m, s0, obj);

        for (long seed : seeds) {
            for (String arm : arms) {
                Object[] spec = ARMS.get(arm);
                if (spec == null) throw new IllegalArgumentException("unknown arm: " + arm + " (known: " + ARMS.keySet() + ")");
                long t0 = System.nanoTime();
                CtState finalState; double phase1; double[] trace; int evalsUsed, mem;
                if (spec[0] == null) {
                    HmpSa.Config c = new HmpSa.Config();
                    c.maxEvaluations = evals; c.seed = seed; c.flips = flips;
                    HmpSa.Result r = new HmpSa(c).run(ev);
                    finalState = r.state; phase1 = r.state.score; trace = r.trace; evalsUsed = r.evaluations; mem = 0;
                } else {
                    GuidedSearch.Config c = copy((GuidedSearch.Config) spec[0]);
                    c.iterations = evals - 1; c.seed = seed;
                    if (prior == null) prior = PairPrior.scan(d);
                    GuidedSearch.Result r = new GuidedSearch(c, (GuidedSearch.Variant) spec[1]).run(ev, gen, prior);
                    finalState = r.best; phase1 = r.bestScore; trace = r.traceBest; evalsUsed = r.evaluations; mem = r.memoryEntries;
                }
                Double with2 = null;
                CtState p1State = finalState;
                if (!phase2.equals("none")) {
                    CtState s2 = GreedyPairs.run(ev, p1State, pairMin, pairMax, phase2.equals("gated"));
                    with2 = s2.score; finalState = s2;
                }
                double secs = (System.nanoTime() - t0) / 1e9;
                StringBuilder sb = new StringBuilder(256 + trace.length * 8);
                sb.append("{\"dataset\":\"").append(name).append("\",\"arm\":\"").append(arm).append("\",\"seed\":").append(seed)
                  .append(",\"objective\":\"").append(obj).append("\",\"s0\":").append(num(s0))
                  .append(",\"phase1\":").append(num(phase1));
                if (with2 != null) sb.append(",\"with_phase2\":").append(num(with2));
                sb.append(",\"table_size\":").append(p1State.size()).append(",\"memory_entries\":").append(mem)
                  .append(",\"evals\":").append(evalsUsed).append(",\"seconds\":").append(num(secs)).append(",\"trace\":[");
                for (int i = 0; i < trace.length; i++) { if (i > 0) sb.append(','); sb.append(num(trace[i])); }
                sb.append("]}");
                if (out != null) { out.write(sb.toString()); out.newLine(); out.flush(); }
                if (tables != null) {
                    StringBuilder tb = new StringBuilder();
                    tb.append(name).append('\t').append(arm).append('\t').append(seed).append('\t').append(num(phase1)).append('\t');
                    for (int i = 0; i < p1State.table.length; i++) {
                        if (i > 0) tb.append(" ; ");
                        tb.append(Arrays.toString(d.toOriginal(p1State.table[i].items)).replaceAll("[\\[\\],]", ""));
                    }
                    tables.write(tb.toString()); tables.newLine(); tables.flush();
                }
                System.err.printf(Locale.ROOT, "  seed=%d %-20s p1=%.0f (%.2f%%)%s |CT|=%d %.2fs%n", seed, arm, phase1,
                        100 * phase1 / s0, with2 == null ? "" : String.format(Locale.ROOT, " p2=%.0f", with2), p1State.size(), secs);
            }
        }
        if (out != null) out.close();
        if (tables != null) tables.close();
    }

    static GuidedSearch.Config copy(GuidedSearch.Config c) {
        GuidedSearch.Config n = new GuidedSearch.Config();
        n.iterations = c.iterations; n.temperatureStart = c.temperatureStart; n.temperatureEnd = c.temperatureEnd;
        n.relativeTemperature = c.relativeTemperature; n.candidatePoolSize = c.candidatePoolSize; n.alpha = c.alpha;
        n.decay = c.decay; n.eliteFraction = c.eliteFraction; n.epsilon = c.epsilon; n.decayToPrior = c.decayToPrior;
        n.missingNeutral = c.missingNeutral; n.reinforceMean = c.reinforceMean; n.refreshEvery = c.refreshEvery; n.seed = c.seed;
        return n;
    }

    private static String num(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return Long.toString((long) v);
        return String.format(Locale.ROOT, "%.6f", v);
    }

    private static long[] parseSeeds(String s) {
        if (s.contains("-") && !s.contains(",")) {
            String[] p = s.split("-");
            long a = Long.parseLong(p[0]), b = Long.parseLong(p[1]);
            long[] r = new long[(int) (b - a + 1)];
            for (int i = 0; i < r.length; i++) r[i] = a + i;
            return r;
        }
        return Arrays.stream(s.split(",")).mapToLong(Long::parseLong).toArray();
    }

    private static Map<String, String> parse(String[] a) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < a.length; i++) {
            if (!a[i].startsWith("--")) continue;
            String k = a[i].substring(2);
            if (i + 1 < a.length && !a[i + 1].startsWith("--")) m.put(k, a[++i]); else m.put(k, "true");
        }
        return m;
    }

    private static void usage() {
        System.err.println("usage: java -cp \"out:lib/*\" hmpgsa.Runner (--data FILE | --db-table T --db-tx-col A --db-item-col B | --db-query SQL) [--name N] [--arm a,b|all] [--seeds 0-9] [--evals 1000]\n"
                + "       [--objective hmp|mdl] [--maxsize 5] [--ops add,remove,replace] [--phase2 none|gated|ungated]\n"
                + "       [--db-limit N] [--db-lower] [--db-save snapshot.txt]   (database: set HMP_DB_URL; see docs/DATABASE.md)\n"
                + "       [--pairmin 2] [--pairmax 200] [--flips 1|2] [--out FILE.jsonl] [--append] [--tables FILE.tsv]\n"
                + "arms: " + ARMS.keySet());
    }
}
