package dev.mcpcraft.mixin;

import dev.mcpcraft.mod.client.ClientHooks;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void mcpcraft$tick(CallbackInfo ci) {
        ClientHooks.INSTANCE.tick();
    }

    @Inject(method = "runTick", at = @At("RETURN"))
    private void mcpcraft$frame(boolean advance, CallbackInfo ci) {
        ClientHooks.INSTANCE.frame();
    }

    /** Vanilla drops the block being mined whenever the attack key is up; the bot mines without it. */
    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void mcpcraft$mining(boolean held, CallbackInfo ci) {
        if (ClientHooks.INSTANCE.getMining()) ci.cancel();
    }
}
