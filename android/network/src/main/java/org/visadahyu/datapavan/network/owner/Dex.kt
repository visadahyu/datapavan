package org.visadahyu.datapavan.network.owner

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A method a body calls: its class and name as DEX writes them, and whether it takes a file descriptor or gives one. */
internal data class Call(val owner: String, val name: String, val takesDescriptor: Boolean, val givesDescriptor: Boolean)

/**
 * What a method's code does, as far as [OwnerLeak] needs it: every call in it ([calls]), those on the way it takes when
 * nothing fails ([normally], never through a `catch`), and whether something in it cannot be told ([opaque]): an object
 * kept in a field, an array or a return, where a descriptor could live on, or a call whose method the code does not name.
 */
internal class Body(val calls: List<Call>, val normally: List<Call>, val opaque: Boolean)

/**
 * The part of one DEX file that [OwnerLeak] reads: a class's methods and what their code calls
 * (source.android.com/docs/core/runtime/dex-format, versions 035 to 039; and the opcodes Android 10's compiler may put
 * in the place of others in a .vdex file, art's dex_instruction_list.h). [data] holds the file from its first byte and may
 * hold more behind it. Nothing in the file is trusted: a place outside it throws, as does a file that is not DEX or is
 * cut short, and [OwnerLeak] reads every such error as "cannot be told". Only the pages it looks at are read.
 */
internal class Dex(data: ByteBuffer) {
    private val dex: ByteBuffer = data.slice().order(ByteOrder.LITTLE_ENDIAN)

    /** The file's own length, by its header. */
    val size: Int

    private val strings: Table
    private val types: Table
    private val protos: Table
    private val methods: Table
    private val classes: Table

    init {
        require(dex.remaining() >= HEADER && dex.getInt(0) == MAGIC && dex.get(7).toInt() == 0) { "not DEX" }
        require(dex.getInt(40) == LITTLE) { "not little-endian" }
        size = dex.getInt(32)
        require(size in HEADER..dex.remaining()) { "cut short" }
        dex.limit(size)
        strings = Table(56, 4)
        types = Table(64, 4)
        protos = Table(72, 12)
        methods = Table(88, 8)
        classes = Table(96, 32)
    }

    /** One of the header's tables, its count and place at [at], each row [width] bytes. */
    private inner class Table(at: Int, val width: Int) {
        val count = dex.getInt(at)
        private val start = dex.getInt(at + 4)

        init {
            require(count >= 0 && start >= 0 && start + count.toLong() * width <= size) { "a table outside the file" }
        }

        fun row(index: Int): Int {
            require(index in 0 until count) { "a row outside its table" }
            return start + index * width
        }
    }

    /** The names of the methods of the class [type] (`Landroid/.../Name;`) with their bodies, or null where it is not here. */
    fun bodies(type: String): Map<String, List<Body>>? {
        val wanted = typeOf(type) ?: return null
        val row = (0 until classes.count).asSequence().map(classes::row).firstOrNull { dex.getInt(it) == wanted } ?: return null
        val found = mutableMapOf<String, MutableList<Body>>()
        val at = dex.getInt(row + 24)
        if (at == 0) return found
        val cursor = Cursor(at)
        val fields = cursor.uleb() + cursor.uleb()
        val kinds = listOf(cursor.uleb(), cursor.uleb())
        repeat(fields) { cursor.uleb(); cursor.uleb() }
        for (count in kinds) {
            var index = 0
            repeat(count) {
                index += cursor.uleb()
                cursor.uleb()
                val code = cursor.uleb()
                if (code != 0) found.getOrPut(string(dex.getInt(methods.row(index) + 4))) { mutableListOf() } += body(code)
            }
        }
        return found
    }

    private inner class Cursor(private var at: Int) {
        fun uleb(): Int {
            var value = 0
            for (shift in 0..28 step 7) {
                val byte = dex.get(at++).toInt()
                value = value or ((byte and 0x7f) shl shift)
                if (byte and 0x80 == 0) {
                    require(value >= 0) { "a count too large" }
                    return value
                }
            }
            throw IllegalArgumentException("a number without an end")
        }
    }

    private fun string(index: Int): String {
        val cursor = dex.duplicate()
        cursor.position(dex.getInt(strings.row(index)))
        while (cursor.get().toInt() and 0x80 != 0) Unit
        val bytes = java.io.ByteArrayOutputStream()
        while (true) {
            val byte = cursor.get().toInt()
            if (byte == 0) return bytes.toString(Charsets.ISO_8859_1.name())
            bytes.write(byte)
        }
    }

    /** The index of the type [name], an ASCII name, or null: the strings are sorted, and the types by their strings. */
    private fun typeOf(name: String): Int? {
        val string = search(strings.count) { string(it).compareTo(name) } ?: return null
        return search(types.count) { dex.getInt(types.row(it)).compareTo(string) }
    }

    private fun search(count: Int, against: (Int) -> Int): Int? {
        var low = 0
        var high = count - 1
        while (low <= high) {
            val middle = (low + high) ushr 1
            val order = against(middle)
            when {
                order == 0 -> return middle
                order < 0 -> low = middle + 1
                else -> high = middle - 1
            }
        }
        return null
    }

    private fun type(index: Int): String = string(dex.getInt(types.row(index)))

    private fun call(index: Int): Call {
        val method = methods.row(index)
        val proto = protos.row(short(method + 2))
        val list = dex.getInt(proto + 8)
        val takes = list != 0 && (0 until dex.getInt(list)).any { type(short(list + 4 + it * 2)) == DESCRIPTOR }
        return Call(type(short(method)), string(dex.getInt(method + 4)), takes, type(dex.getInt(proto + 4)) == DESCRIPTOR)
    }

    private fun short(at: Int): Int = dex.getShort(at).toInt() and 0xffff

    /** What the code at [code] does: read once from end to end, and once along the way it takes when nothing fails. */
    private fun body(code: Int): Body {
        val length = dex.getInt(code + 12)
        require(length in 1..MAX_UNITS && code + 16L + length * 2L <= size) { "code outside the file" }
        val units = IntArray(length) { short(code + 16 + it * 2) }
        val calls = mutableMapOf<Int, Call>()
        var opaque = false
        var at = 0
        while (at < length) {
            val op = units[at] and 0xff
            when (op) {
                in INVOKES -> calls[at] = call(units[at + 1])
                // A virtual call by its number in a table alone, as the compiler leaves it: its method is not told, but
                // one that passes nothing but the object it is called on passes no descriptor.
                INVOKE_QUICK -> if (units[at] ushr 12 != 1) opaque = true
                in KEEPS -> opaque = true
            }
            at += width(units, at)
        }
        val seen = BooleanArray(length)
        val ahead = ArrayDeque(listOf(0))
        while (ahead.isNotEmpty()) {
            val here = ahead.removeLast()
            require(here in 0 until length) { "a jump outside the code" }
            if (seen[here]) continue
            seen[here] = true
            when (units[here] and 0xff) {
                in ENDS -> Unit
                GOTO -> ahead += here + (units[here] shr 8).toByte()
                GOTO_16 -> ahead += here + units[here + 1].toShort()
                GOTO_32 -> ahead += here + (units[here + 1] or (units[here + 2] shl 16))
                in IFS -> {
                    ahead += here + units[here + 1].toShort()
                    ahead += here + 2
                }
                in SWITCHES -> opaque = true
                else -> ahead += here + width(units, here)
            }
        }
        return Body(calls.values.toList(), calls.filterKeys { seen[it] }.values.toList(), opaque)
    }

    /** How many units the instruction at [at] takes, or the table some instructions keep behind the code. */
    private fun width(units: IntArray, at: Int): Int = when (units[at]) {
        PACKED_SWITCH -> units[at + 1] * 2 + 4
        SPARSE_SWITCH -> units[at + 1] * 4 + 2
        ARRAY_DATA -> ((units[at + 2] or (units[at + 3] shl 16)).toLong() * units[at + 1] + 1).div(2).plus(4)
            .also { require(it in 4..MAX_UNITS) { "a table outside the code" } }.toInt()
        else -> WIDTHS[units[at] and 0xff].digitToInt().also { require(it > 0) { "an opcode DEX does not have" } }
    }

    companion object {
        private const val HEADER = 0x70
        private const val MAGIC = 0x0a786564
        private const val LITTLE = 0x12345678
        private const val MAX_UNITS = 0xffff
        const val DESCRIPTOR = "Ljava/io/FileDescriptor;"

        private const val GOTO = 0x28
        private const val GOTO_16 = 0x29
        private const val GOTO_32 = 0x2a
        private const val INVOKE_QUICK = 0xe9
        private const val PACKED_SWITCH = 0x0100
        private const val SPARSE_SWITCH = 0x0200
        private const val ARRAY_DATA = 0x0300
        private val IFS = 0x32..0x3d
        private val SWITCHES = 0x2b..0x2c

        /** The returns, a throw, and `return-void-no-barrier`. */
        private val ENDS = setOf(0x0e, 0x0f, 0x10, 0x11, 0x27, 0x73)
        private val INVOKES = (0x6e..0x72).toSet() + (0x74..0x78)

        /**
         * Where an object may live on after the code, or a call is not named: a returned object, an array filled or
         * written, a field written (also by its place alone), and the calls by a range, a handle or a call site.
         */
        private val KEEPS = setOf(0x11, 0x24, 0x25, 0x4d, 0x5b, 0x69, 0xe8, 0xea, 0xfa, 0xfb, 0xfc, 0xfd)

        /** Each opcode's units, 0 for one that DEX does not have. */
        private val WIDTHS = listOf(
            "1123123123111111", "1112322352232112", "2122333112333222", "2222222222222200",
            "0000222222222222", "2222222222222222", "2222222222222233", "3331333330011111",
            "1111111111111111", "2222222222222222", "2222222222222222", "1111111111111111",
            "1111111111111111", "2222222222222222", "2222222223322222", "2220000000443322",
        ).joinToString("")
    }
}
