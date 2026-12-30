package com.multiclone.app.engine

import com.multiclone.app.R
import com.multiclone.app.domain.Issue

private const val START = 0x102
private const val END = 0x103
private const val MAP = 0x180
private const val ANDROID = "http://schemas.android.com/apk/res/android"
private val classTags = setOf("application", "activity", "activity-alias", "service", "receiver",
    "provider", "instrumentation")
private val classAttrs = setOf("targetActivity", "parentActivityName", "backupAgent",
    "appComponentFactory", "manageSpaceActivity", "zygotePreloadName")
private val declarations = setOf("permission", "permission-group", "permission-tree")
private val permissionAttrs = setOf("permission", "readPermission", "writePermission", "permissionGroup")
private val branding = mapOf("label" to 0x01010001, "icon" to 0x01010002, "roundIcon" to 0x0101052c)

internal data class Identity(
    val source: String,
    val target: String,
    val label: String,
    val icon: Int,
    val permissions: Set<String>,
    val authority: (Int) -> String? = { null }
) {
    fun unique(name: String): String = when {
        name == source -> target
        name.startsWith("$source.") -> target + name.removePrefix(source)
        else -> "$target.$name"
    }
    fun qualified(name: String) = when {
        name.startsWith('.') -> source + name
        '.' !in name -> "$source.$name"
        else -> name
    }
}

/** Patches typed AXML values without globally replacing strings used by class names. */
internal class Manifest(private val raw: ByteArray) {
    private val offsets = raw.children()
    private val pool = Strings(raw.chunk(offsets.first()))
    private val mapAt = offsets.firstOrNull { raw.u16(it) == MAP }
    private val ids = mutableListOf<Int>()
    private val nodes = linkedMapOf<Int, Tag>()
    val permissions = mutableSetOf<String>()

    private inner class Attribute(val bytes: ByteArray) {
        val key get() = pool[bytes.i32(4)]
        val id get() = ids.getOrElse(bytes.i32(4)) { 0 }
        val value get() = if (bytes.u8(15) == 3) pool[bytes.i32(16)] else null
        val android get() = bytes.i32(0).let { it >= 0 && pool[it] == ANDROID }
        fun set(data: Int, type: Int) {
            bytes.int(8, if (type == 3) data else -1)
            bytes.short(12, 8)
            bytes[14] = 0
            bytes[15] = type.toByte()
            bytes.int(16, data)
        }
        fun text(s: String) = set(pool.intern(s), 3)
    }

    private inner class Tag(val at: Int, val parent: Tag?) {
        val name = pool[raw.i32(at + 20)]
        private val base = at + 16 + raw.u16(at + 24)
        val attrs = ArrayList<Attribute>()
        var launch = false
        init {
            val count = raw.u16(at + 28)
            require(raw.u16(at + 26) == 20 && base >= at + 36 && base + count * 20 == raw.end(at))
            repeat(count) { i ->
                val p = base + 20 * i
                attrs += Attribute(raw.copyOfRange(p, p + 20))
            }
        }
        fun get(key: String) = attrs.find { it.key == key && it.android }
        private fun insert(key: String): Attribute {
            val resId = branding.getValue(key)
            var keyIndex = ids.indexOf(resId)
            if (keyIndex < 0) {
                keyIndex = pool.add(key)
                while (ids.size < keyIndex) ids += 0
                ids += resId
            }
            val ns = (0 until pool.count).firstOrNull { pool[it] == ANDROID } ?: pool.intern(ANDROID)
            val added = Attribute(ByteArray(20).apply { int(0, ns); int(4, keyIndex) })
            val pos = attrs.indexOfFirst { it.id > resId || it.id == 0 }
            attrs.add(if (pos < 0) attrs.size else pos, added)
            return added
        }
        fun brand(who: Identity, force: Boolean) {
            for (key in branding.keys) {
                val a = get(key) ?: if (force && key != "roundIcon") insert(key) else continue
                if (key == "label") a.text(who.label) else a.set(who.icon, 1)
            }
        }
        fun encode(): ByteArray {
            val head = raw.copyOfRange(at, base)
            head.short(28, attrs.size)
            // id, class and style are 1-based positions within the attribute list.
            for (slot in listOf(30, 32, 34)) {
                val prev = head.u16(slot)
                if (prev != 0) {
                    val original = raw.i32(base + (prev - 1) * 20 + 4)
                    head.short(slot, attrs.indexOfFirst { it.bytes.i32(4) == original } + 1)
                }
            }
            return binary {
                write(head)
                attrs.forEach { write(it.bytes) }
            }.sized()
        }
    }

    init {
        if (raw.u16(0) != 3) throw Issue(R.string.bad_manifest)
        mapAt?.let { p ->
            for (i in p + 8 until raw.end(p) step 4) ids += raw.i32(i)
        }
        var parent: Tag? = null
        for (p in offsets) when (raw.u16(p)) {
            START -> {
                val t = Tag(p, parent)
                nodes[p] = t
                val name = t.get("name")?.value
                if (t.name in declarations && name != null) permissions.add(name)
                if (t.name == "category" && name in listOf("android.intent.category.LAUNCHER",
                        "android.intent.category.LEANBACK_LAUNCHER")) {
                    t.parent?.launch = true
                    t.parent?.parent?.launch = true
                }
                parent = t
            }
            END -> parent = parent?.parent
        }
        require(nodes.values.first().name == "manifest" && parent == null)
    }

    fun contract(): Pair<List<String>, List<String>> {
        val addresses = mutableListOf<String>()
        val rights = mutableListOf<String>()
        for (t in nodes.values) {
            val name = t.get("name")?.value.orEmpty()
            if (t.name == "provider" && t.parent?.name == "application") {
                val value = t.get("authorities")?.value ?: throw Issue(R.string.bad_provider)
                addresses += "$name=$value"
            }
            if (t.name in declarations || t.name.startsWith("uses-permission")) {
                val limits = t.attrs.filter { it.android && it.key in setOf("protectionLevel","maxSdkVersion",
                    "usesPermissionFlags","permissionFlags","knownCerts") }.map {
                    "${it.key}=${it.value ?: it.bytes.i32(16)}"
                }.sorted()
                rights += "${t.name}:$name:$limits"
            }
            for (a in t.attrs) if (a.android && a.key in permissionAttrs) {
                rights += "${t.name}:$name:${a.key}=${a.value ?: a.bytes.i32(16)}"
            }
        }
        return addresses.sorted() to rights.sorted()
    }

    fun patch(who: Identity, baseApk: Boolean): ByteArray {
        var appFound = false
        for (t in nodes.values) {
            if (t.name == "manifest") {
                val pkg = t.attrs.first { it.key == "package" && !it.android }
                if (pkg.value != who.source) throw Issue(R.string.updated)
                if (t.get("sharedUserId") != null) throw Issue(R.string.bad_uid)
                pkg.text(who.target)
            }
            if (t.name == "application") {
                appFound = true
                t.brand(who, baseApk)
            } else if (t.launch) t.brand(who, false)
            for (a in t.attrs) {
                if (!a.android) continue
                val key = a.key
                val name = a.value
                if (key == "authorities" && t.name == "provider" && t.parent?.name == "application") {
                    val resolved = name ?: who.authority(a.bytes.i32(16))
                    if (resolved.isNullOrBlank()) throw Issue(R.string.bad_provider)
                    a.text(resolved.split(';').joinToString(";") { who.unique(it.trim()) })
                    continue
                }
                if (name.isNullOrEmpty()) continue
                when {
                    (key == "name" && t.name in classTags) || key in classAttrs ->
                        a.text(who.qualified(name))
                    key == "targetPackage" && name == who.source -> a.text(who.target)
                    key in listOf("process", "taskAffinity") &&
                        (name == who.source || name.startsWith(who.source + ":")) ->
                        a.text(who.target + name.removePrefix(who.source))
                    (key in permissionAttrs || (key == "name" &&
                        (t.name in declarations || t.name.startsWith("uses-permission")))) &&
                        name in who.permissions -> a.text(who.unique(name))
                }
            }
        }
        if (baseApk && !appFound) throw Issue(R.string.bad_manifest)
        val map = binary {
            word(MAP); word(8); dword(8 + ids.size * 4)
            ids.forEach { dword(it) }
        }
        return binary {
            write(raw, 0, raw.u16(2))
            write(pool.encode())
            if (ids.isNotEmpty()) write(map)
            for (p in offsets.drop(1)) {
                if (p == mapAt) continue
                val node = nodes[p]
                if (node == null) write(raw, p, raw.i32(p + 4)) else write(node.encode())
            }
        }.sized()
    }
}
