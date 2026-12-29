package dev.mcpcraft.mixin;

import dev.mcpcraft.mod.ServerHooks;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerList.class)
abstract class PlayerListMixin {
    @Inject(method = "placeNewPlayer", at = @At("TAIL"))
    private void mcpcraft$join(Connection connection, ServerPlayer player, CommonListenerCookie cookie, CallbackInfo ci) {
        ServerHooks.INSTANCE.joined(player);
    }

    @Inject(method = "remove", at = @At("HEAD"))
    private void mcpcraft$leave(ServerPlayer player, CallbackInfo ci) {
        ServerHooks.INSTANCE.left(player);
    }

    @Inject(
        method = "broadcastChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;Ljava/util/function/Predicate;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/network/chat/ChatType$Bound;)V",
        at = @At("HEAD"))
    private void mcpcraft$chat(PlayerChatMessage message, Predicate<ServerPlayer> filtered, ServerPlayer sender, ChatType.Bound type, CallbackInfo ci) {
        ServerHooks.INSTANCE.chat(sender, message.decoratedContent());
    }

    @Inject(method = "broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Ljava/util/function/Function;Z)V", at = @At("HEAD"))
    private void mcpcraft$system(Component message, Function<ServerPlayer, Component> perPlayer, boolean overlay, CallbackInfo ci) {
        ServerHooks.INSTANCE.systemMessage(message);
    }
}
