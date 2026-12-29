package dev.mcpcraft.mod.compat

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.ChatComponent
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

var Minecraft.openScreen: Screen?
    get() = screen
    set(value) = setScreen(value)

val Minecraft.chat: ChatComponent get() = gui.chat
fun Minecraft.showOverlay(text: Component) = gui.setOverlayMessage(text, false)
val Minecraft.frameBuffer: RenderTarget get() = mainRenderTarget

val gpuName: String get() = RenderSystem.getDevice().let { "${it.renderer} (${it.vendor}, ${it.backendName} ${it.version})" }
