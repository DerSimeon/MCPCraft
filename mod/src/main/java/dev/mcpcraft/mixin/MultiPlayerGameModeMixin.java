package dev.mcpcraft.mixin;

import dev.mcpcraft.mod.client.Recorder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** What the player does by hand, for recordings. */
@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
    @Inject(method = "destroyBlock", at = @At("HEAD"))
    private void mcpcraft$break(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        Recorder.INSTANCE.broke(pos);
    }

    @Inject(method = "useItemOn", at = @At("HEAD"))
    private void mcpcraft$beforeUse(LocalPlayer player, InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
        Recorder.INSTANCE.beforeUse(hand, hit);
    }

    @Inject(method = "useItemOn", at = @At("RETURN"))
    private void mcpcraft$afterUse(LocalPlayer player, InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
        if (cir.getReturnValue().consumesAction()) Recorder.INSTANCE.usedOn(hand, hit);
    }

    @Inject(method = "useItem", at = @At("RETURN"))
    private void mcpcraft$useItem(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (cir.getReturnValue().consumesAction()) Recorder.INSTANCE.usedItem(hand);
    }

    @Inject(method = "attack", at = @At("HEAD"))
    private void mcpcraft$attack(Player player, Entity target, CallbackInfo ci) {
        Recorder.INSTANCE.entity("attack", target);
    }

    // Its parameters changed in 26.1, so the target is taken from the crosshair.
    @Inject(method = "interact", at = @At("RETURN"))
    private void mcpcraft$interact(CallbackInfoReturnable<InteractionResult> cir) {
        Entity target = Minecraft.getInstance().crosshairPickEntity;
        if (target != null && cir.getReturnValue().consumesAction()) Recorder.INSTANCE.entity("use_entity", target);
    }
}
