package dev.mcpcraft.core

/** Ends a job with an explanation instead of a crash. */
class JobFailed(message: String) : Exception(message)
