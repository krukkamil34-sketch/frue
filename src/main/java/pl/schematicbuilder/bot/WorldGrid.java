package pl.schematicbuilder.bot;

import net.minecraft.block.*;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import pl.schematicbuilder.core.Grid;
import pl.schematicbuilder.plan.BlockRules;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Prawdziwy świat widziany oczami wyszukiwarki trasy. */
public final class WorldGrid implements Grid {
    private static final Map<BlockState, Byte> CACHE = new IdentityHashMap<>();

    private final ClientWorld world;
    private final Box bounds;
    private final Set<Long> scaffolds;
    private final Predicate<BlockPos> mayBreak;
    private final boolean scaffolding;
    /** Komórka, w której zaraz ma stanąć właściwy blok - trasa nie może jej zająć rusztowaniem. */
    public BlockPos reserved;
    private final BlockPos.Mutable pos = new BlockPos.Mutable();

    public WorldGrid(ClientWorld world, Box bounds, Set<Long> scaffolds, boolean scaffolding, Predicate<BlockPos> mayBreak) {
        this.world = world;
        this.bounds = bounds;
        this.scaffolds = scaffolds;
        this.scaffolding = scaffolding;
        this.mayBreak = mayBreak;
    }

    public boolean scaffolding() { return scaffolding; }

    public boolean loaded(int x, int z) {
        return world.getChunkManager().isChunkLoaded(x >> 4, z >> 4);
    }

    @Override
    public byte cell(int x, int y, int z) {
        if (x < bounds.minX || x > bounds.maxX || z < bounds.minZ || z > bounds.maxZ || y < bounds.minY || y > bounds.maxY
                || !loaded(x, z)) return UNKNOWN;
        BlockState s = world.getBlockState(pos.set(x, y, z));
        Byte known = CACHE.get(s);
        if (known == null) {
            known = classify(s);
            CACHE.put(s, known);
        }
        return known;
    }

    private byte classify(BlockState s) {
        if (s.isAir()) return OPEN;
        Block b = s.getBlock();
        if (!s.getFluidState().isEmpty() || b instanceof AbstractFireBlock || b instanceof CampfireBlock || b instanceof CactusBlock
                || b instanceof SweetBerryBushBlock || b instanceof MagmaBlock || b instanceof CobwebBlock || b instanceof PowderSnowBlock
                || b instanceof WitherRoseBlock || b instanceof PointedDripstoneBlock || b instanceof NetherPortalBlock
                || b instanceof EndPortalBlock) return DANGER;
        if (s.isIn(BlockTags.CLIMBABLE) && !(b instanceof ScaffoldingBlock)) return CLIMB;
        if (b instanceof DoorBlock && BlockRules.id(b).contains("iron_")) return s.get(Properties.OPEN) ? OPEN : BLOCKED;
        if (b instanceof DoorBlock || b instanceof FenceGateBlock) return DOOR;
        if (b instanceof PaneBlock || b instanceof AbstractCauldronBlock || b instanceof HopperBlock || b instanceof ComposterBlock) return BLOCKED;
        VoxelShape shape = s.getCollisionShape(world, pos);
        if (shape.isEmpty()) return OPEN;
        double top = shape.getMax(Direction.Axis.Y);
        if (top <= 0.5626) return LOW;
        Box box = shape.getBoundingBox();
        boolean wide = box.minX <= 0.13 && box.minZ <= 0.13 && box.maxX >= 0.87 && box.maxZ >= 0.87;
        return top >= 0.8 && top <= 1.001 && wide ? FULL : BLOCKED;
    }

    /** Wysokość, na której stoją stopy w tej komórce. */
    public double feetY(int x, int y, int z) {
        if (cell(x, y, z) != LOW) return y;
        return y + world.getBlockState(pos.set(x, y, z)).getCollisionShape(world, pos).getMax(Direction.Axis.Y);
    }

    @Override
    public boolean canScaffold(int x, int y, int z) {
        if (!scaffolding || cell(x, y, z) == UNKNOWN) return false;
        if (reserved != null && reserved.getX() == x && reserved.getY() == y && reserved.getZ() == z) return false;
        BlockState s = world.getBlockState(pos.set(x, y, z));
        return s.isAir() || !s.getFluidState().isEmpty() && s.isReplaceable();
    }

    @Override
    public boolean canBreak(int x, int y, int z) {
        pos.set(x, y, z);
        if (scaffolds.contains(pos.asLong())) return true;
        BlockState s = world.getBlockState(pos);
        // Skrzyń i innych bloków z zawartością nigdy nie przebijamy dla skrótu.
        return !s.hasBlockEntity() && s.getHardness(world, pos) >= 0 && mayBreak.test(pos);
    }
}
