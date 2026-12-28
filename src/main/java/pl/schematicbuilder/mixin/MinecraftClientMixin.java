package pl.schematicbuilder.mixin;

import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pl.schematicbuilder.bot.Hands;

/** Gdy lewy przycisk myszy nie jest wciśnięty, gra co tick przerywa kopanie. Bot kopie bez myszy. */
@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
    @Inject(method = "handleBlockBreaking", at = @At("HEAD"), cancellable = true)
    private void schematicbuilder$keepBreaking(boolean breaking, CallbackInfo ci) {
        if (Hands.breaking) ci.cancel();
    }
}
