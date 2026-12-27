package org.visadahyu.datapavan.network.activity

import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.visadahyu.datapavan.network.SealedFile
import org.visadahyu.datapavan.network.activity.SendMarks.ANALYTICS
import org.visadahyu.datapavan.network.activity.SendMarks.TOTAL
import org.visadahyu.datapavan.network.log.AppState
import org.visadahyu.datapavan.network.log.EngineRecords
import org.visadahyu.datapavan.network.log.LogClock
import org.visadahyu.datapavan.network.log.LogRecord
import org.visadahyu.datapavan.network.tunnel.KeyHome
import org.visadahyu.datapavan.network.tunnel.Opened
import org.visadahyu.datapavan.network.tunnel.TunnelStore
import org.visadahyu.datapavan.network.tunnel.Wrap

/** A key that is made at the first wrap, opens nothing while [locked] nor what another one sealed, and says of itself whether it is there. */
internal class MadeUpKey : Wrap {
    var made = 0
    var there = false
    var locked = false
    var refuses = false

    override fun wrap(slot: Int, part: Wrap.Part, plain: ByteArray): ByteArray {
        if (refuses) throw java.security.GeneralSecurityException("refused")
        if (!there) made++
        there = true
        return byteArrayOf(made.toByte(), part.ordinal.toByte()) + plain.map { (it.toInt() xor 0x5a).toByte() }.toByteArray()
    }

    override fun unwrap(slot: Int, part: Wrap.Part, wrapped: ByteArray): Opened = when {
        locked -> Opened.Locked
        !there || wrapped.size < 2 || wrapped[0] != made.toByte() || wrapped[1] != part.ordinal.toByte() -> Opened.Lost
        else -> Opened.Plain(wrapped.drop(2).map { (it.toInt() xor 0x5a).toByte() }.toByteArray())
    }

    override fun destroy() {
        there = false
    }

    override fun home() = KeyHome.UNKNOWN
}

/** Runs each task at once, on the caller's thread. */
internal class AtOnce : AbstractExecutorService() {
    override fun execute(command: Runnable) = command.run()
    override fun shutdown() = Unit
    override fun shutdownNow(): List<Runnable> = emptyList()
    override fun isShutdown() = false
    override fun isTerminated() = false
    override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
}

/** How the opt-in baseline is kept: off by default, sealed, written while the phone is unlocked, and gone with everything that takes it (ADR 0046, decision 4; ADR 0047, decision 3). */
class BaselineStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app = MadeUpList.APP
    private val day = 20_449L
    private var now = at(day, 12)
    private var elapsed = 1_000L
    private val key = MadeUpKey()
    private val installed = HashMap<Int, Long?>()
    private var list: Kinds.Trackers? = MadeUpList.trackers
    private var profile = false
    private var shown = 0
    private lateinit var store: BaselineStore

    private fun at(day: Long, hour: Int, minute: Int = 0) = LocalDate.ofEpochDay(day).atTime(hour, minute).toInstant(ZoneOffset.UTC).toEpochMilli()

    private val clock = object : LogClock {
        override fun now() = now
        override fun zone(): ZoneId = ZoneOffset.UTC
    }

    private val phone = object : BaselineStore.Phone {
        override fun trackers() = list
        override fun groupOf(uid: Int): String? = null
        override fun installedAt(uid: Int): Long? = installed.getOrDefault(uid, 0L)
        override fun carries(uid: Int) = uid == 10_200
        override fun profile() = profile
        override fun elapsed() = elapsed
        override fun forgetShown() {
            shown++
        }
    }

    private val path get() = File(folder.root, "baseline")
    private var disk = TunnelStore.Disk { file, bytes -> file.writeBytes(bytes) }

    /** The process begins, with what the one before left on the disk. */
    private fun process() = BaselineStore(SealedFile(path, key, Wrap.Part.BASELINE, disk), clock, phone, AtOnce()).also { store = it }

    @Before
    fun begin() {
        process()
    }

    private fun turnOn() {
        var took: Boolean? = null
        store.turn(true) { took = it }
        assertEquals(true, took)
    }

    /** The app sends [bytes] to an analytics tracker now, and the engine's records of it come. */
    private fun sends(bytes: Long, uid: Int? = app, state: Int = AppState.BACKGROUND, start: Long = now) =
        store.take { listOf(MadeUpList.segment("a.counts.example", 1, bytes, state, uid, start = start)) }

    private fun kept(): Baseline = (store.read() as BaselineStore.Reading.Kept).baseline

    /** What the file itself holds. */
    private fun written(): Baseline? = (SealedFile(path, key, Wrap.Part.BASELINE).read() as? Opened.Plain)?.let { Baseline.parse(it.bytes) }

    private fun Baseline.today(uid: Int = app) = sent[uid]?.let { it[TOTAL] to it[ANALYTICS] }

    private fun hours(many: Int, on: Long = day) = repeat(many) { store.hour(on) }

    /** Off until turned on: no file, no key, and nothing of what apps send is counted for it. */
    @Test
    fun itIsOffUntilTurnedOn() {
        sends(5)
        hours(6)
        store.returned(day, setOf(app))
        store.screenOff()
        store.settle()
        assertEquals(listOf(false, false, 0), listOf(store.on, path.exists(), key.made))
        assertEquals(BaselineStore.Reading.Off, store.read())
        turnOn()
        assertEquals(true to Baseline.begin(day, MadeUpList.trackers.byPlace), store.on to kept())
    }

    /** What the engine's records say is in it at once, and in the file a quarter of an hour after the last writing, or as the screen goes off, once each. */
    @Test
    fun theRecordsJoinIt() {
        turnOn()
        sends(5)
        assertEquals(5L to 5L, kept().today())
        assertEquals("the first of a process", 5L to 5L, written()?.today())
        sends(7)
        assertEquals(12L to 12L, kept().today())
        assertEquals(5L to 5L, written()?.today())
        elapsed += BaselineStore.EVERY_MS
        sends(1)
        assertEquals(13L to 13L, written()?.today())
        sends(2)
        store.screenOff()
        assertEquals(15L to 15L, written()?.today())
        assertEquals(15L to 15L, kept().today())
        // The engine's own batch, as it comes: its records are of other days than this one.
        store.take(EngineRecords.batch)
        assertEquals(15L to 15L, kept().today())
    }

    /** Nothing is kept of the user's tool, of an SDK Runtime's number, of what had no app's name, nor of what went out while the app was in use. */
    @Test
    fun whatIsNotKept() {
        turnOn()
        for (uid in listOf(10_200, 20_123, null)) sends(5, uid)
        sends(5, state = AppState.IN_USE)
        sends(5, state = AppState.NOTIFICATION)
        assertEquals(emptySet<Int>(), kept().apps)
        assertEquals(emptySet<Int>(), written()?.apps)
    }

    /** On a locked phone nothing of it can be read; what comes meanwhile waits, and joins it once the phone is unlocked, over a midnight too. */
    @Test
    fun aLockedPhoneOpensNothingAndLosesNothing() {
        turnOn()
        sends(5)
        val before = path.readBytes()
        key.locked = true
        elapsed += BaselineStore.EVERY_MS
        sends(7)
        assertEquals(BaselineStore.Reading.Closed, store.read())
        store.screenOff()
        now = at(day + 1, 7)
        sends(100)
        sends(20, start = at(day, 23, 50))
        store.settle()
        assertTrue("nothing was written", before.contentEquals(path.readBytes()))
        key.locked = false
        assertEquals(100L to 100L, kept().today())
        assertEquals(32L, kept().now.most.getValue(app)[TOTAL])
        store.settle()
        assertEquals(kept(), written())
        assertEquals(100L to 32L, written()?.let { it.sent.getValue(app)[TOTAL] to it.now.most.getValue(app)[TOTAL] })
    }

    /** Six hours make the day count, whatever process they are of: a death of one takes what was not written, and never adds an hour. */
    @Test
    fun aDayCountsBySixHours() {
        turnOn()
        now = at(day + 1, 12)
        hours(5, day + 1)
        assertFalse(kept().counts)
        hours(1, day + 1)
        assertTrue(kept().counts)
        store.settle()
        process()
        assertTrue("what was written stays", kept().counts)
        // A phone that ends the process each night: its hours before and after are of one day.
        now = at(day + 2, 12)
        hours(5, day + 2)
        store.settle()
        process()
        assertFalse(kept().counts)
        hours(1, day + 2)
        assertTrue(kept().counts)
        store.settle()
        store.settle()
        process()
        now = at(day + 3, 12)
        hours(3, day + 3)
        store.settle()
        store.settle()
        hours(2, day + 3)
        assertEquals("each hour once", false to 2, kept().let { it.counts to it.learned })
        hours(1, day + 3)
        assertTrue(kept().counts)
    }

    /** What had no state, and what only a DNS answer named so, wait for the day's end in the file, as today's other numbers do: a phone that ends the process each night loses neither. */
    @Test
    fun whatMayHaveBeenOutlivesTheProcess() {
        turnOn()
        store.take { listOf(MadeUpList.segment("a.counts.example", 0, 400_000, start = now)) }
        sends(30, state = AppState.LATE)
        store.settle()
        process()
        store.take { listOf(MadeUpList.segment("a.counts.example", 0, 100_000, start = now)) }
        store.settle()
        process()
        now = at(day + 1, 9)
        store.settle()
        assertEquals(500_030L to 500_030L, written()?.now?.most?.get(app)?.let { it[TOTAL] to it[ANALYTICS] })
    }

    /** A day ends in the file a quarter of an hour after its midnight, once its last records came, and not as the screen goes off; in what is read it ends at once. */
    @Test
    fun aDayEndsInTheFileOnceItsRecordsCame() {
        turnOn()
        sends(5)
        elapsed += BaselineStore.EVERY_MS
        now = at(day + 1, 0, 14)
        sends(1)
        assertEquals(listOf(day + 1, day), listOf(kept().today, written()?.today))
        now = at(day + 1, 0, 15)
        store.screenOff()
        assertEquals(day, written()?.today)
        sends(3, start = at(day, 23, 59))
        assertEquals(listOf(day + 1, 8L, 1L), written()?.let { listOf(it.today, it.now.most.getValue(app)[TOTAL], it.sent.getValue(app)[TOTAL]) })
    }

    /** What had no state told is no part of today, and joins the most as the day ends, also where the file was written meanwhile. */
    @Test
    fun whatHadNoStateWaitsForTheDaysEnd() {
        turnOn()
        sends(5)
        sends(30, state = AppState.LATE)
        store.screenOff()
        sends(4)
        store.screenOff()
        assertEquals(9L to 9L, written()?.today())
        now = at(day + 1, 9)
        store.settle()
        assertEquals(39L, written()?.now?.most?.getValue(app)?.get(TOTAL))
    }

    /** Destinations left out hold the kinds by what a day adds up to, over the writings; and so does a return into the VPN hold the app, once. */
    @Test
    fun theHoldsAddUpOverTheWritings() {
        turnOn()
        fun leftOut(bytes: Long) = store.take { listOf(MadeUpList.leftOut(bytes).copy(start = now)) }
        leftOut(6_000)
        store.screenOff()
        assertEquals(emptyMap<Int, Baseline.Held>(), written()?.held)
        leftOut(4_000)
        store.returned(day, setOf(10_124))
        store.screenOff()
        assertEquals(mapOf(app to Baseline.Held(0, Baseline.TODAY), 10_124 to Baseline.Held(7, 0)), written()?.held)
    }

    /** The profile's clear, and a wipe's, take what waits; what was counted before one and comes after it is dropped. */
    @Test
    fun aClearTakesWhatWaits() {
        turnOn()
        sends(5)
        sends(7)
        hours(6)
        store.clear()
        assertEquals(5L to 5L, kept().today())
        assertFalse(kept().counts)
        store.take { listOf(MadeUpList.segment("a.counts.example", 1, 9, start = now)).also { store.clear() } }
        assertEquals("the batch was opened after it", 14L to 14L, kept().today())
        list = Kinds.Trackers({ hosts -> store.clear(); MadeUpList.trackers.matching(hosts) }, MadeUpList.trackers.byId, MadeUpList.trackers.kindsOf, MadeUpList.trackers.groupOf, "")
        sends(100)
        list = MadeUpList.trackers
        assertEquals("a clear while it is counted", 5L to 5L, kept().today())
    }

    /** Under ADR 0047's profile it is off whatever is on the disk, and turned on it takes the file and the key; turned off again, nothing is back. */
    @Test
    fun theProfileKeepsNothing() {
        turnOn()
        sends(5)
        sends(6)
        profile = true
        assertEquals(false to BaselineStore.Reading.Off, store.on to store.read())
        sends(7)
        assertTrue(store.wipe())
        assertEquals(listOf(false, false, 1), listOf(path.exists(), key.there, shown))
        var took: Boolean? = null
        store.turn(true) { took = it }
        assertEquals("nor can it be turned on", listOf(false, false, false), listOf(took, path.exists(), key.there))
        profile = false
        store.settle()
        assertEquals(false to BaselineStore.Reading.Off, store.on to store.read())
        turnOn()
        assertEquals("nothing of before", emptySet<Int>(), kept().apps)
    }

    /** "Start again" and the log's wipe delete all of it, its key too, and begin anew where it was on; turned off, it goes and stays gone. */
    @Test
    fun startAgainDeletesAllOfIt() {
        store.startAgain()
        assertEquals("it was off", false to 0, store.on to key.made)
        turnOn()
        sends(5)
        sends(6)
        val before = path.readBytes()
        now = at(day + 3, 12)
        store.startAgain()
        assertEquals(Baseline.begin(day + 3, MadeUpList.trackers.byPlace), kept())
        assertEquals("another key", 2, key.made)
        path.writeBytes(before)
        assertEquals("what flash kept opens no more, and it begins anew", Baseline.begin(day + 3, MadeUpList.trackers.byPlace), kept())
        store.turn(false)
        assertEquals(listOf(false, false), listOf(path.exists(), key.there))
        assertEquals(3 to false, shown to store.on)
    }

    /** Where the phone's Keystore refuses the key, or does not open at once what it sealed, it stays off, and leaves nothing. */
    @Test
    fun aPhoneThatCannotKeepItSaysSo() {
        fun took(): Boolean? {
            var took: Boolean? = null
            store.turn(true) { took = it }
            return took
        }
        key.refuses = true
        assertEquals(listOf(false, false), listOf(took(), path.exists()))
        key.refuses = false
        key.locked = true
        assertEquals(listOf(false, false, false), listOf(took(), path.exists(), key.there))
        key.locked = false
        list = null
        assertEquals("with no list of trackers", listOf(false, false), listOf(took(), path.exists()))
    }

    /** An app's numbers go with the app, and those of one whose number another app holds since; Android's own numbers with no package stay. */
    @Test
    fun theNumbersOfAnAppGoWithIt() {
        turnOn()
        for (uid in listOf(app, 10_124, 1_051)) sends(5, uid)
        store.screenOff()
        installed[1_051] = null
        installed[app] = null
        assertEquals(setOf(10_124, 1_051), kept().apps)
        store.settle()
        assertEquals(setOf(10_124, 1_051), written()?.apps)
        // Removed and another installed while the network part did not run.
        now = at(day + 2, 12)
        installed[10_124] = at(day + 1, 10)
        process()
        sends(8, 10_124)
        assertEquals(8L to 8L, kept().today(10_124))
        assertNull(kept().now.most[10_124])
    }

    /** The hours and the returns are those that the log is told, whatever the log itself keeps. */
    @Test
    fun theDaysMarksTellIt() {
        turnOn()
        now = at(day + 1, 1)
        val marks = DayMarks(clock).also { it.baseline = store }
        marks.begin()
        marks.known(now, now + 6 * 3_600_000 - 1)
        assertFalse(kept().counts)
        marks.known(now, now + 6 * 3_600_000)
        assertTrue(kept().counts)
        marks.returned(emptyList())
        assertEquals(emptyMap<Int, Baseline.Held>(), kept().held)
        marks.returned(listOf(10_124))
        assertEquals(mapOf(10_124 to Baseline.Held(7, 0)), kept().held)
    }

    /** An hour and a return that come while the file is written, from other threads, are of the next writing, and none is counted twice (the review's minor 12). */
    @Test
    fun whatComesWhileItIsWrittenIsNotLost() {
        turnOn()
        now = at(day + 1, 12)
        var once = {}
        disk = TunnelStore.Disk { file, bytes -> once().also { once = {} }; file.writeBytes(bytes) }
        process()
        hours(3, day + 1)
        sends(5)
        once = {
            hours(2, day + 1)
            hours(1, day + 2)
            store.returned(day + 1, setOf(app))
            store.returned(day + 2, setOf(10_124))
        }
        sends(7)
        store.screenOff()
        assertEquals(3 to 12L, written()?.let { it.hours to it.sent.getValue(app)[TOTAL] })
        assertEquals(5, kept().hours)
        // The next day began meanwhile: its hour and its return stay for it.
        now = at(day + 2, 12)
        hours(5, day + 2)
        assertEquals(6 to mapOf(app to Baseline.Held(7, 0), 10_124 to Baseline.Held(7, 0)), kept().let { it.hours to it.held })
        store.settle()
        store.settle()
        assertEquals(6 to 12L, written()?.let { it.hours to it.now.most.getValue(app)[TOTAL] })
    }

    /** While no list of trackers can be read, nothing is counted, and the day is none that counts: "nothing" would be of what was not looked at. */
    @Test
    fun aDayThatCouldNotBeCountedDoesNotCount() {
        turnOn()
        now = at(day + 1, 12)
        hours(6, day + 1)
        list = null
        sends(5)
        list = MadeUpList.trackers
        assertEquals(false to emptySet<Int>(), kept().let { it.counts to it.apps })
    }

    /** Each day that ends is told before it joins the most, by a reading and by a writing. */
    @Test
    fun aDayThatEndsIsTold() {
        turnOn()
        sends(5)
        val told = ArrayList<Baseline>()
        store.ends = { told += it }
        now = at(day + 1, 12)
        assertEquals(listOf(day), (store.read() as BaselineStore.Reading.Kept).ended.map { it.today })
        assertEquals("a reading writes nothing", 0, told.size)
        store.settle()
        assertEquals(listOf(day to (5L to 5L)), told.map { it.today to it.today() })
        store.settle()
        assertEquals(1, told.size)
    }
}
