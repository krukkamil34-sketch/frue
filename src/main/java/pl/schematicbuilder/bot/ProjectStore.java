package pl.schematicbuilder.bot;

import net.minecraft.client.MinecraftClient;
import pl.schematicbuilder.BuildConfig;
import pl.schematicbuilder.SchematicBuilderClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Ostatni projekt zapisany na dysku. */
public final class ProjectStore {
    public static final class Project {
        public String file, world, dimension;
        public int width, height, length;
        public int x, y, z, turns;
        public boolean flipX, flipZ;
        public int[] region;
        /** Zbiór ukończonych komórek (BitSet w Base64). */
        public String done;
        public long[] scaffolds;
        public double[] player;
        public int placed;
        public List<String> problems = new ArrayList<>();
    }

    private ProjectStore() {}

    private static Path path() { return BuildConfig.dir().resolve("ostatni-projekt.json"); }

    public static boolean exists() { return Files.isRegularFile(path()); }

    public static void save(Project p) {
        try {
            BuildConfig.writeAtomic(path(), BuildConfig.GSON.toJson(p));
        } catch (IOException e) {
            SchematicBuilderClient.LOG.warn("Nie zapisano postępu", e);
        }
    }

    public static Project load() {
        try {
            Project p = BuildConfig.GSON.fromJson(Files.readString(path()), Project.class);
            return p == null || p.file == null || p.region == null || p.region.length != 6 ? null : p;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Nazwa świata albo adres serwera - żeby nie wznowić budowy w złym miejscu. */
    public static String worldId() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.getServer() != null) return "sp:" + mc.getServer().getSaveProperties().getLevelName();
        return mc.getCurrentServerEntry() == null ? "?" : "mp:" + mc.getCurrentServerEntry().address;
    }

    public static String dimension() {
        return MinecraftClient.getInstance().world.getRegistryKey().getValue().toString();
    }
}
