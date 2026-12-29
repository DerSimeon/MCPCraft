package dev.mcpcraft.mixin;

import dev.mcpcraft.mod.ServerHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Players replace LivingEntity.die without calling it. */
@Mixin(ServerPlayer.class)
abstract class ServerPlayerMixin {
    @Inject(method = "die", at = @At("HEAD"))
    private void mcpcraft$die(DamageSource source, CallbackInfo ci) {
        ServerHooks.INSTANCE.died((ServerPlayer) (Object) this, source);
    }
}
