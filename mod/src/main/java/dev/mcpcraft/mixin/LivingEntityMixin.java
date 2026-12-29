package dev.mcpcraft.mixin;

import dev.mcpcraft.mod.ServerHooks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
    @Inject(method = "hurtServer", at = @At("RETURN"))
    private void mcpcraft$hurt(ServerLevel level, DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValue()) ServerHooks.INSTANCE.hurt((LivingEntity) (Object) this, source, amount);
    }

    @Inject(method = "die", at = @At("HEAD"))
    private void mcpcraft$die(DamageSource source, CallbackInfo ci) {
        ServerHooks.INSTANCE.died((LivingEntity) (Object) this, source);
    }
}
