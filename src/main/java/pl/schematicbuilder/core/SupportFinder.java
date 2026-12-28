package pl.schematicbuilder.core;

import java.util.*;

/** Najkrótszy łańcuch pustych komórek od czegoś stałego do miejsca, które nie ma się czego trzymać. */
public final class SupportFinder {
    public interface Cells {
        boolean solid(int x, int y, int z);
        boolean free(int x, int y, int z);
    }

    private SupportFinder() {}

    /** Zwraca komórki do podparcia w kolejności stawiania; null gdy się nie da, pusta lista gdy już jest oparcie. */
    public static List<int[]> chain(Cells c, int x, int y, int z, int maxLength) {
        int[][] dirs = {{0, -1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}};
        Map<Long, int[]> parent = new HashMap<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        int[] root = {x, y, z, 0};
        queue.add(root);
        parent.put(PathFinder.key(x, y, z), null);
        while (!queue.isEmpty()) {
            int[] n = queue.poll();
            for (int[] d : dirs) {
                if (!c.solid(n[0] + d[0], n[1] + d[1], n[2] + d[2])) continue;
                List<int[]> out = new ArrayList<>();
                for (int[] p = n; p != root; p = parent.get(PathFinder.key(p[0], p[1], p[2]))) out.add(p);
                return out;
            }
            if (n[3] >= maxLength || parent.size() > 60_000) continue;
            for (int[] d : dirs) {
                int[] m = {n[0] + d[0], n[1] + d[1], n[2] + d[2], n[3] + 1};
                long k = PathFinder.key(m[0], m[1], m[2]);
                if (parent.containsKey(k) || !c.free(m[0], m[1], m[2])) continue;
                parent.put(k, n);
                queue.add(m);
            }
        }
        return null;
    }
}
