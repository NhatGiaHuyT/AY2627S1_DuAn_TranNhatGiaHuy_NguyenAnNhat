package hmpgsa;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * HMP-GSA: Guided Simulated Annealing over code tables.
 *
 * The search machinery (move pool, Metropolis acceptance, MDL-style evaluation) is identical for every variant; only
 * the guidance memory W that biases which candidate of the pool is tried differs. W never replaces the evaluator:
 * it only decides what to try first, the objective decides what is accepted.
 */
public final class GuidedSearch {

    public enum Variant {
        UNGUIDED, PRIOR_ONLY, SUCCESSFUL_FEATURE, GOOD_SOLUTION_FREQUENCY, MUTATION_FEATURE,
        MUTATION_ITEM, MUTATION_SIZE, RESIDUAL_PRIOR;

        boolean decays() {
            return this == SUCCESSFUL_FEATURE || this == GOOD_SOLUTION_FREQUENCY || this == MUTATION_FEATURE
                    || this == MUTATION_ITEM || this == MUTATION_SIZE;
        }
    }

    public static final class Config {
        public int iterations = 1000;
        public double temperatureStart = 2.0, temperatureEnd = 0.01;
        public boolean relativeTemperature = false;   // true: delta is divided by the initial score
        public int candidatePoolSize = 5;
        public double alpha = 0.1, decay = 0.01, eliteFraction = 0.25, epsilon = 1e-9;
        public boolean decayToPrior = false;          // false: decay toward 0 (v1); true: toward W0
        public boolean missingNeutral = false;        // true: features without prior value start at 1.0
        public boolean reinforceMean = false;         // true: reinforcement divided by running mean improvement
        public int refreshEvery = 25;                 // RESIDUAL_PRIOR only
        public long seed = 0;

        /** v1 behaviour (kept for reproducing the prototype). */
        public static Config legacy() { return new Config(); }

        /** Corrected settings: scale-free temperature, forgetting toward W0, neutral unseen weight, unit-free reinforcement. */
        public static Config corrected() {
            Config c = new Config();
            c.temperatureStart = 0.001; c.temperatureEnd = 2e-5;
            c.relativeTemperature = true; c.decayToPrior = true; c.missingNeutral = true; c.reinforceMean = true;
            return c;
        }
    }

    public static final class Result {
        public CtState best;
        public double bestScore;
        public double[] traceBest;     // best-so-far after evaluation 1..evaluations
        public int evaluations;
        public int memoryEntries;
        public double initialScore;
    }

    private static final class Entry {
        double w; final long pair;
        Entry(double w, long pair) { this.w = w; this.pair = pair; }
    }

    private final Config cfg;
    private final Variant variant;
    private final Map<String, Entry> weights = new HashMap<>();
    private final List<Double> seen = new ArrayList<>();
    private PairPrior prior = PairPrior.empty();
    private double scale = 1.0, impSum = 0.0;
    private int impN = 0;

    public GuidedSearch(Config cfg, Variant variant) { this.cfg = cfg; this.variant = variant; }

    // ---------------------------------------------------------------- weights
    private double initialWeight(long pair) {
        double missing = cfg.missingNeutral ? 1.0 : cfg.epsilon;
        double v = pair >= 0 ? prior.getKey(pair, missing) : missing;
        return Math.max(cfg.epsilon, v);
    }

    private static long pairKeyOf(Pat p) { return p.size() == 2 ? PairPrior.key(p.items[0], p.items[1]) : -1L; }

    private Entry ensure(String key, long pair) {
        Entry e = weights.get(key);
        if (e == null) { e = new Entry(initialWeight(pair), pair); weights.put(key, e); }
        return e;
    }

    private void reinforce(String key, long pair, double amount) { ensure(key, pair).w += amount; }

    private static String patKey(Pat p) { return "p" + p.key(); }

    private String moveKey(Move m) {
        return variant == Variant.MUTATION_FEATURE ? m.op().name() + ":" + m.pattern().key() : patKey(m.pattern());
    }

    private String[] parts(Move m) {
        if (variant == Variant.MUTATION_ITEM) {
            int[] it = m.pattern().items;
            String[] s = new String[it.length];
            for (int i = 0; i < it.length; i++) s[i] = m.op().name() + "#i" + it[i];
            return s;
        }
        return new String[] { m.op().name() + "#s" + m.pattern().size() };
    }

    private double candidateWeight(Move m) {
        switch (variant) {
            case UNGUIDED: return 1.0;
            case MUTATION_ITEM: case MUTATION_SIZE: {
                String[] ps = parts(m);
                double s = 0;
                for (String k : ps) s += ensure(k, -1L).w;
                return s / ps.length;
            }
            default: return ensure(moveKey(m), pairKeyOf(m.pattern())).w;
        }
    }

    private double improvementAmount(double delta) {
        double mag = Math.abs(delta);
        if (!cfg.reinforceMean) return cfg.alpha * mag;
        impSum += mag; impN++;
        return cfg.alpha * mag / (impSum / impN);
    }

    private void decayWeights() {
        if (!variant.decays()) return;
        for (Entry e : weights.values()) {
            if (cfg.decayToPrior) {
                double w0 = initialWeight(e.pair);
                e.w = w0 + (e.w - w0) * (1.0 - cfg.decay);
            } else {
                e.w = Math.max(cfg.epsilon, e.w * (1.0 - cfg.decay));
            }
        }
    }

    // ---------------------------------------------------------------- SA pieces
    private double temperature(int it) {
        if (cfg.iterations <= 1) return cfg.temperatureEnd;
        double progress = (double) it / (cfg.iterations - 1);
        return cfg.temperatureStart + progress * (cfg.temperatureEnd - cfg.temperatureStart);
    }

    private boolean accept(double oldS, double newS, double temp, Random rng) {
        if (newS < oldS) return true;
        if (temp <= 0.0) return false;
        return rng.nextDouble() < Math.exp(-((newS - oldS) / scale) / temp);
    }

    private Move sampleWeighted(List<Move> cands, Random rng) {
        double[] w = new double[cands.size()];
        double total = 0;
        for (int i = 0; i < w.length; i++) { w[i] = candidateWeight(cands.get(i)); total += w[i]; }
        if (total <= 0.0) return cands.get(rng.nextInt(cands.size()));
        double r = rng.nextDouble() * total, acc = 0;
        for (int i = 0; i < w.length; i++) { acc += w[i]; if (r < acc) return cands.get(i); }
        return cands.get(w.length - 1);
    }

    private double eliteThreshold() {
        int idx = Math.min((int) (seen.size() * cfg.eliteFraction), seen.size() - 1);
        return seen.get(idx);
    }

    private static double quality(double score, double threshold) {
        if (score > threshold) return 0.0;
        double scale = Math.max(Math.abs(threshold), 1.0);
        return Math.min(1.0, (threshold - score) / scale);
    }

    // ---------------------------------------------------------------- main loop
    public Result run(Evaluator ev, MoveGenerator gen, PairPrior staticPrior) {
        Random rng = new Random(cfg.seed);
        prior = staticPrior;
        weights.clear(); seen.clear(); impSum = 0; impN = 0;

        CtState state = ev.empty();
        double score = state.score;
        scale = cfg.relativeTemperature ? Math.max(Math.abs(score), 1.0) : 1.0;
        CtState best = state;
        double bestScore = score;
        double[] trace = new double[cfg.iterations + 1];
        trace[0] = score;

        for (int it = 0; it < cfg.iterations; it++) {
            double temp = temperature(it);
            if (variant == Variant.RESIDUAL_PRIOR && it % cfg.refreshEvery == 0) {
                prior = staticPrior.residual(state);
                weights.clear();           // W0 is the only content of this variant's memory
            }
            List<Move> cands = gen.sample(state, rng, cfg.candidatePoolSize);
            Move move = sampleWeighted(cands, rng);

            double oldScore = score;
            CtState after = ev.apply(state, move);
            double newScore = after.score;

            boolean accepted = accept(oldScore, newScore, temp, rng);
            if (accepted) { state = after; score = newScore; }
            if (score < bestScore) { best = state; bestScore = score; }

            int pos = Collections.binarySearch(seen, score);
            seen.add(pos >= 0 ? pos : -pos - 1, score);
            trace[it + 1] = bestScore;

            double delta = newScore - oldScore;
            switch (variant) {
                case SUCCESSFUL_FEATURE: case MUTATION_FEATURE:
                    if (accepted && delta < 0)
                        reinforce(moveKey(move), pairKeyOf(move.pattern()), improvementAmount(delta));
                    break;
                case MUTATION_ITEM: case MUTATION_SIZE:
                    if (accepted && delta < 0) {
                        String[] ps = parts(move);
                        double amt = improvementAmount(delta) / ps.length;
                        for (String k : ps) reinforce(k, -1L, amt);
                    }
                    break;
                case GOOD_SOLUTION_FREQUENCY: {
                    double q = quality(score, eliteThreshold());
                    if (q > 0.0) for (Pat p : state.table) reinforce(patKey(p), pairKeyOf(p), cfg.alpha * q);
                    break;
                }
                default: break;
            }
            decayWeights();
        }
        Result r = new Result();
        r.best = best; r.bestScore = bestScore; r.traceBest = trace;
        r.evaluations = cfg.iterations + 1; r.memoryEntries = weights.size(); r.initialScore = trace[0];
        return r;
    }
}
