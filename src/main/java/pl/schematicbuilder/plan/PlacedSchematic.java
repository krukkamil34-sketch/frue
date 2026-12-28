package pl.schematicbuilder.plan;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.Item;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import pl.schematicbuilder.core.RawSchematic;
import pl.schematicbuilder.core.Transform;

import java.util.*;

/** Schemat ustawiony w świecie: miejsce, obrót, wybrany fragment i pomijane bloki. */
public final class PlacedSchematic {
    public final RawSchematic raw;
    public final String file;
    private final BlockState[] base;
    private BlockState[] states;
    private BlockRules.Kind[] kinds;
    private Transform transform = Transform.NONE;
    private BlockPos origin = BlockPos.ORIGIN;
    private int w, h, l;
    /** Budowany fragment w układzie po obrocie, włącznie z końcami. */
    public int minX, minY, minZ, maxX, maxY, maxZ;
    private Set<String> skip = Set.of();
    /** Nazwy bloków nieznanych tej wersji gry oraz zamienionych na odpowiednik. */
    public final List<String> notes = new ArrayList<>();

    public PlacedSchematic(RawSchematic raw, String file) {
        this.raw = raw;
        this.file = file;
        base = new BlockState[raw.palette.size()];
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < base.length; i++) {
            BlockState s = raw.palette.get(i).isAir() ? Blocks.AIR.getDefaultState()
                    : StateResolver.resolve(raw.palette.get(i), raw.dataVersion);
            if (s == null) {
                seen.add("Nieznany blok (pominięty): " + raw.palette.get(i).name());
                s = Blocks.AIR.getDefaultState();
            }
            BlockState sub = BlockRules.substitute(s);
            if (sub.getBlock() != s.getBlock()) {
                seen.add(BlockRules.id(s.getBlock()) + " → " + BlockRules.id(sub.getBlock()) + " (resztę trzeba zrobić ręcznie)");
            }
            if (BlockRules.kind(sub) == BlockRules.Kind.UNSUPPORTED) {
                seen.add("Nie da się postawić ręką (pominięty): " + BlockRules.id(sub.getBlock()));
            }
            base[i] = sub;
        }
        notes.addAll(seen);
        apply();
        fullRegion();
    }

    private void apply() {
        BlockMirror mx = transform.flipX() ? BlockMirror.FRONT_BACK : BlockMirror.NONE;
        BlockMirror mz = transform.flipZ() ? BlockMirror.LEFT_RIGHT : BlockMirror.NONE;
        BlockRotation r = switch (transform.quarterTurns()) {
            case 1 -> BlockRotation.CLOCKWISE_90;
            case 2 -> BlockRotation.CLOCKWISE_180;
            case 3 -> BlockRotation.COUNTERCLOCKWISE_90;
            default -> BlockRotation.NONE;
        };
        states = new BlockState[base.length];
        kinds = new BlockRules.Kind[base.length];
        for (int i = 0; i < base.length; i++) {
            states[i] = base[i].mirror(mx).mirror(mz).rotate(r);
            kinds[i] = BlockRules.kind(states[i]);
            if (kinds[i] == BlockRules.Kind.PRIMARY && skip.contains(BlockRules.id(states[i].getBlock()))) {
                kinds[i] = BlockRules.Kind.SKIPPED;
            }
        }
        w = transform.swapsAxes() ? raw.length : raw.width;
        l = transform.swapsAxes() ? raw.width : raw.length;
        h = raw.height;
    }

    public void fullRegion() {
        minX = minY = minZ = 0;
        maxX = w - 1;
        maxY = h - 1;
        maxZ = l - 1;
    }

    public void setTransform(Transform t) {
        transform = t;
        apply();
        fullRegion();
    }

    public void setSkip(Collection<String> ids) {
        skip = new HashSet<>(ids);
        apply();
    }

    public Transform transform() { return transform; }
    public BlockPos origin() { return origin; }
    public void setOrigin(BlockPos p) { origin = p.toImmutable(); }
    public int width() { return w; }
    public int height() { return h; }
    public int length() { return l; }

    private int id(int x, int y, int z) {
        return raw.id(transform.rawX(x, z, raw.width, raw.length), y, transform.rawZ(x, z, raw.width, raw.length));
    }

    public BlockState state(int x, int y, int z) { return states[id(x, y, z)]; }

    public BlockRules.Kind kind(int x, int y, int z) { return kinds[id(x, y, z)]; }

    public int index(int x, int y, int z) { return x + z * w + y * w * l; }

    public boolean inRegion(BlockPos p) {
        int x = p.getX() - origin.getX(), y = p.getY() - origin.getY(), z = p.getZ() - origin.getZ();
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    /** Blok, który bot ma tu postawić, albo null. */
    public BlockState wanted(BlockPos p) {
        if (!inRegion(p)) return null;
        int x = p.getX() - origin.getX(), y = p.getY() - origin.getY(), z = p.getZ() - origin.getZ();
        return kind(x, y, z) == BlockRules.Kind.PRIMARY ? state(x, y, z) : null;
    }

    /** Czy schemat (dowolnym blokiem) zajmuje tę komórkę. */
    public boolean occupies(BlockPos p) {
        if (!inRegion(p)) return false;
        return kind(p.getX() - origin.getX(), p.getY() - origin.getY(), p.getZ() - origin.getZ()) != BlockRules.Kind.AIR;
    }

    public int index(BlockPos p) {
        return index(p.getX() - origin.getX(), p.getY() - origin.getY(), p.getZ() - origin.getZ());
    }

    public BlockPos world(int x, int y, int z) { return origin.add(x, y, z); }

    /** Materiały na bloki, których indeksów nie ma w done (null = cały fragment). */
    public Map<Item, Integer> materials(BitSet done) {
        int[] counts = new int[states.length];
        for (int y = minY; y <= maxY; y++) for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) {
            if (done == null || !done.get(index(x, y, z))) counts[id(x, y, z)]++;
        }
        Map<Item, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] > 0 && kinds[i] == BlockRules.Kind.PRIMARY) {
                out.merge(BlockRules.item(states[i]), counts[i] * BlockRules.itemCount(states[i]), Integer::sum);
            }
        }
        return out;
    }

    /** Rodzaje bloków w schemacie (do listy pomijanych). */
    public List<Block> blocks() {
        Set<Block> out = new LinkedHashSet<>();
        for (BlockState s : states) if (BlockRules.kind(s) == BlockRules.Kind.PRIMARY) out.add(s.getBlock());
        return new ArrayList<>(out);
    }
}
