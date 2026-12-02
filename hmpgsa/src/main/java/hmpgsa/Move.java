package hmpgsa;

/** A neighbourhood move on a code table. REPLACE swaps {@code payload} (existing) for {@code pattern} (new). */
public record Move(Op op, Pat pattern, Pat payload) {
    public enum Op { ADD, REMOVE, REPLACE }

    public static Move add(Pat p) { return new Move(Op.ADD, p, null); }
    public static Move remove(Pat p) { return new Move(Op.REMOVE, p, null); }
    public static Move replace(Pat oldP, Pat newP) { return new Move(Op.REPLACE, newP, oldP); }
}
