package pl.schematicbuilder.gui;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EmptyBlockView;
import pl.schematicbuilder.SchematicBuilderClient;
import pl.schematicbuilder.core.IsoRenderer;
import pl.schematicbuilder.core.Transform;
import pl.schematicbuilder.plan.PlacedSchematic;

import java.util.HashMap;
import java.util.Map;

/** Izometryczny obrazek schematu, rysowany w tle i trzymany jako tekstura. */
public final class Preview {
    private static final Identifier ID = Identifier.of("schematicbuilder", "preview");
    private static final int SIZE = 256;
    private static NativeImageBackedTexture texture;
    private static Object shown;
    private static int job;

    private record Key(PlacedSchematic plan, Transform transform, int view, int layers) {}

    private Preview() {}

    public static void draw(DrawContext ctx, int x, int y, int size, int view, int layers) {
        PlacedSchematic plan = SchematicBuilderClient.builder.plan;
        ctx.fill(x, y, x + size, y + size, 0xFF14181D);
        if (plan == null) return;
        Key key = new Key(plan, plan.transform(), view & 3, Math.min(layers, plan.height()));
        if (!key.equals(shown)) {
            shown = key;
            render(key, ++job);
        }
        if (texture != null) ctx.drawTexture(RenderLayer::getGuiTextured, ID, x, y, 0, 0, size, size, SIZE, SIZE, SIZE, SIZE);
    }

    private static void render(Key key, int id) {
        MinecraftClient mc = MinecraftClient.getInstance();
        PlacedSchematic p = key.plan;
        Util.getMainWorkerExecutor().execute(() -> {
            int[] px;
            try {
                Map<BlockState, Integer> colors = new HashMap<>();
                px = IsoRenderer.render((x, y, z) -> colors.computeIfAbsent(p.state(x, y, z), Preview::color),
                        p.width(), p.height(), p.length(), key.view, key.layers, SIZE);
            } catch (RuntimeException e) {
                return; // schemat obrócono w trakcie rysowania - zaraz ruszy nowe zadanie
            }
            mc.execute(() -> {
                if (id != job) return;
                if (texture == null) {
                    texture = new NativeImageBackedTexture(new NativeImage(SIZE, SIZE, true));
                    mc.getTextureManager().registerTexture(ID, texture);
                }
                NativeImage image = texture.getImage();
                if (image == null) return;
                for (int i = 0; i < px.length; i++) image.setColorArgb(i % SIZE, i / SIZE, px[i]);
                texture.upload();
            });
        });
    }

    private static int color(BlockState s) {
        if (s.isAir()) return -1;
        int c = s.getMapColor(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).color;
        return c == 0 ? 0xC8DCE4 : c; // szkło i inne bloki bez koloru na mapie
    }
}
