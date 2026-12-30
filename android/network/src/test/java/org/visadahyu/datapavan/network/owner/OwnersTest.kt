package org.visadahyu.datapavan.network.owner

import java.net.InetAddress
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.MemoryPreferences
import org.visadahyu.datapavan.network.Frozen
import org.visadahyu.datapavan.network.owner.OwnerStages.NOBODY
import org.visadahyu.datapavan.network.owner.OwnerStages.Rules
import org.visadahyu.datapavan.network.owner.OwnerStages.Stage
import org.visadahyu.datapavan.network.owner.OwnerStages.Unnamed

/**
 * The one place that asks Android, with the phone's part played by the test ([Owners]): each flow answered by the stage, the
 * tool's port, a search and what the engine was told (ADR 0066). [Owners.forced] stands for an Android 10 that loses
 * descriptors; without it the phone is any other.
 */
class OwnersTest {
    private class Memory(var kept: OwnerQuestions.Kept?) : OwnerQuestions.Store {
        override val boot = 7
        override var opened = true
        override fun read() = kept
        override fun write(kept: OwnerQuestions.Kept) {
            this.kept = kept
        }
    }

    private val tcp = 6
    private val udp = 17
    private val app = InetSocketAddress(InetAddress.getByName("172.31.255.2"), 40_000)
    private val server = InetSocketAddress(InetAddress.getByName("192.0.2.7"), 443)
    private val dns = InetSocketAddress(InetAddress.getByName("172.31.255.1"), 53)
    private val port = InetSocketAddress(InetAddress.getByName("127.0.0.1"), 10_808)
    private val own = InetSocketAddress(InetAddress.getByName("127.0.0.1"), 41_000)
    private var asked = 0

    /** The phone after [count] questions, its rules [rules]. */
    private fun phone(count: Long, rules: Rules = Rules(), losing: Boolean = true): Memory {
        val memory = Memory(OwnerQuestions.Kept(boot = 7, upTo = count))
        Owners.forced = losing
        Owners.started(OwnerQuestions(memory))
        Owners.setting = Owners.Setting(rules, setOf(dns.address), port, TOOL, "tool")
        // The engine as the service tells it, first with the tool inside the tunnel.
        Owners.handed = Owners.unnamed
        Owners.covered = true
        Owners.letThrough = true
        return memory
    }

    private fun uid(remote: InetSocketAddress = server, says: Int = APP, protocol: Int = tcp, search: Boolean = false) =
        Owners.uid(protocol, app, remote, search) { asked++; says }

    private fun owner(says: Int, search: Boolean = false) = Owners.uid(tcp, port, own, search) { asked++; says }

    /** How many questions [flows] cost. */
    private fun cost(flows: () -> Unit): Int {
        asked = 0
        flows()
        return asked
    }

    @After
    fun asAtFirst() {
        Frozen.thaw()
        Owners.ended()
        Owners.started(null)
        Owners.ended()
        Owners.forced = false
        Owners.bounds = OwnerStages.Bounds()
    }

    /** Android 11 and later, and an Android 10 with the repair: every flow is asked about, whatever the count and the rules. */
    @Test
    fun aPhoneThatLosesNothingIsAlwaysAsked() {
        phone(count = 40_000, losing = false)
        assertEquals(3, cost {
            assertEquals(APP, uid())
            assertEquals(APP, uid(dns, protocol = udp))
            assertEquals(APP, owner(says = APP))
        })
        assertEquals(Stage.ALL, Owners.stage)
        assertFalse(Owners.near)
        assertEquals(NOBODY, Owners.leaves)
        assertEquals(Unnamed.AS_BEFORE, Owners.unnamed)
        assertNull(Owners.view.value)
        assertNull(Owners.news())
    }

    @Test
    fun eachStageAsksWhatItShould() {
        phone(count = 0)
        assertEquals(1, cost { assertEquals(APP, uid()) })
        assertEquals("Android's resolver's, unasked", 0, cost { assertEquals(1051, uid(dns, protocol = udp)) })
        phone(count = 16_000)
        assertEquals("no rule needs it", 0, cost { assertEquals(NOBODY, uid()) })
        for (rules in listOf(Rules(tool = true), Rules(tunnel = true), Rules(blocking = true))) {
            phone(count = 16_000, rules)
            assertEquals("$rules", 1, cost { assertEquals(APP, uid()) })
            phone(count = 24_000, rules)
            assertEquals("$rules", 0, cost { assertEquals(NOBODY, uid()) })
        }
    }

    /**
     * The questions go on past the stop, within the reserve, until the engine was told what flows without a name do: else they
     * would leave by the default configuration, or a tracker's unblocked, in the moment between.
     */
    @Test
    fun theStopWaitsUntilTheEngineIsTold() {
        phone(count = 24_000, Rules(tool = true, tunnel = true, blocking = true))
        Owners.handed = Unnamed.AS_BEFORE
        assertEquals("the chain is not told", 1, cost { assertEquals(APP, uid()) })
        Owners.handed = Unnamed.NOWHERE
        Owners.covered = false
        assertEquals("nor blocking", 1, cost { assertEquals(APP, uid()) })
        Owners.covered = true
        assertEquals(0, cost { assertEquals(NOBODY, uid()) })
        phone(count = 24_000, Rules(cut = true))
        Owners.letThrough = false
        assertEquals("with an app's internet cut, nor that what has no name goes through", 1, cost { assertEquals(APP, uid()) })
        Owners.letThrough = true
        assertEquals(0, cost { assertEquals(NOBODY, uid()) })
        phone(count = 30_000, Rules(tool = true))
        Owners.handed = Unnamed.AS_BEFORE
        assertEquals("not past the reserve", 0, cost { assertEquals(NOBODY, uid()) })
    }

    /** The tool left out of the tunnel: its port is asked about once a minute, and none named there is the tool. */
    @Test
    fun theToolsPortIsWatchedOnceItIsOut() {
        phone(count = 24_000, Rules(tool = true))
        assertEquals(TOOL, Owners.leaves)
        assertEquals("inside, its port has no owner any more", 0, cost { assertEquals(NOBODY, owner(says = TOOL)) })
        Owners.setUp(asked = TOOL, out = TOOL)
        assertEquals("asked once, then held", 1, cost {
            assertEquals(TOOL, owner(says = NOBODY))
            assertEquals(TOOL, owner(says = APP))
        })
        Owners.portRefused()
        assertEquals("an app inside that took the port", 1, cost { assertEquals(APP, owner(says = APP)) })
        // Another tool on the same port is not the one that is out, nor is the same one installed anew.
        Owners.setting = Owners.setting.copy(tool = APP)
        assertEquals(Unnamed.NOWHERE, Owners.unnamed)
        assertEquals(0, cost { assertEquals(NOBODY, owner(says = NOBODY)) })
        assertEquals(APP, Owners.leaves)
        Owners.setUp(asked = APP, out = APP)
        assertEquals(Unnamed.TOOL, Owners.unnamed)
        phone(count = 30_000, Rules(tool = true))
        Owners.setUp(asked = TOOL, out = TOOL)
        assertEquals("past the reserve", 0, cost { assertEquals(NOBODY, owner(says = NOBODY)) })
    }

    /** The screens know that the tool is out from its leaving on, which comes some time before the stop, and until the run's end. */
    @Test
    fun theScreensKnowThatTheToolIsOutBeforeTheStop() {
        phone(count = 23_000, Rules(tool = true))
        assertEquals(TOOL, Owners.leaves)
        val out = { checkNotNull(Owners.view.value).toolOut }
        assertFalse("not yet set up so", out())
        Owners.setUp(asked = TOOL, out = TOOL)
        assertTrue(out())
        assertFalse("and nothing is stopped yet", OwnerStages.Line.STOPPED_TOOL in checkNotNull(Owners.view.value).lines)
        Owners.setUp(asked = NOBODY, out = NOBODY)
        assertFalse("in the tunnel again", out())
        Owners.setUp(asked = TOOL, out = TOOL)
        Owners.ended()
        assertFalse(out())
    }

    /**
     * A search for the tool is let ask within the reserve (the review's major 5): under ADR 0047's profile a process that starts
     * again after the stop remembers no tool, and its port is no port to watch.
     */
    @Test
    fun aSearchFindsAToolAfterTheStop() {
        phone(count = 24_000, Rules(tool = true))
        Owners.setting = Owners.Setting(Rules(tool = true), setOf(dns.address))
        assertEquals(0, cost { assertEquals(NOBODY, owner(says = TOOL)) })
        assertEquals(1, cost { assertEquals(TOOL, owner(says = TOOL, search = true)) })
        phone(count = 30_000, Rules(tool = true))
        assertEquals("not past the reserve", 0, cost { assertEquals(NOBODY, owner(says = TOOL, search = true)) })
    }

    /**
     * The screens say that Android is asked where a new flow is asked about, at each bound: to the first stage's end without a
     * rule that needs it, to the stop with one, and on past it until the engine was told; always on a phone that loses nothing.
     */
    @Test
    fun whetherAndroidIsAskedIsSaidAsItIs() {
        val blocking = Rules(blocking = true)
        for ((count, rules, wanted) in listOf(
            Triple(15_999L, Rules(), true), Triple(16_000L, Rules(), false), Triple(16_000L, blocking, true),
            Triple(23_999L, blocking, true), Triple(24_000L, blocking, false),
        )) {
            phone(count, rules)
            assertEquals("$count, $rules", wanted, Owners.asks)
            assertEquals("$count, $rules", if (wanted) 1 else 0, cost { uid() })
        }
        phone(24_000, blocking)
        Owners.covered = false
        assertTrue("the engine was not told", Owners.asks)
        phone(24_000, Rules(), losing = false)
        assertTrue("a phone that loses nothing", Owners.asks)
    }

    /** What comes with the stop is made ready 1,000 questions before it, blocking's cover too, and [Owners.changed] says when. */
    @Test
    fun whatComesWithTheStopIsReadyBeforeIt() {
        phone(count = 22_998, Rules(tool = true, blocking = true))
        val told = mutableListOf<Boolean>()
        Owners.changed = { told += Owners.near }
        uid()
        assertEquals("the run's first look", listOf(false), told)
        uid()
        assertEquals("at 23,000, by the question that reached it", listOf(false, true), told)
        assertTrue(Owners.near)
        assertEquals(Stage.NEEDED, Owners.stage)
        assertEquals(TOOL, Owners.leaves)
        assertEquals(Unnamed.NOWHERE, Owners.unnamed)
    }

    /** A sound Android 10's own rate and nobody's time: `missed` is in the count, and its line in the view. */
    @Test
    fun whatNobodyCountedIsInTheCount() {
        val day = OwnerStages.DAY_MS
        Owners.forced = true
        val q = OwnerQuestions(Memory(null), clock = { day })
        q.begin(others = true, alwaysOn = false, installedMs = day)
        Owners.started(q)
        assertEquals("a day at the usual rate", Stage.NEEDED, Owners.stage)
        assertTrue(checkNotNull(Owners.view.value).run { unseen && warned })
        assertNotNull("and the user is told at once", Owners.news())
        assertNull("once", Owners.news())
    }

    /**
     * After ADR 0047's wipe nothing is shown or said while the tunnel runs on, nor after it, and the count goes with the run;
     * the stop itself holds until then.
     */
    @Test
    fun nothingIsSaidAfterAWipe() {
        val memory = phone(count = 24_000, Rules(tool = true))
        assertNotNull(Owners.view.value)
        Frozen.hold { MemoryPreferences(emptyMap<String, Any>()) }
        memory.opened = false
        Owners.wiped()
        memory.kept = null
        assertNull(Owners.view.value)
        assertNull(Owners.news())
        assertEquals("nothing is asked still", 0, cost { assertEquals(NOBODY, uid()) })
        Frozen.thaw()
        memory.opened = true
        Owners.ended()
        assertNull("nothing written back", memory.kept)
        assertNull(Owners.view.value)
        assertEquals(Stage.ALL, Owners.stage)
    }

    /** With the tunnel off, no line names a tool or a configuration, which the rules of the last run would. */
    @Test
    fun aStoppedTunnelNamesNothingTheUserChose() {
        phone(count = 24_000, Rules(tool = true, blocking = true))
        assertTrue(OwnerStages.Line.STOPPED_TOOL in checkNotNull(Owners.view.value).lines)
        Owners.ended()
        assertEquals(
            listOf(OwnerStages.Line.WHY_MAYBE, OwnerStages.Line.STOPPED, OwnerStages.Line.CURE),
            checkNotNull(Owners.view.value).lines,
        )
        phone(count = 16_000, Rules(tool = true, blocking = true))
        assertTrue(OwnerStages.Line.THEN_TOOL in checkNotNull(Owners.view.value).lines)
        Owners.ended()
        assertEquals(
            "nor what would change", listOf(OwnerStages.Line.WHY_MAYBE, OwnerStages.Line.TODAY, OwnerStages.Line.CURE),
            checkNotNull(Owners.view.value).lines,
        )
    }

    private companion object {
        const val APP = 10_123
        const val TOOL = 10_200
    }
}
