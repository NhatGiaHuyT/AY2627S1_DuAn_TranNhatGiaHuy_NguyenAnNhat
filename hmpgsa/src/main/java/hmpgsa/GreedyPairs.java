package hmpgsa;

import java.util.Arrays;

/**
 * HMP phase 2: repeatedly add the item pair with the highest co-occurrence in the still-uncovered data.
 *
 * The released HMP_SA_Runner.java adds every such pair without checking the score, so a pair that costs more than it
 * saves can be added. {@code gated=true} (default for the corrected algorithm) only keeps a pair if the exact table
 * score decreases; {@code gated=false} reproduces the unconditional behaviour.
 */
public final class GreedyPairs {
    private GreedyPairs() {}

    public static CtState run(Evaluator ev, CtState start, int minPairCount, int maxPatterns, boolean gated) {
        Dataset d = ev.data;
        CtState cur = start;
        int[][] rows = rowsOf(cur, d);
        LongIntMap pairs = countPairs(rows);
        int added = 0, attempts = 0, maxAttempts = Math.max(50, 10 * maxPatterns);

        while (added < maxPatterns && attempts < maxAttempts) {
            long key = pairs.argMax(minPairCount);
            if (key == Long.MIN_VALUE) break;
            attempts++;
            int a = (int) (key >>> 32), b = (int) (key & 0xffffffffL);
            CtState cand = ev.append(cur, new Pat(new int[] { a, b }));
            if (cand == cur || (gated && !(cand.score < cur.score))) { pairs.zero(key); continue; }
            if (ev.objective == Objective.HMP) {
                int[] txs = TidOps.intersect(cur.residual[a], cur.residual[b]);
                for (int t : txs) {
                    int[] row = rows[t];
                    addPairs(pairs, row, -1);
                    int[] nr = new int[row.length - 2];
                    int n = 0;
                    for (int x : row) if (x != a && x != b) nr[n++] = x;
                    rows[t] = nr;
                    addPairs(pairs, nr, +1);
                }
                cur = cand;
            } else {                                   // MDL re-sorts the table: rebuild from the new cover
                cur = cand;
                rows = rowsOf(cur, d);
                pairs = countPairs(rows);
            }
            added++;
        }
        return cur;
    }

    private static int[][] rowsOf(CtState s, Dataset d) {
        int[] cnt = new int[d.n];
        for (int[] r : s.residual) for (int t : r) cnt[t]++;
        int[][] rows = new int[d.n][];
        for (int t = 0; t < d.n; t++) rows[t] = new int[cnt[t]];
        Arrays.fill(cnt, 0);
        for (int k = 0; k < s.residual.length; k++) for (int t : s.residual[k]) rows[t][cnt[t]++] = k;
        return rows;
    }

    private static LongIntMap countPairs(int[][] rows) {
        long est = 0;
        for (int[] r : rows) est += (long) r.length * (r.length - 1) / 2;
        LongIntMap m = new LongIntMap((int) Math.max(1024, Math.min(50_000_000L, est)));
        for (int[] r : rows) addPairs(m, r, +1);
        return m;
    }

    private static void addPairs(LongIntMap m, int[] row, int delta) {
        for (int i = 0; i < row.length; i++)
            for (int j = i + 1; j < row.length; j++) m.add(((long) row[i] << 32) | row[j], delta);
    }
}
