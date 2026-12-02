package hmpgsa;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Exact evaluator of code tables on the ORIGINAL database.
 *
 * Covering is sequential in table order, per transaction, exactly like deleteAndCalculateSizeInBits in
 * HMP_SA_Runner.java: a pattern is used in a transaction iff all its items are still uncovered; its items are then
 * removed from that transaction's residual. Because this holds transaction by transaction, it can be computed pattern
 * by pattern on per-item residual tidlists. Appending a pattern (HMP objective) only needs the parent's residual.
 */
public final class Evaluator {
    public final Dataset data;
    public final Objective objective;
    private long evalCalls;
    private final double[] stLen;                       // standard-table code length per item (MDL)
    private final Map<Pat, Integer> supportCache = new HashMap<>();

    public Evaluator(Dataset data, Objective objective) {
        this.data = data;
        this.objective = objective;
        double tot = data.totalItems;
        this.stLen = new double[data.m];
        for (int i = 0; i < data.m; i++) stLen[i] = -log2(data.itemCount[i] / tot);
    }

    public long evalCalls() { return evalCalls; }

    static double log2(double x) { return Math.log(x) / Math.log(2.0); }

    /** ceil(log2(u+1)) for u >= 1, exactly (bit length of u). */
    static int bitLength(int u) { return 32 - Integer.numberOfLeadingZeros(u); }

    // ---------------------------------------------------------------- construction
    public CtState empty() { return fromTable(new Pat[0]); }

    /** Full recomputation from an ordered table. MDL objective re-sorts into the standard cover order. */
    public CtState fromTable(Pat[] table) {
        Pat[] ordered = objective.usesInsertionOrder() ? table.clone() : standardOrder(table);
        int[][] res = data.tid.clone();
        int[] usage = new int[ordered.length];
        for (int i = 0; i < ordered.length; i++) usage[i] = coverStep(res, ordered[i].items);
        return new CtState(ordered, res, usage, score(ordered, res, usage));
    }

    /** Applies p to residual (mutating res); returns usage. */
    private static int coverStep(int[][] res, int[] p) {
        int[] m = TidOps.intersectAll(res, p);
        if (m.length > 0) for (int k : p) res[k] = TidOps.difference(res[k], m);
        return m.length;
    }

    private Pat[] standardOrder(Pat[] table) {
        Pat[] t = table.clone();
        Arrays.sort(t, (a, b) -> {
            int c = Integer.compare(b.size(), a.size());
            if (c != 0) return c;
            c = Integer.compare(support(b), support(a));
            if (c != 0) return c;
            return a.compareTo(b);
        });
        return t;
    }

    private int support(Pat p) {
        Integer s = supportCache.get(p);
        if (s == null) { s = TidOps.intersectAll(data.tid, p.items).length; supportCache.put(p, s); }
        return s;
    }

    private double score(Pat[] table, int[][] res, int[] usage) {
        evalCalls++;
        if (objective == Objective.HMP) {
            long residualItems = 0;
            for (int[] r : res) residualItems += r.length;
            double bits = (double) Dataset.ITEM_BITS * residualItems;
            for (int i = 0; i < table.length; i++)
                if (usage[i] > 0) bits += bitLength(usage[i]) + (double) Dataset.ITEM_BITS * table[i].size();
            return bits;
        }
        long total = 0;
        for (int u : usage) total += u;
        for (int[] r : res) total += r.length;
        if (total == 0) return 0.0;
        double data = 0, model = 0;
        for (int i = 0; i < table.length; i++) {
            int u = usage[i];
            if (u > 0) {
                double cl = -log2((double) u / total);
                data += u * cl;
                double st = 0;
                for (int it : table[i].items) st += stLen[it];
                model += cl + st;
            }
        }
        for (int k = 0; k < res.length; k++) {
            int u = res[k].length;
            if (u > 0) {
                double cl = -log2((double) u / total);
                data += u * cl;
                model += cl + stLen[k];
            }
        }
        return data + model;
    }

    // ---------------------------------------------------------------- moves
    /** Append one pattern at the end of the table (incremental for HMP, full recompute for MDL). */
    public CtState append(CtState s, Pat p) {
        if (s.contains(p)) return s;
        if (objective != Objective.HMP) {
            Pat[] t = Arrays.copyOf(s.table, s.table.length + 1);
            t[t.length - 1] = p;
            return fromTable(t);
        }
        int[][] res = s.residual.clone();
        int u = coverStep(res, p.items);
        Pat[] t = Arrays.copyOf(s.table, s.table.length + 1);
        t[t.length - 1] = p;
        int[] usage = Arrays.copyOf(s.usage, s.usage.length + 1);
        usage[usage.length - 1] = u;
        return new CtState(t, res, usage, score(t, res, usage));
    }

    public CtState apply(CtState s, Move mv) {
        switch (mv.op()) {
            case ADD:
                return append(s, mv.pattern());
            case REMOVE: {
                int k = s.indexOf(mv.pattern());
                if (k < 0) return s;
                return fromTable(without(s.table, k));
            }
            case REPLACE: {
                int k = s.indexOf(mv.payload());
                if (k < 0 || s.contains(mv.pattern())) return s;
                Pat[] t = s.table.clone();
                t[k] = mv.pattern();
                return fromTable(t);
            }
            default: throw new IllegalStateException();
        }
    }

    private static Pat[] without(Pat[] t, int k) {
        Pat[] o = new Pat[t.length - 1];
        System.arraycopy(t, 0, o, 0, k);
        System.arraycopy(t, k + 1, o, k, t.length - k - 1);
        return o;
    }

    public static Pat[] toArray(List<Pat> l) { return l.toArray(new Pat[0]); }

    public static List<Pat> toList(Pat[] a) { return new ArrayList<>(Arrays.asList(a)); }
}
