package org.visadahyu.datapavan.network.owner

import android.os.Build
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * Whether this phone's Android loses a file descriptor of its system process at each question whose a connection is
 * (`ConnectivityManager.getConnectionOwnerUid`). Most of Android 10's releases do: `InetDiagMessage.getConnectionOwnerUid`
 * opens a socket and never closes it. Google closed it for Android 10 in March 2020 ("Fix FD leak in
 * ConnectivityManager.getConnectionOwnerUid", bug 141603906), but in its own quarterly releases alone, android-10.0.0_r30 to
 * r45: r1 to r29, r46 and r47 do not close it, nor do the tags read of `android-security-10.0.0_r48` to `r75`, the line of the
 * monthly security updates (six of the 28, the first and the last among them). Android 11 to 17 close it, each read at its
 * first release. A maker's Android 10 may be built from either line, and neither its version nor its patch level says which.
 * The phone's own code does:
 * the method is in `/system/framework/services.jar`, which every app may read, or, where a build moved the code out of the
 * JAR, in `services.vdex` beside it.
 *
 * The answer is one of three, never a guess: [Reading.LEAKS] only where the method is understood whole, opens a descriptor
 * and lets go of it nowhere; [Reading.CLOSES] where it closes it on the way it takes when nothing fails; everything else,
 * a file that cannot be read among it, is [Reading.CANNOT_TELL].
 *
 * Read on the caller's thread, once for each build of the phone's system, never where a flow waits: over the Android 10
 * emulator image's own 12 MB file 4 ms the first time and 1 ms after on a computer, with 3 MB of the file's pages mapped
 * meanwhile and nothing of it in the heap; not measured on a phone (the debug dump's `owner-leak-files` says its time).
 * AOSP's Android 10 build leaves the code in the JAR, stored as it is (build/soong, java.go, shouldUncompressDex); a JAR
 * without it is read in the .vdex, whose layout is art's vdex_file.h, seen on no phone yet.
 */
internal object OwnerLeak {
    enum class Reading { LEAKS, CLOSES, CANNOT_TELL }

    /** What was read, where, and why it says so: for the debug dump and the tests. */
    data class Found(val reading: Reading, val why: String) {
        /** Whether it is of the phone's code, to be kept; not one the process had no room for, which is read again. */
        val kept: Boolean get() = why != NO_ROOM
    }

    /** Raised when the rule or the reader changes, so that a reading kept from an earlier version is made again. */
    const val VERSION = 1

    /**
     * This phone's reading: below Android 11 the code's own, from Android 11 always [Reading.CLOSES]. A JAR that is packed is
     * unpacked in memory: where the process has no room for it, the phone cannot be told from one that loses descriptors, and
     * the network part goes on.
     */
    fun ofPhone(sdk: Int = Build.VERSION.SDK_INT, read: () -> Found = ::ofFiles): Found = when {
        sdk > Build.VERSION_CODES.Q -> Found(Reading.CLOSES, "android-$sdk")
        else -> try {
            read()
        } catch (e: OutOfMemoryError) {
            Found(Reading.CANNOT_TELL, NO_ROOM)
        }
    }

    /** The reading of the JAR [jar], or, where it holds no code, of the first of [vdexes] that does. */
    fun ofFiles(): Found = ofFiles(JAR, vdexes())

    fun ofFiles(jar: File, vdexes: List<File>): Found {
        var why = "no-code"
        for (file in listOf(jar) + vdexes) {
            val found = try {
                RandomAccessFile(file, "r").use { open ->
                    val map = open.channel.map(FileChannel.MapMode.READ_ONLY, 0, open.length())
                    val dexes = if (file == jar) inJar(map) else inVdex(map)
                    if (dexes.isEmpty()) null else judge(dexes)
                }
            } catch (e: IOException) {
                // Not there, or not for an app to read.
                why = "unread-${file.extension}"
                null
            } catch (e: DataFormatException) {
                Found(Reading.CANNOT_TELL, "broken-${file.extension}")
            } catch (e: IllegalArgumentException) {
                Found(Reading.CANNOT_TELL, "broken-${file.extension}")
            } catch (e: IndexOutOfBoundsException) {
                Found(Reading.CANNOT_TELL, "broken-${file.extension}")
            } catch (e: BufferUnderflowException) {
                Found(Reading.CANNOT_TELL, "broken-${file.extension}")
            }
            if (found != null) return found.copy(why = "${found.why} ${file.name}")
        }
        return Found(Reading.CANNOT_TELL, why)
    }

    /** The rule, over every DEX file of the system process's code. */
    fun judge(dexes: List<Dex>): Found {
        fun bodies(type: String) = dexes.firstNotNullOfOrNull { it.bodies(type) }
        val question = bodies(QUESTION) ?: return Found(Reading.CANNOT_TELL, "no-class")
        val body = question[ASK]?.singleOrNull() ?: return Found(Reading.CANNOT_TELL, "no-method")
        if (body.normally.none(Call::givesDescriptor)) return Found(Reading.CANNOT_TELL, "opens-nothing")
        if (body.normally.any(::closes)) return Found(Reading.CLOSES, "closes")
        if (body.opaque || !body.calls.all { known(it) && plain(it) }) return Found(Reading.CANNOT_TELL, "another-body")
        // It lets go of the descriptor nowhere itself: nor may a method it hands it to. (Those give objects back, an
        // answer's bytes: only the question's own body must keep nothing.)
        val helpers = body.calls.filter(Call::takesDescriptor).map { it.owner to it.name }.toMutableList()
        val read = mutableSetOf<Pair<String, String>>()
        while (helpers.isNotEmpty()) {
            val helper = helpers.removeAt(helpers.lastIndex)
            if (helper.first == OS || !read.add(helper)) continue
            val inside = bodies(helper.first)?.get(helper.second) ?: return Found(Reading.CANNOT_TELL, "no-helper")
            if (!inside.flatMap(Body::calls).all(::known)) return Found(Reading.CANNOT_TELL, "another-helper")
            helpers += inside.flatMap(Body::calls).filter(Call::takesDescriptor).map { it.owner to it.name }
        }
        return Found(Reading.LEAKS, "never-closes")
    }

    /**
     * Whether a call closes the descriptor it is given: the ways Android's own code has to do it. A call that only looks
     * like one is not taken for one: then the body is another than Google's, and cannot be told.
     */
    private fun closes(call: Call): Boolean = call.takesDescriptor && (call.owner to call.name) in CLOSES

    /**
     * Whether a call is one after which the descriptor is as open as before: one that is not given it, or that is one of
     * Google's own four, whose code is read in turn, or one of the system calls that leave it open.
     */
    private fun known(call: Call): Boolean = !call.takesDescriptor ||
        call.owner == QUESTION || call.owner == SOCKET || (call.owner == OS && call.name in LEAVES_OPEN)

    /** Whether the question's own call is one that keeps nothing it is given as a plain object: a log's, or Java's own. */
    private fun plain(call: Call): Boolean = call.takesDescriptor || call.givesDescriptor || call.owner in LOGS ||
        call.owner.startsWith("Ljava/lang/")

    private fun inJar(jar: ByteBuffer): List<Dex> {
        val zip = jar.order(ByteOrder.LITTLE_ENDIAN)
        val end = (zip.limit() - 22 downTo maxOf(0, zip.limit() - 22 - 0xffff)).firstOrNull { zip.getInt(it) == END }
            ?: throw IllegalArgumentException("not a JAR")
        val dexes = mutableListOf<Dex>()
        var at = zip.getInt(end + 16)
        repeat(short(zip, end + 10)) {
            require(zip.getInt(at) == ENTRY) { "not an entry" }
            val lengths = Triple(short(zip, at + 28), short(zip, at + 30), short(zip, at + 32))
            val name = String(CharArray(lengths.first) { (zip.get(at + 46 + it).toInt() and 0xff).toChar() })
            if (CODE.matches(name)) {
                val local = zip.getInt(at + 42)
                val start = local + 30 + short(zip, local + 26) + short(zip, local + 28)
                dexes += Dex(content(zip, start, short(zip, at + 10), zip.getInt(at + 20), zip.getInt(at + 24)))
            }
            at += 46 + lengths.first + lengths.second + lengths.third
        }
        return dexes
    }

    /** One entry: a view of the file where it is stored, as Android 10's build stores it; else unpacked in memory. */
    private fun content(zip: ByteBuffer, start: Int, method: Int, packed: Int, size: Int): ByteBuffer {
        val view = view(zip, start, packed)
        if (method == STORED) return view
        require(method == DEFLATED && size in 0..MOST_UNPACKED) { "an entry packed another way, or too large" }
        val bytes = ByteArray(packed).also { view.get(it) }
        val unpacked = ByteArray(size)
        val inflater = Inflater(true)
        try {
            inflater.setInput(bytes)
            var done = 0
            while (done < size) {
                val more = inflater.inflate(unpacked, done, size - done)
                require(more > 0) { "cut short" }
                done += more
            }
        } finally {
            inflater.end()
        }
        return ByteBuffer.wrap(unpacked)
    }

    /**
     * The DEX files in Android 10's .vdex (art's vdex_file.h, verifier version 021, section version 002): behind the
     * header, a checksum each and the section's header, each at a multiple of four, with four bytes before it. A file
     * whose section is empty holds none: the JAR has the code. Another version's, or a compact DEX file, throws.
     */
    private fun inVdex(vdex: ByteBuffer): List<Dex> {
        val file = vdex.order(ByteOrder.LITTLE_ENDIAN)
        require(file.getInt(0) == VDEX && file.getInt(4) == VDEX_10) { "not Android 10's .vdex" }
        if (file.getInt(8) == NO_CODE) return emptyList()
        require(file.getInt(8) == WITH_CODE) { "another section" }
        val count = file.getInt(12)
        require(count in 1..MOST_DEXES) { "a count of DEX files that cannot be" }
        var at = 28 + 4 * count + 12
        return List(count) {
            val dex = Dex(view(file, at + 4, file.limit() - at - 4))
            at = (at + 4 + dex.size + 3) and 3.inv()
            dex
        }
    }

    private fun view(file: ByteBuffer, start: Int, length: Int): ByteBuffer {
        require(start >= 0 && length >= 0 && start + length.toLong() <= file.limit()) { "outside the file" }
        val view = file.duplicate()
        view.position(start)
        view.limit(start + length)
        return view.slice()
    }

    private fun short(file: ByteBuffer, at: Int): Int = file.getShort(at).toInt() and 0xffff

    private fun vdexes(): List<File> = Build.SUPPORTED_ABIS.mapNotNull(SETS::get).map { File("/system/framework/oat/$it/services.vdex") }

    private val JAR = File("/system/framework/services.jar")
    private val SETS = mapOf("arm64-v8a" to "arm64", "armeabi-v7a" to "arm", "x86_64" to "x86_64", "x86" to "x86")
    private val CODE = Regex("classes[0-9]*\\.dex")

    private const val NO_ROOM = "no-room"

    private const val QUESTION = "Landroid/net/netlink/InetDiagMessage;"
    private const val SOCKET = "Landroid/net/netlink/NetlinkSocket;"
    private const val OS = "Landroid/system/Os;"
    private const val ASK = "getConnectionOwnerUid"
    private val CLOSES = setOf(
        "Landroid/net/util/SocketUtils;" to "closeSocket",
        "Llibcore/io/IoUtils;" to "closeQuietly",
        "Llibcore/io/IoUtils;" to "close",
        "Llibcore/io/IoBridge;" to "closeAndSignalBlockedThreads",
        OS to "close",
    )
    private val LOGS = setOf("Landroid/util/Log;", "Landroid/util/Slog;")
    private val LEAVES_OPEN = setOf("connect", "bind", "read", "write", "setsockoptInt", "setsockoptTimeval", "getsockname")

    private const val END = 0x06054b50
    private const val ENTRY = 0x02014b50
    private const val STORED = 0
    private const val DEFLATED = 8

    /** Unpacked in memory at most: Android 10's largest seen is 11 MB. */
    private const val MOST_UNPACKED = 32 shl 20
    private const val MOST_DEXES = 32
    private const val VDEX = 0x78656476
    private const val VDEX_10 = 0x00313230
    private const val NO_CODE = 0x00303030
    private const val WITH_CODE = 0x00323030
}
