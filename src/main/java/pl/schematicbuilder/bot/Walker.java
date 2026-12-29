package pl.schematicbuilder.bot;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import pl.schematicbuilder.BuildConfig;
import pl.schematicbuilder.core.Grid;
import pl.schematicbuilder.core.PathFinder;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Prowadzi postać krok po kroku po wyznaczonej trasie. */
public final class Walker {
    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final Body body;
    private final Hands hands;
    private final Backpack backpack;
    private final BuildConfig config;
    private final Consumer<BlockPos> scaffoldPlaced, dug;
    private final Supplier<WorldGrid> grid;
    private List<PathFinder.Step> path = List.of();
    private int at, ticks, lost, arrived, slow, detour;

    public Walker(Body body, Hands hands, Backpack backpack, BuildConfig config, Supplier<WorldGrid> grid,
                  Consumer<BlockPos> scaffoldPlaced, Consumer<BlockPos> dug) {
        this.body = body;
        this.hands = hands;
        this.backpack = backpack;
        this.config = config;
        this.grid = grid;
        this.scaffoldPlaced = scaffoldPlaced;
        this.dug = dug;
    }

    public void follow(List<PathFinder.Step> steps) {
        path = steps;
        at = 1;
        ticks = lost = arrived = slow = detour = 0;
        hands.reset();
    }

    /** Komórka, w której stoją stopy; gdy postać wystaje za krawędź - ta, która ją naprawdę trzyma. */
    public BlockPos foot() {
        ClientPlayerEntity p = mc.player;
        int y = (int) Math.floor(p.getY() + 0.2);
        BlockPos here = BlockPos.ofFloored(p.getX(), y + 0.5, p.getZ());
        if (Aim.hover) return BlockPos.ofFloored(p.getX(), p.getY() + 0.05, p.getZ());
        Grid g = grid.get();
        if (PathFinder.standable(g, here.getX(), y, here.getZ())) return here;
        BlockPos best = here;
        double bestDist = 0.65;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            BlockPos c = here.add(dx, 0, dz);
            double ex = Math.max(0, Math.abs(c.getX() + 0.5 - p.getX()) - 0.5), ez = Math.max(0, Math.abs(c.getZ() + 0.5 - p.getZ()) - 0.5);
            double d = Math.max(ex, ez);
            if (d < Math.min(bestDist, 0.31) && PathFinder.standable(g, c.getX(), y, c.getZ())) {
                bestDist = d;
                best = c;
            }
        }
        return best;
    }

    private boolean deepEdge(PathFinder.Step s) {
        Grid g = grid.get();
        for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            boolean drop = true;
            for (int k = 0; k <= 3 && drop; k++) drop = g.cell(s.x() + d[0], s.y() - k, s.z() + d[1]) == Grid.OPEN;
            if (drop || g.cell(s.x() + d[0], s.y() - 1, s.z() + d[1]) == Grid.DANGER) return true;
        }
        return false;
    }

    private boolean closedDoor(BlockPos p) {
        BlockState s = mc.world.getBlockState(p);
        return grid.get().cell(p.getX(), p.getY(), p.getZ()) == Grid.DOOR && s.contains(Properties.OPEN) && !s.get(Properties.OPEN);
    }

    private Hands.Result dig(BlockPos b) {
        Hands.Result r = hands.breakBlock(b);
        if (r == Hands.Result.OK) dug.accept(b);
        return r == Hands.Result.FAIL ? r : Hands.Result.BUSY;
    }

    private double distance(PathFinder.Step s) {
        ClientPlayerEntity p = mc.player;
        return Math.hypot(s.x() + 0.5 - p.getX(), s.z() + 0.5 - p.getZ());
    }

    private Hands.Result fly() {
        if (path.isEmpty()) return Hands.Result.OK;
        PathFinder.Step s = path.get(Math.min(at, path.size() - 1));
        if (++ticks > 160) return Hands.Result.FAIL;
        // Zaczepiła o narożnik: najpierw wyrównaj do środka komórki, z której leci, potem ruszaj dalej.
        Vec3d v = mc.player.getVelocity();
        slow = v.x * v.x + v.y * v.y + v.z * v.z < 0.0002 ? slow + 1 : 0;
        if (slow > 4 && detour <= 0 && at > 0) detour = 14;
        if (detour > 0 && at > 0 && s.move() != PathFinder.Move.DIG) {
            PathFinder.Step back = path.get(Math.min(at, path.size() - 1) - 1);
            if (--detour == 0) slow = -10;
            if (body.fly(back.x(), back.y(), back.z())) detour = 0;
            return Hands.Result.BUSY;
        }
        if (s.move() == PathFinder.Move.DIG) {
            for (int dy = 1; dy >= 0; dy--) {
                BlockPos b = new BlockPos(s.x(), s.y() + dy, s.z());
                if (grid.get().cell(b.getX(), b.getY(), b.getZ()) != Grid.OPEN) return dig(b);
            }
        }
        double up = mc.player.getY() - s.y();
        boolean settled = body.fly(s.x(), s.y(), s.z());
        boolean there = distance(s) < 0.25 && up > -0.05 && up < 0.45;
        if (at >= path.size() - 1) { // wystarczy, że postać na pewno tu wyhamuje - ręce mogą już pracować
            return there || settled ? Hands.Result.OK : Hands.Result.BUSY;
        }
        if (there) {
            at++;
            ticks = 0;
        }
        return Hands.Result.BUSY;
    }

    public Hands.Result tick() {
        if (Aim.hover) return fly();
        ClientPlayerEntity p = mc.player;
        if (at >= path.size()) {
            PathFinder.Step end = path.isEmpty() ? null : path.get(path.size() - 1);
            double off = end == null ? 0 : Math.hypot(end.x() + 0.5 - p.getX(), end.z() + 0.5 - p.getZ());
            boolean sneak = end != null && deepEdge(end);
            if (off > 0.12 && arrived++ < 25) body.walk(end.x() + 0.5, end.z() + 0.5, sneak || off < 0.35, false);
            else {
                body.stop(sneak);
                if (body.still() || arrived++ > 60) return Hands.Result.OK;
            }
            return Hands.Result.BUSY;
        }
        PathFinder.Step s = path.get(at), prev = path.get(at - 1);
        boolean slow = s.move() == PathFinder.Move.PILLAR || s.move() == PathFinder.Move.BRIDGE
                || s.move() == PathFinder.Move.DIG || s.move() == PathFinder.Move.DIG_DOWN;
        if (++ticks > (slow ? 700 : 80)) return Hands.Result.FAIL;

        BlockPos foot = foot();
        double cx = s.x() + 0.5, cz = s.z() + 0.5, off = Math.hypot(cx - p.getX(), cz - p.getZ());
        boolean climbing = p.isClimbing();
        boolean inCell = foot.getX() == s.x() && foot.getY() == s.y() && foot.getZ() == s.z();
        if (inCell && off < 0.4 && (p.isOnGround() || climbing)) {
            at++;
            ticks = lost = 0;
            return Hands.Result.BUSY;
        }
        double fromPrev = Math.hypot(prev.x() + 0.5 - p.getX(), prev.z() + 0.5 - p.getZ());
        lost = off > 2 && fromPrev > 2 || p.isOnGround() && p.getY() < Math.min(s.y(), prev.y()) - 0.9 ? lost + 1 : 0;
        if (lost > 10) return Hands.Result.FAIL;

        switch (s.move()) {
            case PILLAR -> {
                BlockPos fill = new BlockPos(s.x(), s.y() - 1, s.z());
                if (!mc.world.getBlockState(fill).isReplaceable() && !mc.world.getBlockState(fill).isAir()) {
                    body.stop(false);
                    return Hands.Result.BUSY; // blok już jest, czekamy na wylądowanie
                }
                Item item = backpack.scaffold();
                if (item == null) return Hands.Result.FAIL;
                Hands.Result r = hands.placeBelow(fill, item);
                if (r == Hands.Result.OK) scaffoldPlaced.accept(fill);
                return r == Hands.Result.FAIL ? r : Hands.Result.BUSY;
            }
            case BRIDGE -> {
                BlockPos floor = new BlockPos(s.x(), s.y() - 1, s.z());
                if (grid.get().cell(floor.getX(), floor.getY(), floor.getZ()) == Grid.FULL) {
                    body.walk(cx, cz, true, false);
                    return Hands.Result.BUSY;
                }
                double out = (p.getX() - prev.x() - 0.5) * (s.x() - prev.x()) + (p.getZ() - prev.z() - 0.5) * (s.z() - prev.z());
                if (out < 0.68 && !(out > 0.55 && ticks > 60)) {
                    // Skradanie nie pozwala spaść, więc można bezpiecznie wychylić się za krawędź.
                    body.walk(cx, cz, true, false);
                    return Hands.Result.BUSY;
                }
                Item item = backpack.scaffold();
                if (item == null) return Hands.Result.FAIL;
                Hands.Result r = hands.place(floor, Block.getBlockFromItem(item).getDefaultState(), item, false);
                if (r == Hands.Result.OK) scaffoldPlaced.accept(floor);
                return r == Hands.Result.FAIL ? r : Hands.Result.BUSY;
            }
            case DIG -> {
                for (int dy = 1; dy >= 0; dy--) {
                    BlockPos b = new BlockPos(s.x(), s.y() + dy, s.z());
                    byte c = grid.get().cell(b.getX(), b.getY(), b.getZ());
                    if (c == Grid.OPEN || c == Grid.DOOR || c == Grid.CLIMB) continue;
                    return dig(b);
                }
                body.walk(cx, cz, false, false);
            }
            case DIG_DOWN -> {
                BlockPos b = new BlockPos(s.x(), s.y(), s.z());
                if (grid.get().cell(b.getX(), b.getY(), b.getZ()) != Grid.OPEN) {
                    if (off > 0.25) body.walk(cx, cz, true, false);
                    else return dig(b);
                } else body.walk(cx, cz, false, false); // zejdź z krawędzi sąsiedniego bloku i opadnij
            }
            case CLIMB -> {
                body.walk(cx, cz, false, false);
                body.input().jump = s.y() > prev.y();
            }
            default -> {
                for (int dy = 0; dy <= 1; dy++) {
                    BlockPos door = new BlockPos(s.x(), s.y() + dy, s.z());
                    if (closedDoor(door)) return hands.use(door) == Hands.Result.FAIL ? Hands.Result.FAIL : Hands.Result.BUSY;
                }
                boolean careful = s.move() == PathFinder.Move.WALK && deepEdge(s);
                boolean straight = at + 1 < path.size() && path.get(at + 1).move() == PathFinder.Move.WALK && s.move() == PathFinder.Move.WALK;
                body.walk(cx, cz, careful, !config.precise && straight);
                if (s.move() == PathFinder.Move.UP) {
                    double rise = grid.get().feetY(s.x(), s.y(), s.z()) - p.getY();
                    body.input().jump = climbing || p.isOnGround() && rise > 0.6 && off < 1.45;
                } else if (s.move() == PathFinder.Move.DOWN && off < 0.25 && !p.isOnGround()) {
                    body.stop(false); // nad celem - opadamy prosto w dół
                }
            }
        }
        return Hands.Result.BUSY;
    }
}
