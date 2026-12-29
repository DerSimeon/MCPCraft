package dev.mcpcraft.mixin;

import dev.mcpcraft.mod.ServerHooks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
    @Inject(method = "addEntity", at = @At("RETURN"))
    private void mcpcraft$spawn(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValue()) ServerHooks.INSTANCE.spawned(entity);
    }
}
