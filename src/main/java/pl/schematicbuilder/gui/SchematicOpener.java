package pl.schematicbuilder.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.util.Util;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import pl.schematicbuilder.BuildConfig;
import pl.schematicbuilder.SchematicBuilderClient;
import pl.schematicbuilder.bot.ProjectStore;
import pl.schematicbuilder.core.RawSchematic;
import pl.schematicbuilder.core.SchematicLoader;
import pl.schematicbuilder.plan.PlacedSchematic;
import pl.schematicbuilder.plan.StateResolver;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.function.Consumer;

/** Wybieranie i wczytywanie plików poza głównym wątkiem, żeby gra się nie zacinała. */
public final class SchematicOpener {
    /** Komunikat pokazywany w panelu; pusty, gdy nic się nie dzieje. */
    public static volatile String status = "";
    private static volatile boolean busy;

    private SchematicOpener() {}

    public static void browse() {
        if (busy) return;
        busy = true;
        status = "Wybierz plik w oknie systemowym...";
        Runnable dialog = () -> {
            String chosen = null;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer filters = stack.mallocPointer(3);
                filters.put(stack.UTF8("*.schem")).put(stack.UTF8("*.schematic")).put(stack.UTF8("*.litematic")).flip();
                String folder = SchematicBuilderClient.config.lastFolder;
                if (folder.isEmpty()) folder = BuildConfig.schematicsDir().toAbsolutePath().toString();
                chosen = TinyFileDialogs.tinyfd_openFileDialog("Wybierz schemat", folder + java.io.File.separator, filters,
                        "Schematy (.schem, .schematic, .litematic)", false);
            } catch (RuntimeException | LinkageError e) {
                SchematicBuilderClient.LOG.warn("Okno wyboru pliku nie działa", e);
                status = "Okno wyboru nie działa - przeciągnij plik na panel albo wrzuć do folderu schematics";
                busy = false;
                return;
            }
            busy = false;
            status = "";
            if (chosen != null) {
                try {
                    open(Path.of(chosen));
                } catch (InvalidPathException e) {
                    status = "Nieprawidłowa ścieżka pliku";
                }
            }
        };
        // Na macOS okna systemowe wolno otwierać tylko z głównego wątku.
        if (MinecraftClient.IS_SYSTEM_MAC) dialog.run();
        else {
            Thread t = new Thread(dialog, "SchematicBuilder-plik");
            t.setDaemon(true);
            t.start();
        }
    }

    public static void open(Path file) {
        read(file, plan -> {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) SchematicBuilderClient.config.lastFolder = parent.toString();
            SchematicBuilderClient.config.save();
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player != null) plan.setOrigin(mc.player.getBlockPos().offset(mc.player.getHorizontalFacing(), 2));
            SchematicBuilderClient.builder.setPlan(plan);
            status = "";
        });
    }

    public static void resumeLast() {
        ProjectStore.Project p = ProjectStore.load();
        if (p == null) {
            status = "Nie ma zapisanego projektu";
            return;
        }
        read(Path.of(p.file), plan -> {
            String error = SchematicBuilderClient.builder.restore(p, plan);
            status = error == null ? "" : error;
        });
    }

    private static void read(Path file, Consumer<PlacedSchematic> ready) {
        if (busy) return;
        busy = true;
        status = "Wczytuję " + file.getFileName() + "...";
        Util.getIoWorkerExecutor().execute(() -> {
            try {
                RawSchematic raw = SchematicLoader.load(file, StateResolver::legacy);
                PlacedSchematic plan = new PlacedSchematic(raw, file.toAbsolutePath().toString());
                MinecraftClient.getInstance().execute(() -> ready.accept(plan));
            } catch (IOException e) {
                status = e.getMessage() == null ? "Nie udało się wczytać pliku" : e.getMessage();
            } catch (RuntimeException | OutOfMemoryError e) {
                SchematicBuilderClient.LOG.warn("Nie wczytano schematu", e);
                status = "Nie udało się wczytać schematu (szczegóły w logu)";
            } finally {
                busy = false;
            }
        });
    }
}
