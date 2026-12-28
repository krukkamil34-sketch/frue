package pl.schematicbuilder.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Wczytuje .schem (Sponge v1-v3), .schematic (MCEdit) i .litematic. Tylko czyta, nigdy nie zapisuje. */
public final class SchematicLoader {
    public static final long MAX_FILE_BYTES = 128L << 20;
    public static final long MAX_NBT_BYTES = 768L << 20;
    public static final int MAX_VOLUME = 40_000_000;
    private static final int VERSION_1_13_2 = 1631;

    /** Zamienia stare numeryczne id:meta (sprzed 1.13) na nowoczesny blok. */
    public interface LegacyResolver {
        BlockSpec resolve(int id, int meta);
    }

    private SchematicLoader() {}

    public static boolean isSupported(String fileName) {
        String n = fileName.toLowerCase(Locale.ROOT);
        return n.endsWith(".schem") || n.endsWith(".schematic") || n.endsWith(".litematic");
    }

    public static RawSchematic load(Path file, LegacyResolver legacy) throws IOException {
        String fileName = file.getFileName().toString();
        if (!isSupported(fileName)) throw new IOException("Obsługiwane są tylko pliki .schem, .schematic i .litematic");
        if (!Files.isRegularFile(file)) throw new IOException("Nie znaleziono pliku: " + fileName);
        if (Files.size(file) > MAX_FILE_BYTES) throw new IOException("Plik jest za duży (limit 128 MB)");
        String name = fileName.substring(0, fileName.lastIndexOf('.'));
        try {
            Map<String, Object> root = Nbt.read(file, MAX_NBT_BYTES);
            // O formacie decyduje zawartość, nie rozszerzenie - pliki bywają źle nazwane.
            if (root.containsKey("Regions")) return litematic(name, root);
            Map<String, Object> inner = Nbt.compound(root, "Schematic");
            if (inner != null) root = inner;
            if (root.get("Blocks") instanceof Map<?, ?>) return spongeV3(name, root);
            if (root.containsKey("BlockData")) return spongeV2(name, root);
            if (root.get("Blocks") instanceof byte[]) return mcedit(name, root, legacy);
            throw new IOException("Nie rozpoznano formatu schematu");
        } catch (RuntimeException e) {
            throw new IOException("Plik schematu jest uszkodzony (" + e.getClass().getSimpleName() + ")", e);
        }
    }

    private static int volume(int w, int h, int l) throws IOException {
        if (w <= 0 || h <= 0 || l <= 0) throw new IOException("Schemat ma nieprawidłowe wymiary");
        long v = (long) w * h * l;
        if (v > MAX_VOLUME) throw new IOException("Schemat jest za duży: " + w + "x" + h + "x" + l);
        return (int) v;
    }

    private static int dim(Map<String, Object> root, String key) {
        return Nbt.integer(root, key, 0) & 0xFFFF;
    }

    private static RawSchematic spongeV2(String name, Map<String, Object> root) throws IOException {
        return sponge(name, root, Nbt.compound(root, "Palette"), (byte[]) root.get("BlockData"));
    }

    private static RawSchematic spongeV3(String name, Map<String, Object> root) throws IOException {
        Map<String, Object> blocks = Nbt.compound(root, "Blocks");
        return sponge(name, root, Nbt.compound(blocks, "Palette"), (byte[]) blocks.get("Data"));
    }

    private static RawSchematic sponge(String name, Map<String, Object> root, Map<String, Object> pal, byte[] bytes) throws IOException {
        int w = dim(root, "Width"), h = dim(root, "Height"), l = dim(root, "Length");
        int volume = volume(w, h, l);
        if (pal == null || bytes == null) throw new IOException("Schemat nie zawiera bloków");
        int max = 0;
        for (Object o : pal.values()) max = Math.max(max, ((Number) o).intValue());
        if (max > 1_000_000) throw new IOException("Uszkodzona paleta schematu");
        List<BlockSpec> palette = new ArrayList<>(Collections.nCopies(max + 1, BlockSpec.AIR));
        for (Map.Entry<String, Object> e : pal.entrySet()) {
            palette.set(((Number) e.getValue()).intValue(), BlockSpec.parse(e.getKey()));
        }
        int[] data = new int[volume];
        int p = 0;
        for (int i = 0; i < volume; i++) {
            int value = 0, shift = 0, b;
            do {
                if (p >= bytes.length) throw new IOException("Schemat jest ucięty");
                if (shift > 28) throw new IOException("Uszkodzone dane bloków");
                b = bytes[p++];
                value |= (b & 0x7F) << shift;
                shift += 7;
            } while ((b & 0x80) != 0);
            if (value < 0 || value > max) throw new IOException("Uszkodzone dane bloków");
            data[i] = value;
        }
        return new RawSchematic(name, w, h, l, Nbt.integer(root, "DataVersion", VERSION_1_13_2), palette, data);
    }

    private static RawSchematic mcedit(String name, Map<String, Object> root, LegacyResolver legacy) throws IOException {
        int w = dim(root, "Width"), h = dim(root, "Height"), l = dim(root, "Length");
        int volume = volume(w, h, l);
        byte[] blocks = (byte[]) root.get("Blocks");
        byte[] meta = root.get("Data") instanceof byte[] m ? m : new byte[volume];
        byte[] add = root.get("AddBlocks") instanceof byte[] a ? a : null;
        if (blocks.length < volume || meta.length < volume) throw new IOException("Schemat jest ucięty");
        List<BlockSpec> palette = new ArrayList<>();
        Map<Integer, Integer> index = new HashMap<>();
        int[] data = new int[volume];
        for (int i = 0; i < volume; i++) {
            int id = blocks[i] & 0xFF;
            if (add != null && (i >> 1) < add.length) {
                id |= ((i & 1) == 0 ? add[i >> 1] & 0x0F : (add[i >> 1] >> 4) & 0x0F) << 8;
            }
            int key = id << 4 | meta[i] & 15;
            Integer at = index.get(key);
            if (at == null) {
                at = palette.size();
                index.put(key, at);
                palette.add(legacy.resolve(id, key & 15));
            }
            data[i] = at;
        }
        // Resolver zwraca już nazwy z 1.13, resztę zmian nazw robi gra (DataFixer).
        return completeLegacyDoors(new RawSchematic(name, w, h, l, 1451, palette, data), palette, data);
    }

    /**
     * Przed 1.13 dolna połowa drzwi znała kierunek i otwarcie, a górna zawias.
     * Składamy obie połowy w jeden pełny stan.
     */
    private static RawSchematic completeLegacyDoors(RawSchematic s, List<BlockSpec> palette, int[] data) {
        Map<BlockSpec, Integer> index = new HashMap<>();
        int layer = s.width * s.length;
        for (int i = 0; i + layer < data.length; i++) {
            BlockSpec low = palette.get(data[i]), up = palette.get(data[i + layer]);
            if (!low.name().endsWith("_door") || !low.name().equals(up.name())) continue;
            if (!"lower".equals(low.props().get("half")) || !"upper".equals(up.props().get("half"))) continue;
            Map<String, String> merged = new TreeMap<>(low.props());
            if (up.props().containsKey("hinge")) merged.put("hinge", up.props().get("hinge"));
            data[i] = intern(palette, index, new BlockSpec(low.name(), merged));
            Map<String, String> upper = new TreeMap<>(merged);
            upper.put("half", "upper");
            data[i + layer] = intern(palette, index, new BlockSpec(low.name(), upper));
        }
        return s;
    }

    private static int intern(List<BlockSpec> palette, Map<BlockSpec, Integer> index, BlockSpec spec) {
        return index.computeIfAbsent(spec, k -> {
            int at = palette.indexOf(k);
            if (at >= 0) return at;
            palette.add(k);
            return palette.size() - 1;
        });
    }

    private record Region(int x, int y, int z, int w, int h, int l, List<BlockSpec> palette, long[] bits) {}

    @SuppressWarnings("unchecked")
    private static RawSchematic litematic(String name, Map<String, Object> root) throws IOException {
        List<Region> regions = new ArrayList<>();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (Object o : Nbt.compound(root, "Regions").values()) {
            Map<String, Object> r = (Map<String, Object>) o;
            Map<String, Object> pos = Nbt.compound(r, "Position"), size = Nbt.compound(r, "Size");
            int sx = Nbt.integer(size, "x", 0), sy = Nbt.integer(size, "y", 0), sz = Nbt.integer(size, "z", 0);
            // Ujemny rozmiar znaczy, że region rośnie w stronę ujemną od pozycji.
            int x = Nbt.integer(pos, "x", 0) + Math.min(0, sx + 1);
            int y = Nbt.integer(pos, "y", 0) + Math.min(0, sy + 1);
            int z = Nbt.integer(pos, "z", 0) + Math.min(0, sz + 1);
            int w = Math.abs(sx), h = Math.abs(sy), l = Math.abs(sz);
            volume(w, h, l);
            List<BlockSpec> palette = new ArrayList<>();
            for (Object e : (List<Object>) r.get("BlockStatePalette")) {
                Map<String, Object> state = (Map<String, Object>) e;
                Map<String, String> props = new TreeMap<>();
                Map<String, Object> p = Nbt.compound(state, "Properties");
                if (p != null) p.forEach((k, v) -> props.put(k, String.valueOf(v)));
                palette.add(new BlockSpec((String) state.get("Name"), props));
            }
            regions.add(new Region(x, y, z, w, h, l, palette, (long[]) r.get("BlockStates")));
            minX = Math.min(minX, x); minY = Math.min(minY, y); minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x + w); maxY = Math.max(maxY, y + h); maxZ = Math.max(maxZ, z + l);
        }
        if (regions.isEmpty()) throw new IOException("Schemat jest pusty");
        int w = maxX - minX, h = maxY - minY, l = maxZ - minZ;
        int[] data = new int[volume(w, h, l)];
        List<BlockSpec> palette = new ArrayList<>(List.of(BlockSpec.AIR));
        Map<BlockSpec, Integer> index = new HashMap<>(Map.of(BlockSpec.AIR, 0));
        for (Region r : regions) {
            int[] map = new int[r.palette.size()];
            for (int i = 0; i < map.length; i++) {
                BlockSpec spec = r.palette.get(i);
                Integer at = index.get(spec);
                if (at == null) {
                    at = palette.size();
                    index.put(spec, at);
                    palette.add(spec);
                }
                map[i] = at;
            }
            int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(Math.max(0, map.length - 1)));
            long mask = (1L << bits) - 1;
            long i = 0;
            for (int y = 0; y < r.h; y++) for (int z = 0; z < r.l; z++) for (int x = 0; x < r.w; x++, i++) {
                long bit = i * bits;
                int word = (int) (bit >> 6), off = (int) (bit & 63);
                long v = r.bits[word] >>> off;
                if (off + bits > 64) v |= r.bits[word + 1] << (64 - off);
                int id = map[(int) (v & mask)];
                if (palette.get(id).isAir()) continue; // puste miejsca nie nadpisują innych regionów
                data[(r.x - minX + x) + (r.z - minZ + z) * w + (r.y - minY + y) * w * l] = id;
            }
        }
        return new RawSchematic(name, w, h, l, Nbt.integer(root, "MinecraftDataVersion", VERSION_1_13_2), palette, data);
    }
}
