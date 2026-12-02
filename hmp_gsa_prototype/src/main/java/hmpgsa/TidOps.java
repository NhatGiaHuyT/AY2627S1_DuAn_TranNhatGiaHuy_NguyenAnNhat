package hmpgsa;

import java.util.Arrays;

/** Operations on sorted int arrays used as transaction-id lists (tidlists). */
final class TidOps {
    private TidOps() {}

    static final int[] EMPTY = new int[0];

    static int[] intersect(int[] a, int[] b) {
        if (a.length > b.length) { int[] t = a; a = b; b = t; }
        if (a.length == 0) return EMPTY;
        int[] out = new int[a.length];
        int n = 0;
        if (b.length > 16 * a.length) {               // gallop through the long list
            int lo = 0;
            for (int x : a) {
                int k = Arrays.binarySearch(b, lo, b.length, x);
                if (k >= 0) { out[n++] = x; lo = k + 1; } else lo = -k - 1;
                if (lo >= b.length) break;
            }
        } else {
            int i = 0, j = 0;
            while (i < a.length && j < b.length) {
                int x = a[i], y = b[j];
                if (x == y) { out[n++] = x; i++; j++; } else if (x < y) i++; else j++;
            }
        }
        return n == out.length ? out : Arrays.copyOf(out, n);
    }

    static int intersectCount(int[] a, int[] b) {
        if (a.length > b.length) { int[] t = a; a = b; b = t; }
        if (a.length == 0) return 0;
        int n = 0;
        if (b.length > 16 * a.length) {
            int lo = 0;
            for (int x : a) {
                int k = Arrays.binarySearch(b, lo, b.length, x);
                if (k >= 0) { n++; lo = k + 1; } else lo = -k - 1;
                if (lo >= b.length) break;
            }
        } else {
            int i = 0, j = 0;
            while (i < a.length && j < b.length) {
                int x = a[i], y = b[j];
                if (x == y) { n++; i++; j++; } else if (x < y) i++; else j++;
            }
        }
        return n;
    }

    /** a \ remove (both sorted; remove is a subset of a in all our uses). */
    static int[] difference(int[] a, int[] remove) {
        if (remove.length == 0) return a;
        int[] out = new int[a.length - remove.length >= 0 ? a.length - remove.length : 0];
        int n = 0, j = 0;
        for (int x : a) {
            while (j < remove.length && remove[j] < x) j++;
            if (j < remove.length && remove[j] == x) { j++; continue; }
            if (n == out.length) out = Arrays.copyOf(out, Math.max(4, out.length * 2));
            out[n++] = x;
        }
        return n == out.length ? out : Arrays.copyOf(out, n);
    }

    /** Intersection of the lists of all items of p, shortest list first. Returns EMPTY quickly. */
    static int[] intersectAll(int[][] lists, int[] p) {
        int first = p[0];
        for (int k = 1; k < p.length; k++) if (lists[p[k]].length < lists[first].length) first = p[k];
        int[] m = lists[first];
        for (int k : p) {
            if (k == first) continue;
            if (m.length == 0) return EMPTY;
            m = intersect(m, lists[k]);
        }
        return m;
    }
}
