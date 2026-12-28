package pl.schematicbuilder.plan;

import net.minecraft.block.*;
import net.minecraft.block.enums.SlabType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;

import java.util.Set;

/** Wiedza o blokach: co stawia się samo, co trzeba dokliknąć, a czego nie da się postawić ręką. */
public final class BlockRules {
    public enum Kind { AIR, PRIMARY, SECONDARY, UNSUPPORTED, SKIPPED }

    /** Co trzeba zrobić z komórką, żeby zgadzała się ze schematem. */
    public enum Status { DONE, EMPTY, STACK, ADJUST, WRONG }

    /** Cechy, które gra ustala sama (sąsiedzi, prąd, wzrost) - nie da się ich wybrać przy stawianiu. */
    private static final Set<String> DERIVED = Set.of("waterlogged", "powered", "lit", "distance", "persistent",
            "triggered", "extended", "in_wall", "enabled", "occupied", "attached", "disarmed", "instrument", "note",
            "power", "age", "moisture", "level", "locked", "signal_fire", "snowy", "conditional", "shape", "stage",
            "has_book", "has_record", "honey_level", "hatch", "bites", "charges", "berries", "tilt", "crafting",
            "unstable", "bottom", "drag", "short", "leaves", "thickness", "sculk_sensor_phase", "bloom", "can_summon",
            "shrieking", "ominous", "trial_spawner_state", "vault_state", "cracked", "dusted", "attachment", "eye",
            "has_bottle_0", "has_bottle_1", "has_bottle_2", "slot_0_occupied", "slot_1_occupied", "slot_2_occupied",
            "slot_3_occupied", "tip", "active", "natural", "creaking_heart_state", "slot_4_occupied", "slot_5_occupied");
    private static final Set<String> SIDES = Set.of("north", "south", "east", "west", "up", "down");
    /** Cechy zmieniane kliknięciem prawym przyciskiem po postawieniu. */
    private static final Set<String> CLICKED = Set.of("delay", "mode", "open", "inverted");
    /** Cechy zwiększane przez dostawienie kolejnego przedmiotu. */
    private static final Set<String> STACKED = Set.of("layers", "candles", "pickles", "eggs", "flower_amount");

    private BlockRules() {}

    public static Kind kind(BlockState s) {
        if (s.isAir() || s.isOf(Blocks.STRUCTURE_VOID)) return Kind.AIR;
        if (s.isOf(Blocks.PISTON_HEAD) || s.isOf(Blocks.MOVING_PISTON) || s.isOf(Blocks.BUBBLE_COLUMN)) return Kind.SECONDARY;
        if (s.contains(Properties.DOUBLE_BLOCK_HALF)
                && s.get(Properties.DOUBLE_BLOCK_HALF) == net.minecraft.block.enums.DoubleBlockHalf.UPPER) return Kind.SECONDARY;
        if (s.contains(Properties.BED_PART)
                && s.get(Properties.BED_PART) == net.minecraft.block.enums.BedPart.HEAD) return Kind.SECONDARY;
        if (s.isOf(Blocks.PALE_MOSS_CARPET) && !s.get(Properties.BOTTOM)) return Kind.SECONDARY;
        return item(s) instanceof BlockItem ? Kind.PRIMARY : Kind.UNSUPPORTED;
    }

    /** Bloki, których nie da się postawić wprost, zamieniamy na najbliższy możliwy odpowiednik. */
    public static BlockState substitute(BlockState s) {
        Block b = s.getBlock();
        if (b == Blocks.FARMLAND || b == Blocks.DIRT_PATH) return Blocks.DIRT.getDefaultState();
        if (b instanceof FlowerPotBlock && b != Blocks.FLOWER_POT) return Blocks.FLOWER_POT.getDefaultState();
        if (b instanceof AbstractCauldronBlock && b != Blocks.CAULDRON) return Blocks.CAULDRON.getDefaultState();
        if (b instanceof CandleCakeBlock) return Blocks.CAKE.getDefaultState();
        return s;
    }

    public static Item item(BlockState s) {
        return s.getBlock().asItem();
    }

    public static int itemCount(BlockState s) {
        if (s.getBlock() instanceof SlabBlock && s.get(SlabBlock.TYPE) == SlabType.DOUBLE) return 2;
        for (Property<?> p : s.getProperties()) {
            if (p instanceof IntProperty ip && STACKED.contains(p.getName())) return s.get(ip);
        }
        return 1;
    }

    /** Ozdoby i elementy trzymające się innych bloków - stawiane na końcu warstwy. */
    public static boolean attached(BlockState s) {
        Block b = s.getBlock();
        return b instanceof TorchBlock || b instanceof AbstractSignBlock || b instanceof ButtonBlock || b instanceof LeverBlock
                || b instanceof DoorBlock || b instanceof BedBlock || b instanceof LadderBlock || b instanceof RedstoneWireBlock
                || b instanceof AbstractRedstoneGateBlock || b instanceof AbstractRailBlock || b instanceof PlantBlock
                || b instanceof CarpetBlock || b instanceof AbstractPressurePlateBlock || b instanceof LanternBlock
                || b instanceof AbstractBannerBlock || b instanceof AbstractSkullBlock || b instanceof VineBlock
                || b instanceof MultifaceGrowthBlock || b instanceof TripwireHookBlock || b instanceof TripwireBlock
                || b instanceof CandleBlock || b instanceof FlowerPotBlock || b instanceof BellBlock
                || b instanceof AbstractChestBlock || b instanceof TrapdoorBlock;
    }

    private static boolean manySided(Block b) {
        return b instanceof VineBlock || b instanceof MultifaceGrowthBlock;
    }

    private static boolean openable(Block b) {
        return !Registries.BLOCK.getId(b).getPath().startsWith("iron_");
    }

    private static boolean ignored(Block b, String name) {
        if (SIDES.contains(name)) return !manySided(b);
        return DERIVED.contains(name) || name.equals("open") && !openable(b);
    }

    /** Czy taki wynik jednego kliknięcia jest poprawnym krokiem do celu. */
    public static boolean acceptable(BlockState made, BlockState wanted) {
        if (!made.isOf(wanted.getBlock())) return false;
        Block b = wanted.getBlock();
        for (Property<?> p : wanted.getProperties()) {
            Object have = made.get(p), want = wanted.get(p);
            String name = p.getName();
            if (have.equals(want) || ignored(b, name) || CLICKED.contains(name)) continue;
            if (STACKED.contains(name) && (Integer) have <= (Integer) want) continue;
            if (b instanceof SlabBlock && want == SlabType.DOUBLE) continue;
            // Pierwsza połowa podwójnej skrzyni zawsze powstaje jako pojedyncza.
            if (p == ChestBlock.CHEST_TYPE && have == net.minecraft.block.enums.ChestType.SINGLE) continue;
            if (manySided(b) && SIDES.contains(name) && Boolean.FALSE.equals(have)) continue;
            return false;
        }
        return true;
    }

    public static Status status(BlockState now, BlockState wanted, boolean coveredAbove) {
        if (now == wanted) return Status.DONE;
        if (!now.isOf(wanted.getBlock())) {
            // Trawa sama zamienia się w ziemię i odwrotnie - poprawianie tego trwałoby w nieskończoność.
            boolean grassNow = now.isOf(Blocks.GRASS_BLOCK), dirtNow = now.isOf(Blocks.DIRT);
            if (grassNow && wanted.isOf(Blocks.DIRT)) return Status.DONE;
            if (dirtNow && coveredAbove && (wanted.isOf(Blocks.GRASS_BLOCK) || wanted.isOf(Blocks.MYCELIUM))) return Status.DONE;
            return now.isAir() || !now.getFluidState().isEmpty() && now.isReplaceable() ? Status.EMPTY : Status.WRONG;
        }
        Block b = wanted.getBlock();
        Status result = Status.DONE;
        for (Property<?> p : wanted.getProperties()) {
            Object have = now.get(p), want = wanted.get(p);
            String name = p.getName();
            if (have.equals(want) || ignored(b, name)) continue;
            if (b instanceof SlabBlock && want == SlabType.DOUBLE) result = Status.STACK;
            else if (STACKED.contains(name) && (Integer) have < (Integer) want) result = Status.STACK;
            else if (manySided(b) && SIDES.contains(name) && Boolean.FALSE.equals(have)) result = Status.STACK;
            else if (CLICKED.contains(name)) { if (result == Status.DONE) result = Status.ADJUST; }
            // Skrzynia łączy się dopiero, gdy stanie druga połowa, więc pojedynczej nie burzymy.
            else if (p == ChestBlock.CHEST_TYPE && have == net.minecraft.block.enums.ChestType.SINGLE) continue;
            else return Status.WRONG;
        }
        return result;
    }

    public static String id(Block b) {
        return Registries.BLOCK.getId(b).toString();
    }

    public static boolean hasItem(BlockState s) {
        return item(s) != Items.AIR;
    }
}
