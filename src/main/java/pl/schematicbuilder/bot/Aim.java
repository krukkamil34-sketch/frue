package pl.schematicbuilder.bot;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.VerticallyAttachableBlockItem;
import net.minecraft.block.AbstractChestBlock;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.enums.ChestType;
import net.minecraft.block.HangingSignBlock;
import net.minecraft.block.CandleBlock;
import net.minecraft.block.SeaPickleBlock;
import net.minecraft.block.FlowerbedBlock;
import net.minecraft.block.TurtleEggBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import pl.schematicbuilder.plan.BlockRules;

import java.util.Arrays;

/**
 * Szuka miejsca, w które trzeba kliknąć. Zamiast wyjątków dla schodów, drzwi czy obserwatorów pyta samą grę,
 * jaki blok powstałby po kliknięciu z danego miejsca, i wybiera kliknięcie dające dokładnie ten ze schematu.
 */
public final class Aim {
    public record Click(BlockPos block, Direction side, Vec3d point, boolean sneak, float yaw, float pitch) {}

    public static final double STAND_EYE = 1.62, SNEAK_EYE = 1.27;
    private static final double[][] POINTS = {{.5, .5}, {.5, .2}, {.5, .8}, {.2, .5}, {.8, .5}, {.2, .2}, {.8, .2}, {.2, .8}, {.8, .8}};

    /** Postać wisi w powietrzu: wtedy klawisz skradania nie obniża oczu, a skradać się zwykle nie trzeba. */
    public static boolean hover;

    private Aim() {}

    public static double eye(boolean sneak) {
        return sneak && !hover ? SNEAK_EYE : STAND_EYE;
    }

    /** Kontekst stawiania liczony dla dowolnego miejsca i kierunku patrzenia, bez ruszania gracza. */
    private static final class Context extends ItemPlacementContext {
        private static boolean pendingSneak;
        private final boolean ready;
        private final float yaw, pitch;
        private final boolean sneak;

        Context(World world, ItemStack stack, BlockHitResult hit, float yaw, float pitch, boolean sneak) {
            super(world, null, Hand.MAIN_HAND, stack, hit);
            this.yaw = yaw;
            this.pitch = pitch;
            this.sneak = sneak;
            ready = true;
        }

        static Context of(World world, ItemStack stack, BlockHitResult hit, float yaw, float pitch, boolean sneak) {
            pendingSneak = sneak; // konstruktor bazowy pyta o skradanie, zanim ustawimy pola
            return new Context(world, stack, hit, yaw, pitch, sneak);
        }

        @Override public boolean shouldCancelInteraction() { return ready ? sneak : pendingSneak; }
        @Override public float getPlayerYaw() { return yaw; }
        @Override public Direction getHorizontalPlayerFacing() { return Direction.fromHorizontalDegrees(yaw); }
        @Override public Direction getPlayerLookDirection() { return order(yaw, pitch)[0]; }
        @Override public Direction getVerticalPlayerLookDirection() { return pitch < 0 ? Direction.UP : Direction.DOWN; }

        @Override
        public Direction[] getPlacementDirections() {
            Direction[] dirs = order(yaw, pitch);
            if (canReplaceExisting()) return dirs;
            Direction first = getSide().getOpposite();
            int i = 0;
            while (i < dirs.length && dirs[i] != first) i++;
            if (i > 0) {
                System.arraycopy(dirs, 0, dirs, 1, i);
                dirs[0] = first;
            }
            return dirs;
        }
    }

    private static Direction[] order(float yaw, float pitch) {
        Vec3d look = vector(yaw, pitch);
        Direction[] dirs = Direction.values().clone();
        Arrays.sort(dirs, (a, b) -> Double.compare(dot(look, b), dot(look, a)));
        return dirs;
    }

    private static double dot(Vec3d v, Direction d) {
        return v.x * d.getOffsetX() + v.y * d.getOffsetY() + v.z * d.getOffsetZ();
    }

    public static Vec3d vector(float yaw, float pitch) {
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        return new Vec3d(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p));
    }

    public static float yaw(Vec3d from, Vec3d to) {
        return MathHelper.wrapDegrees((float) Math.toDegrees(Math.atan2(to.z - from.z, to.x - from.x)) - 90f);
    }

    public static float pitch(Vec3d from, Vec3d to) {
        double dx = to.x - from.x, dz = to.z - from.z;
        return (float) MathHelper.clamp(-Math.toDegrees(Math.atan2(to.y - from.y, Math.sqrt(dx * dx + dz * dz))), -90, 90);
    }

    public static BlockHitResult ray(World world, Vec3d eye, float yaw, float pitch, double reach) {
        return world.raycast(new RaycastContext(eye, eye.add(vector(yaw, pitch).multiply(reach)),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, ShapeContext.absent()));
    }

    /** Jaki blok powstanie w target po takim kliknięciu; null gdy żaden. */
    public static BlockState predict(World world, BlockPos target, BlockState wanted, ItemStack stack,
                                     BlockHitResult hit, float yaw, float pitch, boolean sneak) {
        try {
            Context ctx = Context.of(world, stack, hit, yaw, pitch, sneak);
            if (!ctx.getBlockPos().equals(target) || !ctx.canPlace()) return null;
            if (stack.getItem() instanceof VerticallyAttachableBlockItem) {
                // Pochodnie, znaki itp.: przedmiot sam wybiera wersję stojącą lub ścienną według klikniętej strony.
                boolean wall = wanted.getBlock() != net.minecraft.block.Block.getBlockFromItem(stack.getItem());
                Direction needed = wanted.getBlock() instanceof HangingSignBlock ? Direction.DOWN : Direction.UP;
                if (wall ? hit.getSide().getAxis().isVertical() : hit.getSide() != needed) return null;
            }
            BlockState made = wanted.getBlock().getPlacementState(ctx);
            return made != null && made.canPlaceAt(world, target) ? made : null;
        } catch (RuntimeException e) {
            return null; // blok z innego moda, który wymaga prawdziwego gracza
        }
    }

    /** Czy obok jest cokolwiek, o co można oprzeć blok. */
    public static boolean hasNeighbour(World world, BlockPos target) {
        for (Direction d : Direction.values()) if (clickable(world, target.offset(d))) return true;
        return false;
    }

    public static boolean clickable(World world, BlockPos p) {
        BlockState s = world.getBlockState(p);
        return !s.isAir() && !s.isReplaceable() && !s.getOutlineShape(world, p).isEmpty();
    }

    /** Kliknięcie stawiające wanted w target, gdy stopy są w feet. onSelf = dokładanie do istniejącego bloku. */
    public static Click place(World world, BlockPos target, BlockState wanted, ItemStack stack, Vec3d feet, double reach, boolean onSelf) {
        boolean noSneak = wanted.getBlock() instanceof CandleBlock || wanted.getBlock() instanceof SeaPickleBlock
                || wanted.getBlock() instanceof TurtleEggBlock || wanted.getBlock() instanceof FlowerbedBlock;
        if (wanted.contains(ChestBlock.CHEST_TYPE) && wanted.get(ChestBlock.CHEST_TYPE) != ChestType.SINGLE) {
            // Połówki podwójnej skrzyni łączą się same tylko bez skradania.
            return place(world, target, wanted, stack, feet, reach, onSelf, false);
        }
        if (hover) {
            Click c = place(world, target, wanted, stack, feet, reach, onSelf, false);
            // Kucnięcie na moment tylko wtedy, gdy oprzeć się można wyłącznie o skrzynię, stół itp.
            return c != null || noSneak && onSelf ? c : place(world, target, wanted, stack, feet, reach, onSelf, true);
        }
        // Skradanie chroni przed spadnięciem i przed otwarciem klikniętej skrzyni.
        Click c = noSneak && onSelf ? null : place(world, target, wanted, stack, feet, reach, onSelf, true);
        if (c == null && (noSneak || wanted.getBlock() instanceof AbstractChestBlock)) {
            c = place(world, target, wanted, stack, feet, reach, onSelf, false);
        }
        return c;
    }

    private static Click place(World world, BlockPos target, BlockState wanted, ItemStack stack, Vec3d feet,
                               double reach, boolean onSelf, boolean sneak) {
        Vec3d eye = feet.add(0, eye(sneak), 0);
        BlockState now = world.getBlockState(target);
        for (Direction d : Direction.values()) {
            BlockPos n = onSelf ? target : target.offset(d);
            if (!onSelf && !clickable(world, n)) continue;
            Direction side = d.getOpposite();
            VoxelShape shape = world.getBlockState(n).getOutlineShape(world, n);
            if (shape.isEmpty()) continue;
            // Bez skradania kliknięcie w skrzynię czy drzwi by je otworzyło.
            if (!sneak && !onSelf && interactive(world.getBlockState(n))) continue;
            Box box = shape.getBoundingBox();
            for (double[] uv : POINTS) {
                Vec3d point = point(n, box, side, uv[0], uv[1]);
                Vec3d toEye = eye.subtract(point);
                if (dot(toEye, side) <= 0.01 || toEye.lengthSquared() > reach * reach) continue;
                float yaw = yaw(eye, point), pitch = pitch(eye, point);
                BlockState made = predict(world, target, wanted, stack, new BlockHitResult(point, side, n, false), yaw, pitch, sneak);
                if (made == null || !improves(now, made, wanted, onSelf)) continue;
                BlockHitResult hit = ray(world, eye, yaw, pitch, reach);
                if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(n) || hit.getSide() != side) continue;
                made = predict(world, target, wanted, stack, hit, yaw, pitch, sneak);
                if (made != null && improves(now, made, wanted, onSelf)) return new Click(n, side, point, sneak, yaw, pitch);
            }
        }
        return null;
    }

    static boolean interactive(BlockState s) {
        return s.hasBlockEntity() || s.isOf(Blocks.CRAFTING_TABLE) || s.contains(net.minecraft.state.property.Properties.OPEN)
                || s.getBlock() instanceof net.minecraft.block.AnvilBlock;
    }

    public static boolean improves(BlockState now, BlockState made, BlockState wanted, boolean onSelf) {
        return BlockRules.acceptable(made, wanted) && (!onSelf || made != now);
    }

    private static Vec3d point(BlockPos p, Box b, Direction side, double u, double v) {
        double x = MathHelper.lerp(u, b.minX, b.maxX), y = MathHelper.lerp(v, b.minY, b.maxY), z = MathHelper.lerp(u, b.minZ, b.maxZ);
        switch (side) {
            case UP -> { y = b.maxY; z = MathHelper.lerp(v, b.minZ, b.maxZ); }
            case DOWN -> { y = b.minY; z = MathHelper.lerp(v, b.minZ, b.maxZ); }
            case NORTH -> z = b.minZ;
            case SOUTH -> z = b.maxZ;
            case WEST -> x = b.minX;
            case EAST -> x = b.maxX;
        }
        return new Vec3d(p.getX() + x, p.getY() + y, p.getZ() + z);
    }

    /** Punkt na samym bloku target, widoczny z feet - do niszczenia i klikania. */
    public static Click touch(World world, BlockPos target, Vec3d feet, double reach, boolean sneak) {
        VoxelShape shape = world.getBlockState(target).getOutlineShape(world, target);
        if (shape.isEmpty()) return null;
        Vec3d eye = feet.add(0, eye(sneak), 0);
        Box box = shape.getBoundingBox();
        for (Direction side : Direction.values()) {
            for (double[] uv : POINTS) {
                Vec3d point = point(target, box, side, uv[0], uv[1]);
                Vec3d toEye = eye.subtract(point);
                if (dot(toEye, side) <= 0.01 || toEye.lengthSquared() > reach * reach) continue;
                float yaw = yaw(eye, point), pitch = pitch(eye, point);
                BlockHitResult hit = ray(world, eye, yaw, pitch, reach);
                if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(target)) {
                    return new Click(target, hit.getSide(), point, sneak, yaw, pitch);
                }
            }
        }
        return null;
    }
}
