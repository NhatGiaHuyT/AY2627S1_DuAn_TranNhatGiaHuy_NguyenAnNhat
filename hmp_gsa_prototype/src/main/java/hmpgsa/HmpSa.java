package hmpgsa;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * HMP-SA (Heuristic MDL-based Pattern mining with Simulated Annealing), phase 1.
 *
 * Follows HMP_SA_Runner.java: a chain starts from a random 3-5 item pattern drawn proportionally to residual item
 * frequency, is perturbed by item flips under a geometric cooling schedule (T0=100, x0.8, floor 0.1, 10-try early
 * stop), and the final pattern is committed to the code table when it improves the score by more than 0.1%.
 *
 * Corrections relative to the released code (documented in docs/CORRECTIONS.md):
 *  - candidates are scored by the exact table score on the original database, not on the already-stripped database
 *    (which drops the model cost of previously accepted patterns);
 *  - the flip uses the sampled ITEM (the original maps it through itemToIndex, wrong unless ids are 0..m-1);
 *  - {@code flips} may be 2, which is what generateTwoFlipNeighborPattern is named for (the released code flips once);
 *  - the run is bounded by an evaluation budget so it can be compared with HMP-GSA at equal cost.
 */
public final class HmpSa {

    public static final class Config {
        public double t0 = 100, tMin = 0.1, cooling = 0.8, threshold = 0.001;
        public int minInit = 3, maxInit = 5, flips = 1, maxPatternSize = 10, maxCodeTable = 1583;
        public int maxFailures = 100, maxTriesPerChain = 10;
        public int maxEvaluations = 1000;
        public long seed = 0;
    }

    public static final class Result {
        public CtState state;
        public double[] trace;      // best committed score after evaluation 1..evaluations
        public int evaluations;
    }

    private final Config cfg;

    public HmpSa(Config cfg) { this.cfg = cfg; }

    public Result run(Evaluator ev) {
        Random rng = new Random(cfg.seed);
        CtState state = ev.empty();
        double init = state.score, cur = init, improve = init, best = init;
        int evals = 1, fails = 0;
        List<Double> trace = new ArrayList<>();
        trace.add(init);

        while (evals < cfg.maxEvaluations && state.size() < cfg.maxCodeTable / 3 && fails <= cfg.maxFailures) {
            long[] cum = cumulativeResidual(state);
            if (cum[cum.length - 1] == 0) break;
            int size = cfg.minInit + rng.nextInt(cfg.maxInit - cfg.minInit + 1);
            int[] pat = new int[0];
            for (int guard = 0; pat.length < size && guard < 1000; guard++) pat = withItem(pat, sample(cum, rng));
            if (pat.length < cfg.minInit) break;

            double T = cfg.t0;
            int tries = 0;
            while (T > cfg.tMin && evals < cfg.maxEvaluations) {
                int[] np = pat;
                for (int f = 0; f < cfg.flips; f++) np = flip(np, sample(cum, rng));
                if (np.length > 2 && state.occursInResidual(np)) {
                    CtState cand = ev.append(state, new Pat(np));
                    evals++;
                    trace.add(best);               // one trace point per evaluation
                    double nw = cand.score;
                    double imp = improve != 0 ? (improve - nw) / improve : 0.0;
                    double acc = Math.exp(Math.min(50.0, (improve - nw) / T));
                    if (imp > cfg.threshold || acc > rng.nextDouble()) { improve = nw; pat = np; tries = 0; }
                }
                T *= cfg.cooling;
                if (++tries > cfg.maxTriesPerChain) break;
            }
            Pat fin = new Pat(pat);
            if (pat.length > 2 && !state.contains(fin) && state.occursInResidual(pat)) {
                if ((cur - improve) / init > cfg.threshold) {
                    fails = 0;
                    state = ev.append(state, fin);
                    cur = improve;
                    best = Math.min(best, state.score);
                }
            }
            fails++;
        }
        Result r = new Result();
        r.state = state; r.evaluations = evals;
        r.trace = trace.stream().mapToDouble(Double::doubleValue).toArray();
        return r;
    }

    private static int[] withItem(int[] p, int item) {
        if (Arrays.binarySearch(p, item) >= 0) return p;
        int[] o = Arrays.copyOf(p, p.length + 1);
        o[p.length] = item;
        Arrays.sort(o);
        return o;
    }

    /** Flip one item: add it if absent (up to maxPatternSize), remove it if present (keeping >= 2 items). */
    private int[] flip(int[] p, int item) {
        int k = Arrays.binarySearch(p, item);
        if (k < 0) return p.length < cfg.maxPatternSize ? withItem(p, item) : p;
        if (p.length <= 2) return p;
        int[] o = new int[p.length - 1];
        System.arraycopy(p, 0, o, 0, k);
        System.arraycopy(p, k + 1, o, k, p.length - k - 1);
        return o;
    }

    private long[] cumulativeResidual(CtState s) {
        long[] c = new long[s.residual.length];
        long run = 0;
        for (int k = 0; k < c.length; k++) { run += s.residual[k].length; c[k] = run; }
        return c;
    }

    /** Item drawn with probability proportional to its residual count. */
    private static int sample(long[] cum, Random rng) {
        long r = (long) (rng.nextDouble() * cum[cum.length - 1]);
        int lo = 0, hi = cum.length - 1;
        while (lo < hi) { int mid = (lo + hi) >>> 1; if (cum[mid] > r) hi = mid; else lo = mid + 1; }
        return lo;
    }
}
