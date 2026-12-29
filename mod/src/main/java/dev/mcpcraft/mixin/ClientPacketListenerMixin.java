package dev.mcpcraft.mixin;

import dev.mcpcraft.mod.client.ClientHooks;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
    @Inject(method = "sendChat", at = @At("HEAD"))
    private void mcpcraft$chat(String message, CallbackInfo ci) {
        ClientHooks.INSTANCE.sentChat(message);
    }

    /** Keeps /mcpcraft in the client, so it works on every server. */
    @Inject(method = "sendCommand", at = @At("HEAD"), cancellable = true)
    private void mcpcraft$command(String command, CallbackInfo ci) {
        if (ClientHooks.INSTANCE.command(command)) ci.cancel();
    }
}
