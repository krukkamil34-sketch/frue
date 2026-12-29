package pl.schematicbuilder.core;

import org.junit.Test;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;

import static org.junit.Assert.*;

public class CoreTest {
    // --- zapis NBT tylko na potrzeby testów ---
    private static void tag(DataOutputStream o, Object v) throws IOException {
        if (v instanceof Short s) o.writeShort(s);
        else if (v instanceof Integer i) o.writeInt(i);
        else if (v instanceof String s) o.writeUTF(s);
        else if (v instanceof byte[] b) { o.writeInt(b.length); o.write(b); }
        else if (v instanceof long[] l) { o.writeInt(l.length); for (long x : l) o.writeLong(x); }
        else if (v instanceof List<?> l) {
            o.writeByte(l.isEmpty() ? 0 : type(l.get(0)));
            o.writeInt(l.size());
            for (Object x : l) tag(o, x);
        } else {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                o.writeByte(type(e.getValue()));
                o.writeUTF((String) e.getKey());
                tag(o, e.getValue());
            }
            o.writeByte(0);
        }
    }

    private static int type(Object v) {
        return v instanceof Short ? 2 : v instanceof Integer ? 3 : v instanceof String ? 8 : v instanceof byte[] ? 7
                : v instanceof long[] ? 12 : v instanceof List ? 9 : 10;
    }

    private static Path write(String ext, Map<String, Object> root) throws IOException {
        Path p = Files.createTempFile("sb", ext);
        p.toFile().deleteOnExit();
        try (DataOutputStream o = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(p)))) {
            o.writeByte(10);
            o.writeUTF("");
            tag(o, root);
        }
        return p;
    }

    private static final SchematicLoader.LegacyResolver LEGACY = (id, meta) ->
            id == 0 ? BlockSpec.AIR : id == 64
                    ? BlockSpec.parse(meta >= 8 ? "oak_door[half=upper,hinge=right]" : "oak_door[half=lower,facing=west,hinge=left]")
                    : new BlockSpec("minecraft:legacy_" + id + "_" + meta, Map.of());

    @Test
    public void spongeWithMultiByteVarints() throws IOException {
        Map<String, Object> pal = new LinkedHashMap<>();
        for (int i = 0; i < 300; i++) pal.put("minecraft:b" + i + "[axis=y]", i);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        for (int i = 0; i < 300; i++) {
            int v = i;
            while ((v & ~0x7F) != 0) { data.write(v & 0x7F | 0x80); v >>>= 7; }
            data.write(v);
        }
        for (boolean v3 : new boolean[]{false, true}) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("Width", (short) 10); s.put("Height", (short) 5); s.put("Length", (short) 6);
            s.put("DataVersion", 3955);
            if (v3) s.put("Blocks", Map.of("Palette", pal, "Data", data.toByteArray()));
            else { s.put("Palette", pal); s.put("BlockData", data.toByteArray()); }
            RawSchematic r = SchematicLoader.load(write(".schem", v3 ? Map.of("Schematic", s) : s), LEGACY);
            assertEquals("minecraft:b" + (3 + 4 * 10 + 2 * 60), r.get(3, 2, 4).name());
            assertEquals("y", r.get(0, 0, 0).props().get("axis"));
            assertEquals(3955, r.dataVersion);
        }
    }

    @Test
    public void litematicPackedAcrossLongsAndNegativeRegions() throws IOException {
        int n = 19; // 5 bitów: wpisy przechodzą przez granicę longa
        List<Object> pal = new ArrayList<>();
        pal.add(Map.of("Name", "minecraft:air"));
        for (int i = 1; i < n; i++) pal.add(Map.of("Name", "minecraft:b" + i, "Properties", Map.of("facing", "north")));
        int w = 7, h = 4, l = 5;
        long[] bits = new long[(w * h * l * 5 + 63) / 64];
        for (int i = 0; i < w * h * l; i++) {
            long v = i % n;
            int bit = i * 5;
            bits[bit >> 6] |= v << (bit & 63);
            if ((bit & 63) > 59) bits[(bit >> 6) + 1] |= v >>> (64 - (bit & 63));
        }
        Map<String, Object> a = Map.of("Position", Map.of("x", 0, "y", 0, "z", 0), "Size", Map.of("x", w, "y", h, "z", l),
                "BlockStatePalette", pal, "BlockStates", bits);
        Map<String, Object> b = Map.of("Position", Map.of("x", -1, "y", 0, "z", 0), "Size", Map.of("x", -2, "y", 1, "z", 1),
                "BlockStatePalette", List.of(Map.of("Name", "minecraft:air"), Map.of("Name", "minecraft:gold")),
                "BlockStates", new long[]{0b0001L});
        RawSchematic r = SchematicLoader.load(write(".litematic",
                Map.of("MinecraftDataVersion", 3955, "Regions", Map.of("a", a, "b", b))), LEGACY);
        assertEquals(9, r.width);
        assertEquals("minecraft:gold", r.get(0, 0, 0).name()); // region b zajmuje x = -2..-1
        assertTrue(r.get(1, 0, 0).isAir());
        for (int y = 0; y < h; y++) for (int z = 0; z < l; z++) for (int x = 0; x < w; x++) {
            int id = (x + z * w + y * w * l) % n;
            assertEquals(id == 0 ? "minecraft:air" : "minecraft:b" + id, r.get(x + 2, y, z).name());
        }
    }

    @Test
    public void legacyDoorHalvesAreMerged() throws IOException {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("Width", (short) 1); s.put("Height", (short) 2); s.put("Length", (short) 1);
        s.put("Blocks", new byte[]{64, 64});
        s.put("Data", new byte[]{2, 9});
        RawSchematic r = SchematicLoader.load(write(".schematic", s), LEGACY);
        assertEquals("right", r.get(0, 0, 0).props().get("hinge"));
        assertEquals("west", r.get(0, 1, 0).props().get("facing"));
    }

    @Test
    public void brokenFilesGiveCleanErrors() throws IOException {
        Path junk = Files.createTempFile("sb", ".schem");
        Files.write(junk, new byte[]{1, 2, 3});
        Path bomb = Files.createTempFile("sb", ".schem");
        try (DataOutputStream o = new DataOutputStream(Files.newOutputStream(bomb))) {
            o.writeByte(10); o.writeUTF(""); o.writeByte(7); o.writeUTF("BlockData"); o.writeInt(Integer.MAX_VALUE);
        }
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("Width", (short) 9); s.put("Height", (short) 9); s.put("Length", (short) 9);
        s.put("Palette", Map.of("minecraft:stone", 0)); s.put("BlockData", new byte[]{0});
        for (Path p : List.of(junk, bomb, write(".schem", s), Path.of("nie-ma.schem"), Path.of("x.exe"))) {
            try {
                SchematicLoader.load(p, LEGACY);
                fail(p.toString());
            } catch (IOException expected) {
                assertNotNull(expected.getMessage());
            }
        }
    }

    @Test
    public void transformMatchesGameRotation() {
        int w = 5, l = 3;
        for (int turns = 0; turns < 4; turns++) for (int f = 0; f < 4; f++) {
            Transform t = new Transform(turns, (f & 1) == 1, (f & 2) == 2);
            for (int rx = 0; rx < w; rx++) for (int rz = 0; rz < l; rz++) {
                int x = t.flipX() ? w - 1 - rx : rx, z = t.flipZ() ? l - 1 - rz : rz;
                // CLOCKWISE_90 w grze: (x,z) -> (-z,x)
                int cw = w, cl = l;
                for (int i = 0; i < turns; i++) {
                    int ox = x;
                    x = cl - 1 - z;
                    z = ox;
                    int tmp = cw; cw = cl; cl = tmp;
                }
                assertEquals(rx, t.rawX(x, z, w, l));
                assertEquals(rz, t.rawZ(x, z, w, l));
            }
        }
    }

    // --- trasy ---
    private static final class World implements Grid {
        final Map<Long, Byte> cells = new HashMap<>();
        boolean scaffold, dig;

        void set(int x, int y, int z, byte c) { cells.put(PathFinder.key(x, y, z), c); }

        public byte cell(int x, int y, int z) {
            if (Math.abs(x) > 40 || Math.abs(z) > 40) return UNKNOWN;
            Byte c = cells.get(PathFinder.key(x, y, z));
            return c != null ? c : y < 0 ? FULL : OPEN;
        }

        public boolean canScaffold(int x, int y, int z) { return scaffold && cell(x, y, z) == OPEN; }

        public boolean canBreak(int x, int y, int z) { return dig && y >= 0; }
    }

    private static List<PathFinder.Step> route(World w, int x, int y, int z, PathFinder.Status expect) {
        PathFinder p = new PathFinder(w, 0, 0, 0, Set.of(PathFinder.key(x, y, z)), x, y, z, 60_000, 3);
        PathFinder.Status s;
        do s = p.advance(500); while (s == PathFinder.Status.RUNNING);
        assertEquals(expect, s);
        return p.path();
    }

    private static boolean uses(List<PathFinder.Step> path, PathFinder.Move m) {
        return path.stream().anyMatch(s -> s.move() == m);
    }

    @Test
    public void walksAroundWallAndNeverThroughDanger() {
        World w = new World();
        for (int z = -10; z <= 10; z++) for (int y = 0; y < 3; y++) w.set(3, y, z, Grid.FULL);
        for (int z = 5; z < 10; z++) w.set(1, -1, z, Grid.DANGER);
        List<PathFinder.Step> p = route(w, 6, 0, 0, PathFinder.Status.FOUND);
        for (PathFinder.Step s : p) {
            assertTrue(PathFinder.standable(w, s.x(), s.y(), s.z()));
            assertNotEquals(Grid.DANGER, w.cell(s.x(), s.y() - 1, s.z()));
        }
    }

    @Test
    public void negativeCoordinatesHaveUniqueKeys() {
        Set<Long> keys = new HashSet<>();
        for (int x = -3; x < 3; x++) for (int y = -64; y < 320; y++) for (int z = -3; z < 3; z++)
            assertTrue(keys.add(PathFinder.key(x, y, z)));
    }

    @Test
    public void climbsStairsAndLadder() {
        World w = new World();
        for (int i = 1; i <= 4; i++) for (int y = 0; y < i; y++) w.set(i, y, 0, Grid.FULL);
        assertTrue(uses(route(w, 4, 4, 0, PathFinder.Status.FOUND), PathFinder.Move.UP));
        World l = new World();
        for (int y = 0; y < 6; y++) { l.set(3, y, 0, Grid.FULL); l.set(2, y, 0, Grid.CLIMB); }
        assertTrue(uses(route(l, 3, 6, 0, PathFinder.Status.FOUND), PathFinder.Move.CLIMB));
    }

    @Test
    public void pillarsAndBridgesOnlyWhenAllowed() {
        World w = new World();
        route(w, 1, 5, 0, PathFinder.Status.FAILED);
        w.scaffold = true;
        List<PathFinder.Step> up = route(w, 1, 5, 0, PathFinder.Status.FOUND);
        assertTrue(uses(up, PathFinder.Move.PILLAR));
        World gap = new World();
        for (int x = 2; x < 6; x++) for (int z = -40; z <= 40; z++) for (int y = -30; y < 0; y++) gap.set(x, y, z, Grid.OPEN);
        route(gap, 9, 0, 0, PathFinder.Status.FAILED);
        gap.scaffold = true;
        assertTrue(uses(route(gap, 9, 0, 0, PathFinder.Status.FOUND), PathFinder.Move.BRIDGE));
    }

    @Test
    public void digsOutWhenWalledIn() {
        World w = new World();
        for (int y = 0; y < 3; y++) for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
            if (y == 2 || x != 0 || z != 0) w.set(x, y, z, Grid.FULL);
        route(w, 5, 0, 0, PathFinder.Status.FAILED);
        w.dig = true;
        assertTrue(uses(route(w, 5, 0, 0, PathFinder.Status.FOUND), PathFinder.Move.DIG));
    }

    @Test
    public void flightGoesOverWallInStraightLines() {
        World w = new World();
        for (int z = -40; z <= 40; z++) for (int y = 0; y < 6; y++) w.set(3, y, z, Grid.FULL);
        PathFinder p = new PathFinder(w, 0, 0, 0, Set.of(PathFinder.key(6, 2, 0)), 6, 2, 0, 20_000, 3, true);
        PathFinder.Status s;
        do s = p.advance(500); while (s == PathFinder.Status.RUNNING);
        assertEquals(PathFinder.Status.FOUND, s);
        List<PathFinder.Step> path = p.path();
        assertTrue(path.size() < 9);
        for (PathFinder.Step t : path) assertTrue(PathFinder.flyable(w, t.x(), t.y(), t.z()));
        assertTrue(path.stream().anyMatch(t -> t.y() >= 6));
    }

    @Test
    public void supportChainReachesGround() {
        SupportFinder.Cells c = new SupportFinder.Cells() {
            public boolean solid(int x, int y, int z) { return y < 0; }
            public boolean free(int x, int y, int z) { return y >= 0; }
        };
        assertEquals(5, SupportFinder.chain(c, 0, 5, 0, 32).size());
        assertEquals(0, SupportFinder.chain(c, 0, 5, 0, 32).get(0)[1]); // zaczyna od ziemi
        assertTrue(SupportFinder.chain(c, 0, 0, 0, 32).isEmpty());
        assertNull(SupportFinder.chain(c, 0, 90, 0, 32));
    }
}
