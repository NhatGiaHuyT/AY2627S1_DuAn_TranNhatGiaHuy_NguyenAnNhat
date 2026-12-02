package hmpgsa;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Candidate move pool: add / remove / replace on the code table; new patterns are subsets of real transactions. */
public final class MoveGenerator {
    private final Dataset d;
    private final int minSize, maxSize;
    private final Move.Op[] ops;

    public MoveGenerator(Dataset d, int minSize, int maxSize, Move.Op[] ops) {
        this.d = d;
        this.minSize = Math.max(1, minSize);
        this.maxSize = maxSize;
        this.ops = ops.clone();
    }

    public Pat randomPattern(Random rng) {
        for (int attempt = 0; attempt < 50; attempt++) {
            int[] tx = d.tx[rng.nextInt(d.n)];
            int hi = Math.min(maxSize, tx.length);
            if (hi < minSize) continue;
            int k = minSize + rng.nextInt(hi - minSize + 1);
            int[] c = tx.clone();
            for (int i = 0; i < k; i++) {                     // partial Fisher-Yates
                int j = i + rng.nextInt(c.length - i);
                int t = c[i]; c[i] = c[j]; c[j] = t;
            }
            int[] p = Arrays.copyOf(c, k);
            Arrays.sort(p);
            return new Pat(p);
        }
        return null;
    }

    public List<Move> sample(CtState s, Random rng, int poolSize) {
        List<Move> pool = new ArrayList<>(poolSize);
        int tries = 0;
        while (pool.size() < poolSize && tries < poolSize * 20) {
            tries++;
            Move.Op op = ops[rng.nextInt(ops.length)];
            switch (op) {
                case ADD: {
                    Pat p = randomPattern(rng);
                    if (p != null && !s.contains(p)) pool.add(Move.add(p));
                    break;
                }
                case REMOVE:
                    if (s.size() > 0) pool.add(Move.remove(s.table[rng.nextInt(s.size())]));
                    break;
                case REPLACE:
                    if (s.size() > 0) {
                        Pat p = randomPattern(rng);
                        if (p != null && !s.contains(p)) pool.add(Move.replace(s.table[rng.nextInt(s.size())], p));
                    }
                    break;
            }
        }
        if (pool.isEmpty()) {
            Pat p = randomPattern(rng);
            if (p != null) pool.add(Move.add(p));
        }
        return pool;
    }
}
