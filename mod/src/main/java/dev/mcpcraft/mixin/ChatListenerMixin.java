package dev.mcpcraft.mixin;

import com.mojang.authlib.GameProfile;
import dev.mcpcraft.mod.client.ClientHooks;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChatListener.class)
abstract class ChatListenerMixin {
    @Inject(method = "handlePlayerChatMessage", at = @At("HEAD"))
    private void mcpcraft$player(PlayerChatMessage message, GameProfile sender, ChatType.Bound type, CallbackInfo ci) {
        ClientHooks.INSTANCE.chat("player:" + type.name().getString(), message.decoratedContent());
    }

    @Inject(method = "handleDisguisedChatMessage", at = @At("HEAD"))
    private void mcpcraft$disguised(Component message, ChatType.Bound type, CallbackInfo ci) {
        ClientHooks.INSTANCE.chat("player:" + type.name().getString(), message);
    }

    @Inject(method = "handleSystemMessage", at = @At("HEAD"))
    private void mcpcraft$system(Component message, boolean overlay, CallbackInfo ci) {
        if (!overlay) ClientHooks.INSTANCE.chat("server", message);
    }
}
