package dev.mcpcraft.core

/** Reads and writes gzipped NBT as plain Kotlin values, as far as schematics need it. */
object Nbt {
    private const val MAX_BYTES = 64L * 1024 * 1024

    fun read(bytes: ByteArray): Map<String, Any> {
        // The limit stops a small file from unpacking into gigabytes.
        val raw = java.util.zip.GZIPInputStream(bytes.inputStream()).use { it.readNBytes(MAX_BYTES.toInt() + 1) }
        if (raw.size > MAX_BYTES) badRequest("The schematic is too large.")
        val input = java.io.DataInputStream(raw.inputStream())
        try {
            if (input.readByte().toInt() != 10) badRequest("Not an NBT file.")
            input.readUTF()
            @Suppress("UNCHECKED_CAST")
            return input.value(10, 0) as Map<String, Any>
        } catch (e: java.io.IOException) {
            badRequest("The NBT file is damaged: ${e.message}")
        }
    }

    private fun java.io.DataInputStream.value(type: Int, depth: Int): Any {
        if (depth > 64) badRequest("The NBT file is nested too deeply.")
        fun size() = readInt().also { if (it < 0 || it > available()) badRequest("The NBT file is damaged.") }
        return when (type) {
            1 -> readByte(); 2 -> readShort(); 3 -> readInt(); 4 -> readLong(); 5 -> readFloat(); 6 -> readDouble()
            7 -> readNBytes(size())
            8 -> readUTF()
            9 -> {
                val element = readByte().toInt()
                val count = readInt()
                if (count > 0 && (element == 0 || count > available())) badRequest("The NBT file is damaged.")
                List(maxOf(count, 0)) { value(element, depth + 1) }
            }
            10 -> buildMap {
                var next = readByte().toInt()
                while (next != 0) {
                    put(readUTF(), value(next, depth + 1))
                    next = readByte().toInt()
                }
            }
            11 -> IntArray(size()) { readInt() }
            12 -> LongArray(size()) { readLong() }
            else -> badRequest("The NBT file is damaged.")
        }
    }

    fun write(name: String, root: Map<String, Any>): ByteArray {
        val bytes = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(java.util.zip.GZIPOutputStream(bytes)).use { it.writeByte(10); it.writeUTF(name); it.value(root) }
        return bytes.toByteArray()
    }

    private fun type(v: Any) = when (v) { is Short -> 2; is Int -> 3; is ByteArray -> 7; is String -> 8; is List<*> -> 9; is Map<*, *> -> 10; else -> error("no NBT type for ${v.javaClass}") }

    private fun java.io.DataOutputStream.value(v: Any) {
        when (v) {
            is Short -> writeShort(v.toInt())
            is Int -> writeInt(v)
            is String -> writeUTF(v)
            is ByteArray -> { writeInt(v.size); write(v) }
            is List<*> -> { writeByte(if (v.isEmpty()) 0 else type(v[0]!!)); writeInt(v.size); v.forEach { value(it!!) } }
            is Map<*, *> -> { v.forEach { (k, e) -> writeByte(type(e!!)); writeUTF(k as String); value(e) }; writeByte(0) }
        }
    }
}
