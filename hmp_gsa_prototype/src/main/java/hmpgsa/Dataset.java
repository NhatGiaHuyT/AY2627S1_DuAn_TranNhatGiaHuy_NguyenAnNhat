package hmpgsa;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Transaction database with dense item ids 0..m-1.
 *
 * Original item ids may be arbitrary non-negative integers (0-based, 1-based, sparse); they are mapped to dense ids
 * in ascending order of the original id, so lexicographic order of patterns is preserved. This replaces the
 * itemToIndex(...) shortcut of HMP_SA_Runner.java, which silently produced wrong items unless ids were exactly 0..m-1.
 */
public final class Dataset {
    public static final int ITEM_BITS = 32;

    public final String name;
    public final int n;           // transactions
    public final int m;           // distinct items
    public final int[][] tx;      // dense ids, sorted, no duplicates
    public final int[] origId;    // dense -> original
    public final int[][] tid;     // dense item -> sorted transaction ids
    public final int[] itemCount; // dense item -> number of transactions containing it
    public final long totalItems;
    public final int maxTxLen;

    private Dataset(String name, int[][] tx, int[] origId) {
        this.name = name;
        this.tx = tx;
        this.origId = origId;
        this.n = tx.length;
        this.m = origId.length;
        int[] cnt = new int[m];
        long tot = 0;
        int mx = 0;
        for (int[] t : tx) { for (int i : t) cnt[i]++; tot += t.length; mx = Math.max(mx, t.length); }
        this.itemCount = cnt;
        this.totalItems = tot;
        this.maxTxLen = mx;
        int[][] lists = new int[m][];
        for (int i = 0; i < m; i++) lists[i] = new int[cnt[i]];
        int[] fill = new int[m];
        for (int t = 0; t < n; t++) for (int i : tx[t]) lists[i][fill[i]++] = t;
        this.tid = lists;
    }

    public static Dataset load(Path file) throws IOException {
        String base = file.getFileName().toString();
        int dot = base.lastIndexOf('.');
        String name = dot < 0 ? base : base.substring(0, dot);
        List<int[]> raw = new ArrayList<>();
        try (BufferedReader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.charAt(0) == '#' || line.charAt(0) == '%' || line.charAt(0) == '@') continue;
                int cut = line.indexOf('#');            // SPMF "#SUP:" suffixes
                if (cut >= 0) line = line.substring(0, cut).trim();
                String[] parts = line.split("\\s+");
                int[] v = new int[parts.length];
                for (int i = 0; i < parts.length; i++) v[i] = Integer.parseInt(parts[i]);
                raw.add(v);
            }
        }
        return of(name, raw.toArray(new int[0][]));
    }

    public static Dataset of(String name, int[][] rawTransactions) {
        int total = 0;
        for (int[] t : rawTransactions) total += t.length;
        int[] all = new int[total];
        int p = 0;
        for (int[] t : rawTransactions) for (int x : t) all[p++] = x;
        Arrays.sort(all);
        int u = 0;
        for (int i = 0; i < all.length; i++) if (i == 0 || all[i] != all[i - 1]) all[u++] = all[i];
        int[] orig = Arrays.copyOf(all, u);
        List<int[]> dense = new ArrayList<>();
        for (int[] t : rawTransactions) {
            int[] d = new int[t.length];
            for (int i = 0; i < t.length; i++) d[i] = Arrays.binarySearch(orig, t[i]);
            Arrays.sort(d);
            int k = 0;
            for (int i = 0; i < d.length; i++) if (i == 0 || d[i] != d[i - 1]) d[k++] = d[i];
            if (k > 0) dense.add(Arrays.copyOf(d, k));
        }
        return new Dataset(name, dense.toArray(new int[0][]), orig);
    }

    /** Map a dense pattern back to original ids (for output). */
    public int[] toOriginal(int[] densePattern) {
        int[] o = new int[densePattern.length];
        for (int i = 0; i < o.length; i++) o[i] = origId[densePattern[i]];
        return o;
    }

    /** Map original ids to dense ids; returns null if an id does not occur in the data. */
    public int[] toDense(int[] originalPattern) {
        int[] d = new int[originalPattern.length];
        for (int i = 0; i < d.length; i++) {
            int k = Arrays.binarySearch(origId, originalPattern[i]);
            if (k < 0) return null;
            d[i] = k;
        }
        Arrays.sort(d);
        return d;
    }

    public long rawBits() { return (long) ITEM_BITS * totalItems; }
}
