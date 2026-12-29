package dev.mcpcraft.mod.client

import com.google.gson.JsonObject
import dev.mcpcraft.core.Args
import dev.mcpcraft.core.Effect.ACT
import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.group
import dev.mcpcraft.core.notFound
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.compat.openScreen
import dev.mcpcraft.mod.compat.shown
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.AbstractButton
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Checkbox
import net.minecraft.client.gui.components.CycleButton
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.events.ContainerEventHandler
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.gui.screens.ConfirmLinkScreen
import net.minecraft.client.gui.screens.DirectJoinServerScreen
import net.minecraft.client.gui.screens.ManageServerScreen
import net.minecraft.client.gui.screens.NoticeWithLinkScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.dialog.DialogScreen
import net.minecraft.client.gui.screens.inventory.AbstractCommandBlockEditScreen
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen
import net.minecraft.client.gui.screens.inventory.BookEditScreen
import net.minecraft.client.gui.screens.inventory.JigsawBlockEditScreen
import net.minecraft.client.gui.screens.inventory.StructureBlockEditScreen
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen
import net.minecraft.client.gui.screens.reporting.AbstractReportScreen
import net.minecraft.client.gui.screens.reporting.ReportPlayerScreen
import net.minecraft.client.gui.screens.social.SocialInteractionsScreen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.input.MouseButtonInfo
import net.minecraft.realms.RealmsScreen

/** Screens where a click or text reaches other people, accounts or commands. */
private fun refused(screen: Screen) = when (screen) {
    // By type, not by class name: in the finished 1.21.11 Fabric jar Minecraft's classes have other names.
    is ChatScreen, is JoinMultiplayerScreen, is DirectJoinServerScreen, is ManageServerScreen, is ConfirmLinkScreen, is NoticeWithLinkScreen,
    is RealmsScreen, is AbstractCommandBlockEditScreen, is StructureBlockEditScreen, is JigsawBlockEditScreen, is AbstractReportScreen<*>,
    is ReportPlayerScreen, is SocialInteractionsScreen, is AbstractSignEditScreen, is BookEditScreen, is DialogScreen<*> -> true
    // Newer versions only, and those keep their names.
    else -> ".friends." in screen.javaClass.name
}

private val DANGEROUS = Regex("quit game|realms|delete|reset demo|re-create", RegexOption.IGNORE_CASE)
private const val WIDGET = "Id from get_ui, or the exact label."

fun registerUiTools(tools: ToolRegistry) = tools.group("ui") {
    tool("get_ui", READ, "The buttons, checkboxes, sliders, text fields and texts of the open screen with id, state and position. Chat, server list, link, command block, sign, book and account screens are refused. Inventory slots are not widgets: use the container tools.", untrusted = true) {
        onClient { mc -> describe(mc) }
    }

    tool("click_widget", ACT, "Left-clicks a widget of the open screen and returns the screen after it. Buttons that quit, delete or reset are refused. For sliders, fraction picks the position.", {
        string("widget", WIDGET); number("fraction", 0.0..1.0, default = 0.5)
    }, untrusted = true) { a ->
        onClient { mc ->
            val w = find(mc, a)
            if (DANGEROUS.containsMatchIn(w.message.string)) fail("ui_refused", "\"${w.message.string}\" is left to the player.")
            if (!w.active) fail("disabled", "That widget is disabled.")
            val x = w.x + 1 + (w.width - 2) * a.num("fraction")
            val event = MouseButtonEvent(x, w.y + w.height / 2.0, MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0))
            val clicked = w.mouseClicked(event, false)
            w.mouseReleased(event)
            describe(mc).apply { addProperty("clicked", clicked) }
        }
    }

    tool("set_text_field", ACT, "Replaces the text of a text field on the open screen and returns what the field accepted.", { string("widget", WIDGET); string("text", max = 256) }, untrusted = true) { a ->
        onClient { mc ->
            val field = find(mc, a) as? EditBox ?: fail("not_a_text_field", "That widget is not a text field.")
            field.value = a.str("text")
            obj("value" to field.value)
        }
    }
}

private fun widgets(mc: Minecraft): List<AbstractWidget> {
    if (ClientGame.paused) fail("paused", "The player paused the AI.")
    val screen = mc.openScreen ?: fail("no_screen", "No screen is open.")
    if (refused(screen)) fail("ui_refused", "This screen is left to the player.")
    fun collect(e: GuiEventListener): List<AbstractWidget> = listOfNotNull(e as? AbstractWidget) + ((e as? ContainerEventHandler)?.children()?.flatMap(::collect).orEmpty())
    return screen.children().flatMap(::collect).distinct().filter { it.shown }
}

private fun find(mc: Minecraft, a: Args): AbstractWidget {
    val all = widgets(mc)
    val key = a.str("widget")
    key.toIntOrNull()?.let { return all.getOrNull(it) ?: notFound("There is no widget $it; get_ui lists them.") }
    val named = all.filter { it.message.string.equals(key, ignoreCase = true) }
    return named.singleOrNull() ?: if (named.isEmpty()) notFound("There is no widget \"$key\".") else fail("ambiguous", "${named.size} widgets are called \"$key\"; use the id.")
}

private fun describe(mc: Minecraft): JsonObject {
    if (mc.openScreen == null) return obj("screen" to "none")
    return obj("screen" to kind(mc), "title" to mc.openScreen?.title?.string, "widgets" to widgets(mc).mapIndexed { i, w ->
        obj(
            "id" to i, "text" to w.message.string, "active" to w.active, "x" to w.x, "y" to w.y, "width" to w.width, "height" to w.height,
            "type" to when (w) {
                is Checkbox -> "checkbox"
                is CycleButton<*> -> "cycle"
                is AbstractSliderButton -> "slider"
                is EditBox -> "text_field"
                is AbstractButton -> "button"
                else -> "other"
            },
            "checked" to (w as? Checkbox)?.selected(), "value" to (w as? EditBox)?.value,
        )
    })
}
