package pl.schematicbuilder.core;

import java.util.*;

/**
 * A* po komórkach świata. Liczony porcjami (advance), żeby nigdy nie zatrzymać klatki gry.
 * Poza chodzeniem zna: skok, zejście, drabinę, słupek pod sobą, mostek i przebicie się.
 */
public final class PathFinder {
    public enum Move { START, WALK, UP, DOWN, CLIMB, PILLAR, BRIDGE, DIG, DIG_DOWN, FLY }

    public record Step(int x, int y, int z, Move move) {}

    public enum Status { RUNNING, FOUND, PARTIAL, FAILED }

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[][] DIAG = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private static final class Node {
        final int x, y, z;
        double g = Double.MAX_VALUE, h;
        Node parent;
        Move move;
        boolean closed;

        Node(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
    }

    private record Entry(double f, Node node) {}

    private final Grid grid;
    private final Set<Long> goals;
    private final int tx, ty, tz, maxNodes, maxFall;
    private final Map<Long, Node> nodes = new HashMap<>();
    private final PriorityQueue<Entry> open = new PriorityQueue<>(Comparator.comparingDouble(Entry::f));
    private final boolean flying;
    private int expanded;
    private Node best, end;
    private final Node start;
    private Status status = Status.RUNNING;

    /** goals: klucze z key(); (tx,ty,tz) to blok, w którego pobliże idziemy - tylko dla heurystyki. */
    public PathFinder(Grid grid, int sx, int sy, int sz, Set<Long> goals, int tx, int ty, int tz, int maxNodes, int maxFall) {
        this(grid, sx, sy, sz, goals, tx, ty, tz, maxNodes, maxFall, false);
    }

    public PathFinder(Grid grid, int sx, int sy, int sz, Set<Long> goals, int tx, int ty, int tz, int maxNodes, int maxFall, boolean flying) {
        this.flying = flying;
        this.grid = grid;
        this.goals = goals;
        this.tx = tx; this.ty = ty; this.tz = tz;
        this.maxNodes = maxNodes;
        this.maxFall = maxFall;
        start = node(sx, sy, sz);
        start.g = 0;
        start.h = heuristic(sx, sy, sz);
        start.move = Move.START;
        best = start;
        open.add(new Entry(start.h, start));
        if (goals.isEmpty()) status = Status.FAILED;
    }

    public static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFF) << 38 | ((long) z & 0x3FFFFFF) << 12 | (y & 0xFFF);
    }

    private Node node(int x, int y, int z) {
        return nodes.computeIfAbsent(key(x, y, z), k -> new Node(x, y, z));
    }

    private double heuristic(int x, int y, int z) {
        int dx = Math.abs(x - tx), dz = Math.abs(z - tz), dy = Math.abs(y - ty);
        double flat = Math.max(dx, dz) + 0.414 * Math.min(dx, dz);
        // W powietrzu jest mnóstwo równorzędnych tras, więc tam bardziej liczy się szybkość niż idealna długość.
        if (flying) return 1.6 * (Math.max(0, flat - 4) + Math.max(0, dy - 4));
        return Math.max(0, flat - 6) + Math.max(0, dy - 5);
    }

    private static boolean free(byte c) {
        return c == Grid.OPEN || c == Grid.CLIMB || c == Grid.DOOR;
    }

    private boolean free(int x, int y, int z) {
        return free(grid.cell(x, y, z));
    }

    /** Czy postać mieści się tu stopami w (x,y,z), pomijając podłogę. */
    public static boolean fits(Grid g, int x, int y, int z) {
        byte feet = g.cell(x, y, z);
        if (feet == Grid.LOW) return free(g.cell(x, y + 1, z)) && free(g.cell(x, y + 2, z));
        return free(feet) && free(g.cell(x, y + 1, z));
    }

    public static boolean standable(Grid g, int x, int y, int z) {
        if (!fits(g, x, y, z)) return false;
        byte feet = g.cell(x, y, z);
        return feet == Grid.LOW || feet == Grid.CLIMB || g.cell(x, y - 1, z) == Grid.FULL;
    }

    private double danger(int x, int y, int z) {
        double cost = 0;
        for (int[] d : DIRS) {
            if (grid.cell(x + d[0], y, z + d[1]) == Grid.DANGER) cost += 4;
            if (grid.cell(x + d[0], y - 1, z + d[1]) == Grid.DANGER) cost += 2;
        }
        return cost;
    }

    public Status advance(int budget) {
        while (status == Status.RUNNING && budget-- > 0) {
            Entry e = open.poll();
            if (e == null || expanded >= maxNodes) {
                // Bez pełnej trasy: podejdź najbliżej jak się da, o ile to realny postęp.
                end = best;
                status = best != start && best.h < start.h - 4 ? Status.PARTIAL : Status.FAILED;
                break;
            }
            Node n = e.node;
            if (n.closed) continue;
            n.closed = true;
            expanded++;
            if (goals.contains(key(n.x, n.y, n.z))) {
                end = n;
                status = Status.FOUND;
                break;
            }
            if (n.h < best.h) best = n;
            expand(n);
        }
        return status;
    }

    private void relax(Node from, int x, int y, int z, double cost, Move move) {
        Node to = node(x, y, z);
        if (to.closed) return;
        double g = from.g + cost + danger(x, y, z);
        if (g < to.g - 1e-9) {
            to.g = g;
            to.h = heuristic(x, y, z);
            to.parent = from;
            to.move = move;
            open.add(new Entry(g + to.h, to));
        }
    }

    private void expand(Node n) {
        int x = n.x, y = n.y, z = n.z;
        if (flying) {
            expandFlight(n);
            return;
        }
        byte here = grid.cell(x, y, z);
        boolean low = here == Grid.LOW, ladder = here == Grid.CLIMB;
        // Podłogą może być też blok, który trasa dopiero postawi (słupek, mostek).
        boolean solidFloor = !low && !ladder
                && (grid.cell(x, y - 1, z) == Grid.FULL || n.move == Move.PILLAR || n.move == Move.BRIDGE);
        boolean headroom = free(x, y + 2, z);

        for (int[] d : DIRS) {
            int nx = x + d[0], nz = z + d[1];
            // Stojąc na płycie głowa jest o pół bloku wyżej, więc nad sąsiednią komórką też musi być miejsce.
            boolean raised = low || grid.cell(nx, y, nz) == Grid.LOW;
            if (standable(grid, nx, y, nz) && (!raised || headroom && free(nx, y + 2, nz))) {
                relax(n, nx, y, nz, grid.cell(nx, y, nz) == Grid.DOOR ? 3 : 1, Move.WALK);
            }
            if (headroom && standable(grid, nx, y + 1, nz) && (low || grid.cell(nx, y + 1, nz) != Grid.LOW)) {
                relax(n, nx, y + 1, nz, 2, Move.UP);
            }
            if (free(nx, y, nz) && free(nx, y + 1, nz) && (!low || free(nx, y + 2, nz)) && grid.cell(nx, y - 1, nz) != Grid.FULL) {
                for (int k = 1; k <= (low ? maxFall - 1 : maxFall); k++) {
                    if (standable(grid, nx, y - k, nz)) {
                        relax(n, nx, y - k, nz, 1 + k * 0.7, Move.DOWN);
                        break;
                    }
                    if (!free(nx, y - k, nz)) break;
                }
                if (solidFloor && grid.canScaffold(nx, y - 1, nz)) {
                    relax(n, nx, y, nz, 15, Move.BRIDGE);
                }
            }
            // Przebicie się przez własną ścianę, gdy innej drogi nie ma.
            if (!fits(grid, nx, y, nz) && grid.cell(nx, y - 1, nz) == Grid.FULL) {
                double cost = digCost(nx, y, nz) + digCost(nx, y + 1, nz);
                if (cost < 1000) relax(n, nx, y, nz, 2 + cost, Move.DIG);
            }
        }
        if (!low) {
            for (int[] d : DIAG) {
                int nx = x + d[0], nz = z + d[1];
                if (standable(grid, nx, y, nz) && grid.cell(nx, y, nz) == Grid.OPEN
                        // na skos tylko nad pełną podłogą, inaczej postać spadłaby w narożniku
                        && grid.cell(nx, y - 1, z) == Grid.FULL && grid.cell(x, y - 1, nz) == Grid.FULL
                        && grid.cell(nx, y, z) == Grid.OPEN && grid.cell(nx, y + 1, z) == Grid.OPEN
                        && grid.cell(x, y, nz) == Grid.OPEN && grid.cell(x, y + 1, nz) == Grid.OPEN) {
                    relax(n, nx, y, nz, 1.414, Move.WALK);
                }
            }
        }
        if (ladder && headroom && grid.cell(x, y + 1, z) == Grid.CLIMB) relax(n, x, y + 1, z, 1.5, Move.CLIMB);
        if (ladder && (grid.cell(x, y - 1, z) == Grid.CLIMB)) relax(n, x, y - 1, z, 1.5, Move.CLIMB);
        if (solidFloor && headroom && here == Grid.OPEN && grid.canScaffold(x, y, z)) {
            relax(n, x, y + 1, z, 11, Move.PILLAR);
        }
        if (solidFloor && grid.cell(x, y - 1, z) == Grid.FULL && grid.canBreak(x, y - 1, z)
                && grid.cell(x, y - 2, z) == Grid.FULL) {
            relax(n, x, y - 1, z, 6, Move.DIG_DOWN);
        }
    }

    /** Czy lecąca postać mieści się stopami w (x,y,z). Płot sięga pół bloku wyżej, więc tuż nad nim się nie wisi. */
    public static boolean flyable(Grid g, int x, int y, int z) {
        return g.cell(x, y, z) == Grid.OPEN && g.cell(x, y + 1, z) == Grid.OPEN && g.cell(x, y - 1, z) != Grid.BLOCKED;
    }

    private void expandFlight(Node n) {
        int x = n.x, y = n.y, z = n.z;
        for (int i = 0; i < 6; i++) {
            int nx = x + (i < 4 ? DIRS[i][0] : 0), nz = z + (i < 4 ? DIRS[i][1] : 0), ny = y + (i == 4 ? 1 : i == 5 ? -1 : 0);
            if (flyable(grid, nx, ny, nz)) relax(n, nx, ny, nz, grid.cell(nx, ny + 2, nz) == Grid.OPEN ? 1 : 5, Move.FLY);
            else {
                double cost = flightDig(nx, ny, nz) + flightDig(nx, ny + 1, nz);
                if (cost > 0 && cost < 1000) relax(n, nx, ny, nz, 2 + cost, Move.DIG);
            }
        }
        for (int[] d : DIAG) {
            if (flyable(grid, x + d[0], y, z + d[1]) && flyable(grid, x + d[0], y, z) && flyable(grid, x, y, z + d[1])) {
                relax(n, x + d[0], y, z + d[1], 1.414, Move.FLY);
            }
        }
    }

    private double flightDig(int x, int y, int z) {
        byte c = grid.cell(x, y, z);
        if (c == Grid.OPEN) return 0;
        return c != Grid.DANGER && c != Grid.UNKNOWN && grid.canBreak(x, y, z) ? 25 : 1000;
    }

    /** Czy między środkami dwóch komórek można przelecieć w linii prostej. */
    private boolean clearLine(Step a, Step b) {
        double dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z, len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len > 32) return false;
        int steps = (int) Math.ceil(len / 0.2);
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps, px = a.x + 0.5 + dx * t, py = a.y + dy * t, pz = a.z + 0.5 + dz * t;
            for (int cx = (int) Math.floor(px - 0.45); cx <= (int) Math.floor(px + 0.45); cx++)
                for (int cz = (int) Math.floor(pz - 0.45); cz <= (int) Math.floor(pz + 0.45); cz++)
                    for (int cy = (int) Math.floor(py + 0.01); cy <= (int) Math.floor(py + 1.99); cy++)
                        if (grid.cell(cx, cy, cz) != Grid.OPEN) return false;
        }
        return true;
    }

    /** Prostuje lot: zostają tylko punkty, w których trzeba skręcić, oraz przebicia. */
    private List<Step> straighten(List<Step> in) {
        List<Step> out = new ArrayList<>();
        int i = 0;
        out.add(in.get(0));
        while (i < in.size() - 1) {
            int j = i + 1;
            if (in.get(j).move != Move.DIG) {
                while (j + 1 < in.size() && in.get(j + 1).move != Move.DIG && clearLine(in.get(i), in.get(j + 1))) j++;
            }
            out.add(in.get(j));
            i = j;
        }
        return out;
    }

    private double digCost(int x, int y, int z) {
        byte c = grid.cell(x, y, z);
        if (free(c)) return 0;
        return c != Grid.DANGER && c != Grid.UNKNOWN && grid.canBreak(x, y, z) ? 25 : 1000;
    }

    public List<Step> path() {
        LinkedList<Step> out = new LinkedList<>();
        for (Node n = end; n != null; n = n.parent) out.addFirst(new Step(n.x, n.y, n.z, n.move));
        return flying ? straighten(new ArrayList<>(out)) : new ArrayList<>(out);
    }

    public int expanded() {
        return expanded;
    }
}
