package hmpgsa;

import java.util.Arrays;

/** Minimal open-addressing long -> int map (no deletion; counts may drop to <= 0 and are then ignored). */
final class LongIntMap {
    private long[] keys;
    private int[] vals;
    private boolean[] used;
    private int size;
    private int mask;

    LongIntMap(int expected) {
        int cap = 16;
        while (cap < expected * 2) cap <<= 1;
        keys = new long[cap]; vals = new int[cap]; used = new boolean[cap]; mask = cap - 1;
    }

    private static int hash(long k) {
        k ^= k >>> 33; k *= 0xff51afd7ed558ccdL; k ^= k >>> 33; k *= 0xc4ceb9fe1a85ec53L; k ^= k >>> 33;
        return (int) k;
    }

    private int slot(long k) {
        int i = hash(k) & mask;
        while (used[i] && keys[i] != k) i = (i + 1) & mask;
        return i;
    }

    int get(long k) { int i = slot(k); return used[i] ? vals[i] : 0; }

    void add(long k, int d) {
        int i = slot(k);
        if (!used[i]) {
            used[i] = true; keys[i] = k; vals[i] = d; size++;
            if (size * 2 > keys.length) grow();
        } else vals[i] += d;
    }

    private void grow() {
        long[] ok = keys; int[] ov = vals; boolean[] ou = used;
        int cap = ok.length * 2;
        keys = new long[cap]; vals = new int[cap]; used = new boolean[cap]; mask = cap - 1; size = 0;
        for (int i = 0; i < ok.length; i++) if (ou[i]) add(ok[i], ov[i]);
    }

    int size() { return size; }

    /** Keys with positive count, sorted ascending. */
    long[] positiveKeysSorted() {
        long[] out = new long[size];
        int n = 0;
        for (int i = 0; i < keys.length; i++) if (used[i] && vals[i] > 0) out[n++] = keys[i];
        out = Arrays.copyOf(out, n);
        Arrays.sort(out);
        return out;
    }

    /** Best (max count; ties -> smallest key) key with count >= minCount, or Long.MIN_VALUE if none. */
    long argMax(int minCount) {
        long best = Long.MIN_VALUE; int bc = minCount - 1;
        for (int i = 0; i < keys.length; i++) {
            if (!used[i] || vals[i] < minCount) continue;
            if (vals[i] > bc || (vals[i] == bc && best != Long.MIN_VALUE && keys[i] < best)) { bc = vals[i]; best = keys[i]; }
        }
        return best;
    }

    void zero(long k) { int i = slot(k); if (used[i]) vals[i] = 0; }
}
