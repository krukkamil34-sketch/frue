package pl.schematicbuilder.gui;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexRendering;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import pl.schematicbuilder.SchematicBuilderClient;
import pl.schematicbuilder.bot.Builder;
import pl.schematicbuilder.plan.BlockRules;
import pl.schematicbuilder.plan.PlacedSchematic;

/** Zarys budowli, brakujące bloki bieżącej warstwy w pobliżu i następny cel. */
public final class WorldOverlay {
    private static final int RANGE = 12;

    private WorldOverlay() {}

    public static void render(WorldRenderContext context) {
        Builder b = SchematicBuilderClient.builder;
        PlacedSchematic p = b.plan;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (p == null || mc.player == null || context.consumers() == null || context.matrixStack() == null
                || b.state() == Builder.State.FINISHED) return;
        Vec3d cam = context.camera().getPos();
        MatrixStack m = context.matrixStack();
        m.push();
        m.translate(-cam.x, -cam.y, -cam.z);
        VertexConsumer lines = context.consumers().getBuffer(RenderLayer.getLines());
        BlockPos from = p.world(p.minX, p.minY, p.minZ), to = p.world(p.maxX, p.maxY, p.maxZ);
        box(m, lines, from.getX(), from.getY(), from.getZ(), to.getX() + 1, to.getY() + 1, to.getZ() + 1, 0.37f, 0.83f, 0.55f, 1);
        int layer = b.state() == Builder.State.IDLE ? p.minY : Math.max(p.minY, Math.min(p.maxY, b.layer()));
        BlockPos me = mc.player.getBlockPos().subtract(p.origin());
        for (int z = Math.max(p.minZ, me.getZ() - RANGE); z <= Math.min(p.maxZ, me.getZ() + RANGE); z++) {
            for (int x = Math.max(p.minX, me.getX() - RANGE); x <= Math.min(p.maxX, me.getX() + RANGE); x++) {
                if (p.kind(x, layer, z) != BlockRules.Kind.PRIMARY || b.done().get(p.index(x, layer, z))) continue;
                BlockPos c = p.world(x, layer, z);
                box(m, lines, c.getX() + 0.2, c.getY() + 0.2, c.getZ() + 0.2, c.getX() + 0.8, c.getY() + 0.8, c.getZ() + 0.8, 0.45f, 0.65f, 1, 0.5f);
            }
        }
        BlockPos t = b.target();
        if (t != null) box(m, lines, t.getX(), t.getY(), t.getZ(), t.getX() + 1, t.getY() + 1, t.getZ() + 1, 1, 0.7f, 0.3f, 1);
        m.pop();
    }

    private static void box(MatrixStack m, VertexConsumer v, double x1, double y1, double z1, double x2, double y2, double z2, float r, float g, float b, float a) {
        VertexRendering.drawBox(m, v, x1, y1, z1, x2, y2, z2, r, g, b, a);
    }
}
