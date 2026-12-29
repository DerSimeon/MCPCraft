package dev.mcpcraft.mixin;

import dev.mcpcraft.mod.ServerHooks;
import java.util.function.BooleanSupplier;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin {
    @Inject(method = "tickServer", at = @At("TAIL"))
    private void mcpcraft$tick(BooleanSupplier hasTime, CallbackInfo ci) {
        ServerHooks.INSTANCE.tick((MinecraftServer) (Object) this);
    }

    @Inject(method = "stopServer", at = @At("HEAD"))
    private void mcpcraft$stop(CallbackInfo ci) {
        ServerHooks.INSTANCE.stopping((MinecraftServer) (Object) this);
    }
}
