package hmpgsa;

import java.util.Arrays;

/** Immutable sorted itemset (dense item ids) with value semantics, usable as a map key. */
public final class Pat implements Comparable<Pat> {
    public final int[] items;
    private final int hash;

    public Pat(int[] sortedItems) {
        this.items = sortedItems;
        this.hash = Arrays.hashCode(sortedItems);
    }

    public static Pat ofUnsorted(int[] items) {
        int[] c = items.clone();
        Arrays.sort(c);
        return new Pat(c);
    }

    public int size() { return items.length; }

    @Override public boolean equals(Object o) { return o instanceof Pat p && Arrays.equals(items, p.items); }
    @Override public int hashCode() { return hash; }

    @Override public int compareTo(Pat o) { return Arrays.compare(items, o.items); }

    @Override public String toString() { return Arrays.toString(items); }

    /** Stable text key such as "3,7,9". */
    public String key() {
        StringBuilder sb = new StringBuilder(items.length * 4);
        for (int i = 0; i < items.length; i++) { if (i > 0) sb.append(','); sb.append(items[i]); }
        return sb.toString();
    }
}
