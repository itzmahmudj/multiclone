package com.multiclone.app.engine

import com.multiclone.app.R
import com.multiclone.app.domain.Issue
import java.io.ByteArrayOutputStream

/** Little-endian Android ResChunk_header helpers. All offsets are relative to the owning chunk. */
internal fun ByteArray.u8(at: Int) = this[at].toInt() and 255
internal fun ByteArray.u16(at: Int) = u8(at) or (u8(at + 1) shl 8)
internal fun ByteArray.i32(at: Int) = u16(at) or (u16(at + 2) shl 16)
internal fun ByteArray.short(at: Int, n: Int) {
    this[at] = n.toByte()
    this[at + 1] = (n ushr 8).toByte()
}
internal fun ByteArray.int(at: Int, n: Int) {
    short(at, n)
    short(at + 2, n ushr 16)
}
internal fun ByteArray.end(at: Int): Int {
    if (at < 0 || at > size - 8 || u16(at + 2) < 8 ||
        i32(at + 4) !in u16(at + 2)..(size - at)) throw Issue(R.string.bad_res)
    return at + i32(at + 4)
}
internal fun ByteArray.children(): List<Int> = buildList {
    var p = u16(2)
    require(end(0) == this@children.size)
    while (p < this@children.size) {
        add(p)
        p = end(p)
    }
}
internal fun ByteArray.chunk(at: Int) = copyOfRange(at, end(at))
internal fun ByteArray.sized() = apply { int(4, size) }
internal fun ByteArrayOutputStream.word(n: Int) {
    write(n)
    write(n ushr 8)
}
internal fun ByteArrayOutputStream.dword(n: Int) {
    word(n)
    word(n ushr 16)
}
internal fun binary(block: ByteArrayOutputStream.() -> Unit): ByteArray =
    ByteArrayOutputStream().apply(block).toByteArray()

/**
 * Append-only pool. Old indices and the original style spans must remain intact:
 * entries in other chunks can address the same string for unrelated purposes.
 */
internal class Strings(private val src: ByteArray = ByteArray(28).apply {
    short(0, 1)
    short(2, 28)
    int(4, 28)
    int(20, 28)
}) {
    val count = src.i32(8)
    private val styles = src.i32(12)
    private val utf8 = src.i32(16) and 256 != 0
    private val first = src.i32(20).let { if (count == 0 && it == 0) src.size else it }
    private val stop = src.i32(24).let { if (it == 0) src.size else it }
    private val extra = ArrayList<String>()
    private val byValue = HashMap<String, Int>()

    init {
        require(src.u16(0) == 1 && src.u16(2) == 28 && count >= 0 && styles >= 0 &&
            28L + 4L * count + 4L * styles <= first && first <= stop && stop <= src.size)
    }

    operator fun get(i: Int): String {
        if (i >= count) return extra[i - count]
        require(i >= 0)
        var p = first + src.i32(28 + 4 * i)
        require(p in first until stop)
        if (utf8) {
            fun length(): Int {
                val n = src.u8(p++)
                return if (n < 128) n else ((n and 127) shl 8) or src.u8(p++)
            }
            length()
            val n = length()
            require(n < stop - p)
            return String(src, p, n, Charsets.UTF_8)
        }
        var n = src.u16(p)
        p += 2
        if (n >= 32768) {
            n = ((n and 32767) shl 16) or src.u16(p)
            p += 2
        }
        require(n in 0 until ((stop - p) / 2))
        return String(src, p, n * 2, Charsets.UTF_16LE)
    }

    fun add(value: String): Int {
        extra.add(value)
        return count + extra.lastIndex
    }

    fun intern(value: String): Int = byValue.getOrPut(value) { add(value) }

    fun encode(): ByteArray {
        if (extra.isEmpty()) return src
        val offsets = ArrayList<Int>()
        val body = binary {
            write(src, first, stop - first)
            for (s in extra) {
                offsets += size()
                if (utf8) {
                    fun length(n: Int) {
                        require(n < 32768)
                        if (n >= 128) write(128 or (n ushr 8))
                        write(n)
                    }
                    val bytes = s.toByteArray()
                    length(s.length)
                    length(bytes.size)
                    write(bytes)
                    write(0)
                } else {
                    require(s.length < 32768)
                    word(s.length)
                    write(s.toByteArray(Charsets.UTF_16LE))
                    word(0)
                }
            }
            while (size() % 4 != 0) write(0)
        }
        val start = first + 4 * extra.size
        return binary {
            word(1)
            word(28)
            dword(0)
            dword(count + extra.size)
            dword(styles)
            dword(src.i32(16) and 1.inv()) // no longer sorted
            dword(start)
            dword(if (styles > 0) start + body.size else 0)
            write(src, 28, 4 * count)
            offsets.forEach { dword(it) }
            write(src, 28 + 4 * count, first - 28 - 4 * count)
            write(body)
            write(src, stop, src.size - stop)
        }.sized()
    }
}
