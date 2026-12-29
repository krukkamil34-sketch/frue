package pl.schematicbuilder;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public final class BuildConfig {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Przerwa między kliknięciami w tickach (20 ticków = 1 s). */
    public int clickDelay = 4;
    /** true = tryb dokładny, false = tryb szybki. */
    public boolean precise = true;
    /** Czy wolno niszczyć bloki niezgodne ze schematem (tylko w obszarze budowy). */
    public boolean fixWrong = true;
    /** Czy przed budową usunąć teren tam, gdzie schemat ma powietrze. */
    public boolean clearArea = false;
    /** Czy wolno stawiać tymczasowe bloki pomocnicze (są potem zbierane). */
    public boolean scaffolding = true;
    public boolean useShulkers = true;
    /** Czy w trybie kreatywnym brać brakujące bloki z ekwipunku kreatywnego. */
    public boolean creativeRefill = true;
    /** Czy w trybie kreatywnym bot ma latać i budować bez kucania. */
    public boolean creativeFly = true;
    public int maxDistance = 48;
    public String scaffoldBlock = "minecraft:dirt";
    public List<String> skipBlocks = new ArrayList<>();
    public String lastFolder = "";

    public static Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("schematicbuilder");
    }

    public static Path schematicsDir() {
        return FabricLoader.getInstance().getGameDir().resolve("schematics");
    }

    public static BuildConfig load() {
        try {
            BuildConfig c = GSON.fromJson(Files.readString(dir().resolve("config.json")), BuildConfig.class);
            if (c != null) {
                c.clickDelay = Math.max(1, Math.min(20, c.clickDelay));
                c.maxDistance = Math.max(8, Math.min(256, c.maxDistance));
                if (c.skipBlocks == null) c.skipBlocks = new ArrayList<>();
                if (c.scaffoldBlock == null) c.scaffoldBlock = "minecraft:dirt";
                if (c.lastFolder == null) c.lastFolder = "";
                return c;
            }
        } catch (IOException | RuntimeException ignored) {
            // brak lub uszkodzony plik - zaczynamy od ustawień domyślnych
        }
        return new BuildConfig();
    }

    public void save() {
        try {
            writeAtomic(dir().resolve("config.json"), GSON.toJson(this));
        } catch (IOException e) {
            SchematicBuilderClient.LOG.warn("Nie zapisano ustawień", e);
        }
    }

    /** Zapis przez plik tymczasowy, żeby wyłączenie gry w połowie nie zniszczyło danych. */
    public static void writeAtomic(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, text);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
