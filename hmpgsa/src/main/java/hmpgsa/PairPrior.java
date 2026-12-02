package hmpgsa;

import java.util.Arrays;

/**
 * Pairwise co-occurrence prior W0 over item pairs (dense ids a<b), normalised to mean 1 over positive entries.
 * Only pairs that co-occur in the data are in the support. Larger patterns have no prior value (nothing is invented
 * for |p| >= 3; see Variant/prior_missing).
 */
public final class PairPrior {
    private final long[] keys;     // sorted
    private final double[] vals;

    private PairPrior(long[] keys, double[] vals) { this.keys = keys; this.vals = vals; }

    public static long key(int a, int b) { return a < b ? ((long) a << 32) | b : ((long) b << 32) | a; }

    public int supportSize() { return keys.length; }

    /** Prior value for a pattern of size 2, or {@code missing} for any other pattern / absent pair. */
    public double get(Pat p, double missing) {
        if (p.size() != 2) return missing;
        return getKey(key(p.items[0], p.items[1]), missing);
    }

    public double getKey(long k, double missing) {
        int i = Arrays.binarySearch(keys, k);
        return i >= 0 ? vals[i] : missing;
    }

    public static PairPrior scan(Dataset d) {
        LongIntMap cnt = new LongIntMap(Math.max(1024, (int) Math.min(50_000_000L, d.totalItems * 2)));
        for (int[] t : d.tx)
            for (int i = 0; i < t.length; i++)
                for (int j = i + 1; j < t.length; j++) cnt.add(((long) t[i] << 32) | t[j], 1);
        long[] ks = cnt.positiveKeysSorted();
        double[] v = new double[ks.length];
        double sum = 0;
        for (int i = 0; i < ks.length; i++) { v[i] = cnt.get(ks[i]); sum += v[i]; }
        double mean = ks.length == 0 ? 1.0 : sum / ks.length;
        for (int i = 0; i < v.length; i++) v[i] /= mean;
        return new PairPrior(ks, v);
    }

    /** Same support, counts recomputed on the uncovered data of {@code s}; covered pairs get 0 (not "missing"). */
    public PairPrior residual(CtState s) {
        double[] v = new double[keys.length];
        double sum = 0; int pos = 0;
        for (int i = 0; i < keys.length; i++) {
            int a = (int) (keys[i] >>> 32), b = (int) (keys[i] & 0xffffffffL);
            int c = s.residualPairCount(a, b);
            v[i] = c;
            if (c > 0) { sum += c; pos++; }
        }
        if (pos > 0) { double mean = sum / pos; for (int i = 0; i < v.length; i++) v[i] /= mean; }
        return new PairPrior(keys, v);
    }

    /** Empty prior (used by variants/tests that need none). */
    public static PairPrior empty() { return new PairPrior(new long[0], new double[0]); }
}
