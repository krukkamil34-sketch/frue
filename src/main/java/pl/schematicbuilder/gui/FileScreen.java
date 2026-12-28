package pl.schematicbuilder.gui;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Util;
import pl.schematicbuilder.BuildConfig;
import pl.schematicbuilder.core.SchematicLoader;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Pliki z folderu .minecraft/schematics (tego samego, którego używa Litematica). */
public final class FileScreen extends ListScreen {
    public FileScreen(Screen parent) { super("Wczytaj schemat", parent); }

    @Override
    protected void build() {
        super.build();
        int y = top + panelHeight - 24;
        button("Wybierz z komputera...", left + 8, y, 130, () -> { SchematicOpener.browse(); close(); });
        button("Otwórz folder", left + 142, y, 90, () -> Util.getOperatingSystem().open(BuildConfig.schematicsDir().toFile()));
    }

    @Override
    protected String empty() { return "Wrzuć pliki do folderu schematics albo wybierz z komputera"; }

    @Override
    protected List<Row> load() {
        Path dir = BuildConfig.schematicsDir();
        List<Row> out = new ArrayList<>();
        try (Stream<Path> files = Files.walk(dir, 4)) {
            files.filter(p -> SchematicLoader.isSupported(p.getFileName().toString()) && Files.isRegularFile(p)).sorted().limit(1000).forEach(p -> {
                String size;
                try {
                    size = Math.max(1, Files.size(p) / 1024) + " KB";
                } catch (IOException e) {
                    size = "?";
                }
                out.add(new Row(ItemStack.EMPTY, dir.relativize(p).toString(), size, INK, () -> { SchematicOpener.open(p); close(); }));
            });
        } catch (IOException | UncheckedIOException ignored) {
            // pusty lub niedostępny folder pokaże podpowiedź
        }
        return out;
    }

    @Override
    public void onFilesDropped(List<Path> paths) {
        paths.stream().filter(p -> SchematicLoader.isSupported(p.getFileName().toString())).findFirst().ifPresent(p -> { SchematicOpener.open(p); close(); });
    }
}
