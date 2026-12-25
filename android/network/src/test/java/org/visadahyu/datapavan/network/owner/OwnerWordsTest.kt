package org.visadahyu.datapavan.network.owner

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.owner.OwnerStages.Line

/** The words of Android 10's restart (ADR 0066), held to ADR 0025's list and to what each line says. */
class OwnerWordsTest {
    private val strings = Regex("<string name=\"(owners_[a-z_]+)\">(.*?)</string>")
        .findAll(listOf("strings.xml", "strings_untranslated.xml").map { File("src/main/res/values/$it") }.filter(File::isFile).joinToString("\n") { it.readText() })
        .associate { it.groupValues[1] to it.groupValues[2].replace("\\'", "'").replace("\\\"", "\"") }

    private fun said(line: Line) = strings.getValue("owners_${line.name.lowercase()}")

    @Test
    fun everyLineHasWordsOfItsOwn() {
        assertEquals("each its own string", Line.entries.size, Line.entries.map(OwnerWords::of).toSet().size)
        for (line in Line.entries) assertTrue("$line", said(line).isNotBlank())
        assertEquals("the lines, the title and the channel", Line.entries.size + 2, strings.size)
    }

    /** No word that judges; and no sentence that reads as if the questions stopped once the phone was restarted (the review). */
    @Test
    fun theWordsAreFacts() {
        val judging = listOf(
            "suspicious", "unusual", "abnormal", "excessive", "leak", "malicious", "threat", "risk", "normal", "expected", "safe",
            "dangerous", "bad", "harmful", "broken", "faulty",
        )
        for ((name, text) in strings) for (word in judging) {
            assertTrue("$name: $word", !Regex("\\b$word", RegexOption.IGNORE_CASE).containsMatchIn(text))
        }
        for (line in listOf(Line.BY, Line.TODAY)) assertTrue("$line", "If it isn't restarted" in said(line))
        assertTrue("each quotes Android's own label", OwnerWords.QUOTING.all { "\"%1\$s\"" in said(it) })
        assertEquals(setOf(Line.BY) + OwnerWords.QUOTING, Line.entries.filter { "%1" in said(it) }.toSet())
    }

    /**
     * The words the maintainer accepted on 2026-12-23: the restart first, which every such phone can have, then a newer
     * Android, and no word that a system update brings the repair: Google's own releases of Android 10 alone have it, not the
     * line of the monthly security updates (ADR 0066).
     */
    @Test
    fun theWordsPromiseNoRepairByASystemUpdate() {
        assertEquals("This phone needs a restart, or a newer Android", strings.getValue("owners_title"))
        assertEquals(
            "Google repaired an error in Android 10 in March 2020, but many phones may never get that repair. " +
                "Android 11 and later have it: if this phone's settings offer a newer Android, take it.",
            said(Line.CURE),
        )
        for (line in listOf(Line.WHY, Line.WHY_MAYBE)) assertTrue("the first line tells of the restart: $line", "the phone restarts" in said(line))
        for ((name, text) in strings) assertTrue("$name: $text", "system update" !in text.lowercase())
    }

    /**
     * What the notification may say names nothing the user chose (the review's major 7), and what the screens say of a tool
     * says of UDP and of the apps left out what is so (its minor).
     */
    @Test
    fun theNotificationsWordsNameNoToolAndTheScreensSayAllThatChanges() {
        val every = OwnerStages.Stage.entries.flatMap { stage ->
            listOf(OwnerStages.Rules(tool = true), OwnerStages.Rules(tunnel = true), OwnerStages.Rules(tool = true, lockdown = true)).flatMap {
                OwnerStages.notice(OwnerStages.lines(sure = true, stage, warned = true, leftMs = 0, it, unseen = true))
            }
        }.toSet()
        for (line in every) for (word in listOf("tool", "wireguard", "configuration", "tracker")) {
            assertTrue("$line: $word", word !in said(line).lowercase())
        }
        for (line in listOf(Line.THEN_TOOL, Line.STOPPED_TOOL, Line.THEN_TUNNEL, Line.STOPPED_TUNNEL, Line.THEN_NOWHERE, Line.STOPPED_NOWHERE)) {
            assertTrue("$line", "Apps you left out of Datapavan's VPN still go directly." in said(line))
        }
        for (line in listOf(Line.THEN_NO_UDP, Line.STOPPED_NO_UDP)) assertTrue("$line", "UDP" in said(line) && "calls" in said(line))
    }
}
