package pl.schematicbuilder;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pl.schematicbuilder.bot.Builder;
import pl.schematicbuilder.gui.BuildHud;
import pl.schematicbuilder.gui.MainScreen;
import pl.schematicbuilder.gui.WorldOverlay;

import java.io.IOException;
import java.nio.file.Files;

public final class SchematicBuilderClient implements ClientModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("SchematicBuilder AI");
    public static BuildConfig config;
    public static Builder builder;
    private static boolean openPanel;

    private static void startFromChat() {
        builder.start();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!builder.active() && mc.player != null) {
            String why = builder.plan == null ? "Najpierw wczytaj schemat: /schematicbuilder" : builder.message();
            mc.player.sendMessage(Text.literal("[SchematicBuilder] " + why), false);
        }
    }

    @Override
    public void onInitializeClient() {
        config = BuildConfig.load();
        builder = new Builder(config);
        try {
            Files.createDirectories(BuildConfig.schematicsDir());
        } catch (IOException e) {
            LOG.warn("Nie utworzono folderu schematics", e);
        }

        KeyBinding panel = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.schematicbuilder.panel",
                InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, "key.categories.schematicbuilder"));
        KeyBinding toggle = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.schematicbuilder.toggle",
                InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, "key.categories.schematicbuilder"));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommandManager.literal("schematicbuilder")
                        .executes(c -> { openPanel = true; return 1; })
                        .then(ClientCommandManager.literal("start").executes(c -> { startFromChat(); return 1; }))
                        .then(ClientCommandManager.literal("pauza").executes(c -> { builder.pause("Budowa wstrzymana"); return 1; }))
                        .then(ClientCommandManager.literal("stop").executes(c -> { builder.stop(); return 1; }))));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (openPanel) { // czat zamyka się po komendzie, więc panel otwieramy chwilę później
                openPanel = false;
                mc.setScreen(new MainScreen());
            }
            while (panel.wasPressed()) if (mc.player != null) mc.setScreen(new MainScreen());
            while (toggle.wasPressed()) {
                if (builder.active()) builder.pause("Budowa wstrzymana");
                else if (builder.state() == Builder.State.PAUSED) builder.start();
            }
            try {
                builder.tick();
            } catch (RuntimeException e) {
                LOG.error("Błąd bota", e);
                builder.pause("Błąd wewnętrzny - szczegóły w logu gry. Możesz spróbować wznowić.");
            }
        });
        HudRenderCallback.EVENT.register((context, counter) -> BuildHud.render(context, MinecraftClient.getInstance()));
        WorldRenderEvents.AFTER_ENTITIES.register(WorldOverlay::render);
    }
}
