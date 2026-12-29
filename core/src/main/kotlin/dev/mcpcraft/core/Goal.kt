package dev.mcpcraft.core

class Goal(
    var id: Int = 0, var parent: Int? = null, var title: String = "", var detail: String = "", var doneWhen: String = "",
    var status: String = "pending", var priority: Int = 0, var outcome: String = "",
) {
    val open get() = status == "pending" || status == "active"
}
