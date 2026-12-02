package hmpgsa;

/** Immutable search state: ordered code table, its sequential cover (residual tidlists, usage) and score. */
public final class CtState {
    public final Pat[] table;
    final int[][] residual;   // per dense item: transactions where the item is still uncovered
    public final int[] usage; // usage[i] = number of transactions covered by table[i] (in cover order)
    public final double score;

    CtState(Pat[] table, int[][] residual, int[] usage, double score) {
        this.table = table;
        this.residual = residual;
        this.usage = usage;
        this.score = score;
    }

    public int size() { return table.length; }

    public boolean contains(Pat p) {
        for (Pat q : table) if (q.equals(p)) return true;
        return false;
    }

    public int indexOf(Pat p) {
        for (int i = 0; i < table.length; i++) if (table[i].equals(p)) return i;
        return -1;
    }

    /** Number of items of dense id k still uncovered. */
    public int residualCount(int k) { return residual[k].length; }

    /** True if some transaction still contains all items of p in its residual. */
    public boolean occursInResidual(int[] p) { return TidOps.intersectAll(residual, p).length > 0; }

    public int residualPairCount(int a, int b) { return TidOps.intersectCount(residual[a], residual[b]); }

    public long residualTotal() {
        long s = 0;
        for (int[] r : residual) s += r.length;
        return s;
    }
}
