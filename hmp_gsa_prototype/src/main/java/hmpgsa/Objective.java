package hmpgsa;

/**
 * Scoring model for a code table.
 *
 * HMP  : the cost model of the published HMP-SA code. score = 32 * residual items + sum over used patterns of
 *        (ceil(log2(usage+1)) + 32*|p|). Pattern use costs nothing in the data part, so singleton patterns would be
 *        almost free compression: the search therefore only proposes patterns of size >= 2 (as the original does).
 * MDL  : a proper two-part code (Krimp-style): Shannon-optimal code lengths from usage counts, a standard singleton
 *        code table, standard cover order (size desc, support desc, lexicographic). Use it to check that conclusions
 *        do not depend on the HMP cost model.
 */
public enum Objective {
    HMP, MDL;

    public static Objective parse(String s) {
        switch (s.toLowerCase()) {
            case "hmp": case "java": case "java_like": return HMP;
            case "mdl": case "krimp": return MDL;
            default: throw new IllegalArgumentException("unknown objective: " + s);
        }
    }

    /** True if table order changes the cover (HMP: insertion order). MDL re-sorts into the standard cover order. */
    public boolean usesInsertionOrder() { return this == HMP; }
}
