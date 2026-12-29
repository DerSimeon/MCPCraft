package dev.mcpcraft.mod.compat

import net.minecraft.client.gui.components.AbstractWidget

val AbstractWidget.shown: Boolean get() = isVisible
