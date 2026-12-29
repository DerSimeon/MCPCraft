package dev.mcpcraft.mod.compat

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.ChatComponent
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

var Minecraft.openScreen: Screen?
    get() = gui.screen()
    set(value) = gui.setScreen(value)

val Minecraft.chat: ChatComponent get() = gui.hud.chat
fun Minecraft.showOverlay(text: Component) = gui.hud.setOverlayMessage(text, false)
val Minecraft.frameBuffer: RenderTarget get() = gameRenderer.mainRenderTarget()

val gpuName: String get() = RenderSystem.getDevice().deviceInfo.let { "${it.name()} (${it.vendorName()}, ${it.backendName()} ${it.driverInfo()})" }
