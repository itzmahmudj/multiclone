package com.multiclone.app.engine

import com.multiclone.app.R
import com.multiclone.app.domain.Issue

/**
 * Extend the app resource table with two entries. Replacing the bytes behind an existing XML
 * icon with PNG bytes would break the XML loader, and can affect unrelated UI assets.
 */
internal object IconTable {
    const val XML = "res/drawable/mc_echo_adaptive.xml"
    const val PNG = "res/drawable/mc_echo_pixels.png"
    private const val PACKAGE = 0x0200
    private const val TYPE = 0x0201
    private const val SPEC = 0x0202

    private fun app(src: ByteArray, p: Int) = src.u16(p) == PACKAGE && src.i32(p + 8) == 127

    fun typeCount(src: ByteArray): Int {
        if (src.u16(0) != 2) throw Issue(R.string.bad_res)
        return src.children().filter { app(src, it) }.maxOfOrNull { p ->
            val gap = if (src.u16(p + 2) >= 288) src.i32(p + 284) else 0
            src.i32(p + src.i32(p + 268) + 8) + gap
        } ?: 0
    }

    /** Reuse the mipmap type if the app declares it. Feature APKs can reserve additional IDs. */
    fun mipmap(src: ByteArray): Pair<Int, Int>? {
        val p = src.children().firstOrNull { app(src, it) } ?: return null
        val pkg = src.chunk(p)
        val typeNames = Strings(pkg.chunk(pkg.i32(268)))
        val index = (0 until typeNames.count).indexOfFirst { typeNames[it] == "mipmap" }
        if (index < 0) return null
        val id = index + 1
        val spec = pkg.children().firstOrNull { pkg.u16(it) == SPEC && pkg.u8(it + 8) == id }
            ?: return null
        return id to pkg.i32(spec + 12)
    }

    fun iconId(type: Int, first: Int = 0): Int {
        if (first !in 0..65534) throw Issue(R.string.bad_res)
        if (type !in 1..255) throw Issue(R.string.bad_res)
        return 0x7f000000 or (type shl 16) or first
    }

    private fun emptyTable(): ByteArray {
        val strings = Strings().encode()
        val base = ByteArray(288).apply {
            short(0, PACKAGE)
            short(2, 288)
            int(4, 288 + 2 * strings.size)
            int(8, 127)
            int(268, 288)
            int(276, 288 + strings.size)
        }
        return binary {
            word(2); word(12); dword(0); dword(1)
            write(strings); write(base); write(strings); write(strings)
        }.sized()
    }

    fun edit(input: ByteArray?, target: String, type: Int, base: Boolean, first: Int = 0): ByteArray {
        val table = input ?: emptyTable()
        val parts = table.children()
        val globals = parts.first { table.u16(it) == 1 }
        val pool = Strings(table.chunk(globals))
        val xml = if (base) pool.add(XML) else -1
        val png = if (base) pool.add(PNG) else -1
        var patched = false
        val data = binary {
            write(table, 0, table.u16(2))
            for (p in parts) {
                when {
                    p == globals -> write(pool.encode())
                    app(table, p) -> {
                        val pkg = table.chunk(p)
                        require(target.length < 128)
                        pkg.fill(0, 12, 268)
                        target.toByteArray(Charsets.UTF_16LE).copyInto(pkg, 12)
                        if (base) {
                            if (patched || (pkg.u16(2) >= 288 && pkg.i32(284) != 0)) {
                                throw Issue(R.string.bad_res)
                            }
                            write(extend(pkg, type, xml, png, first))
                        } else write(pkg)
                        patched = true
                    }
                    else -> write(table, p, table.i32(p + 4))
                }
            }
        }
        if (base && !patched) throw Issue(R.string.bad_res)
        return data.sized()
    }

    private fun extend(pkg: ByteArray, type: Int, xml: Int, png: Int, first: Int): ByteArray {
        val typeAt = pkg.i32(268)
        val keyAt = pkg.i32(276)
        val types = Strings(pkg.chunk(typeAt))
        val keys = Strings(pkg.chunk(keyAt))
        require(type in 1..255)
        val existing = type <= types.count
        if (!existing) {
            repeat(type - 1 - types.count) { types.add("") }
            types.add("mipmap")
        }
        val count = first + 2
        var found = false
        val key = keys.add("mc_launcher")
        keys.add("mc_foreground")
        val head = pkg.copyOfRange(0, pkg.u16(2))
        val body = binary {
            for (p in pkg.children()) when (p) {
                typeAt -> {
                    head.int(268, head.size + size())
                    write(types.encode())
                }
                keyAt -> {
                    head.int(276, head.size + size())
                    write(keys.encode())
                }
                else -> if (pkg.u16(p) == SPEC && pkg.u8(p + 8) == type) {
                    val oldCount = pkg.i32(p + 12)
                    require(!found && oldCount in 0..first && pkg.i32(p + 4) == 16 + 4 * oldCount)
                    found = true
                    val spec = pkg.chunk(p).copyOf(16 + count * 4)
                    spec.int(12, count)
                    write(spec.sized())
                } else write(pkg, p, pkg.i32(p + 4))
            }
            require(existing == found)
            if (!existing) {
                word(SPEC); word(16); dword(24)
                dword(type); dword(2); dword(0); dword(0)
            }
            // A separate v26 configuration contains only the two new entries.
            val config = ByteArray(64).apply { int(0, 64); short(24, 26) }
            val headerSize = 20 + config.size
            val start = headerSize + 4 * count
            word(TYPE); word(headerSize); dword(start + 32)
            dword(type); dword(count); dword(start); write(config)
            repeat(first) { dword(-1) }
            dword(0); dword(16)
            listOf(xml, png).forEachIndexed { index, value ->
                word(8); word(0); dword(key + index)
                word(8); write(0); write(3); dword(value)
            }
        }
        return (head + body).sized()
    }

    /** Binary adaptive-icon XML for API 26+. Foreground includes the 108dp mask inset. */
    fun adaptive(icon: Int): ByteArray {
        val names = Strings()
        val drawable = names.add("drawable")
        val prefix = names.add("android")
        val uri = names.add("http://schemas.android.com/apk/res/android")
        val root = names.add("adaptive-icon")
        val bg = names.add("background")
        val fg = names.add("foreground")
        return binary {
            word(3); word(8); dword(0)
            write(names.encode())
            word(0x180); word(8); dword(12); dword(0x01010199)
            fun node(kind: Int, size: Int, ns: Int, name: Int) {
                word(kind); word(16); dword(size); dword(1); dword(-1); dword(ns); dword(name)
            }
            fun start(name: Int, attrType: Int = 0, data: Int = 0) {
                val count = if (attrType == 0) 0 else 1
                node(0x102, 36 + 20 * count, -1, name)
                word(20); word(20); word(count); word(0); word(0); word(0)
                if (count > 0) {
                    dword(uri); dword(drawable); dword(-1)
                    word(8); write(0); write(attrType); dword(data)
                }
            }
            node(0x100, 24, prefix, uri)
            start(root)
            start(bg, 0x1c, 0xff171b27.toInt())
            node(0x103, 24, -1, bg)
            start(fg, 1, icon + 1)
            node(0x103, 24, -1, fg)
            node(0x103, 24, -1, root)
            node(0x101, 24, prefix, uri)
        }.sized()
    }
}
