package pl.schematicbuilder.gui;

import net.minecraft.block.Block;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.item.ItemStack;
import pl.schematicbuilder.SchematicBuilderClient;
import pl.schematicbuilder.plan.BlockRules;

import java.util.ArrayList;
import java.util.List;

/** Wybór bloków, których bot ma nie stawiać. */
public final class SkipScreen extends ListScreen {
    public SkipScreen(Screen parent) { super("Kliknij, aby pomijać blok", parent); }

    @Override
    protected List<Row> load() {
        List<Row> out = new ArrayList<>();
        if (bot().plan == null) return out;
        List<String> skip = SchematicBuilderClient.config.skipBlocks;
        for (Block b : bot().plan.blocks()) {
            String id = BlockRules.id(b);
            boolean off = skip.contains(id);
            out.add(new Row(new ItemStack(b.asItem()), b.getName().getString(), off ? "pomijany" : "budowany", off ? MUTED : ACCENT, () -> {
                if (!editable()) return;
                if (!skip.remove(id)) skip.add(id);
                SchematicBuilderClient.config.save();
                bot().plan.setSkip(skip);
                bot().resetProgress();
                rows = load();
            }));
        }
        return out;
    }

    @Override
    protected String empty() { return "Najpierw wczytaj schemat"; }
}
