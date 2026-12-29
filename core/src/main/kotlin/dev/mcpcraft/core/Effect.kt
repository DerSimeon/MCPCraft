package dev.mcpcraft.core

/** What a call does to the game, stated to clients as MCP tool annotations. */
enum class Effect(val readOnly: Boolean, val destructive: Boolean, val idempotent: Boolean) {
    /** Only reads. */
    READ(true, false, true),
    /** Changes something that cannot simply be undone; repeating it acts again. */
    WRITE(false, true, false),
    /** Replaces state with the given value; repeating it changes nothing more. */
    OVERWRITE(false, true, true),
    /** Acts without destroying anything; repeating it acts again. */
    ACT(false, false, false),
    /** Sets input or session state; repeating it changes nothing more. */
    STEER(false, false, true),
}
