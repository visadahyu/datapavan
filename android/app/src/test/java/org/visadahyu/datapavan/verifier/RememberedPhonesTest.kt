package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.audit.SessionMemory
import org.visadahyu.datapavan.safety.LockedFile
import org.visadahyu.datapavan.verifier.RememberedPhones.Remembering
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** What the phone that checks remembers of others (ADR 0071, decisions 6 and 7), what it says beside it, and where it stands. */
class RememberedPhonesTest {
    private val facts = CheckResult.Facts(
        edition = AnswerEdition.BASIC, chip = false, deviceLocked = true, verifiedBoot = 0, bootKey = "aa".repeat(32), bootHash = "bb".repeat(32), osVersion = 160_000,
        osPatchLevel = 202_612, vendorPatchLevel = 202_611, bootPatchLevel = 202_610, model = CheckResult.Model("Google", "Pixel 9 Pro\u00e9"),
        withdrawnKeysOf = LocalDate.of(2026, 12, 30), test = false, tied = CheckResult.Tied.Known,
    )
    private val state = PhoneState(facts)
    private fun key(way: Way = Way.ATTESTS) = LastingKey(way, MadeStatements.hex(MadeCertificates.newKeys().public.encoded), listOf("1", "-7f", "a0"), test = false)
    private val lasting = key()
    private val first = facts.copy(tied = CheckResult.Tied.New(lasting))

    private var today = LocalDate.of(2027, 1, 1)
    private var unlockedCounts = false

    /** A place whose reading and writing can be made to fail. */
    private class Place : PhonesPlace {
        var held: Held = Held.Phones(emptyList())
        var writes = true
        var forgotten = 0
        override fun read() = held
        override fun write(phones: List<RememberedPhone>): Boolean = writes.also { if (it) held = Held.Phones(phones) }
        override fun forget(): Boolean {
            forgotten++
            held = Held.Phones(emptyList())
            return true
        }

        val phones get() = (held as Held.Phones).phones
    }

    private val place = Place()
    private val memory = RememberedPhones({ place }, { today }, { unlockedCounts })
    private val pair = "12345"

    private fun remembered(name: String? = null, facts: CheckResult.Facts = first): RememberedPhone {
        val before = place.phones
        assertEquals(Remembering.DONE, memory.remember(memory.told("%05d".format(before.size), null, facts), Yes.given(), name))
        return place.phones.last()
    }

    @Test
    fun `each change alone is told, and nothing else`() {
        fun told(now: PhoneState, before: PhoneState = state) = Differences.of(before, now)
        fun change(value: Value, how: How) = Differences(listOf(Change(value, how)), emptyList())
        fun newer(vararg values: Value) = Differences(emptyList(), values.toList())
        assertEquals(newer(), told(state))
        val alone = mapOf(
            state.copy(deviceLocked = false) to change(Value.LOCK_STATE, How.OTHER),
            state.copy(verifiedBoot = 1) to change(Value.BOOT_STATE, How.OTHER),
            state.copy(bootKey = "cc".repeat(32)) to change(Value.BOOT_KEY, How.OTHER),
            state.copy(chip = true) to change(Value.CHIP, How.OTHER),
            state.copy(edition = AnswerEdition.ADVANCED) to change(Value.EDITION, How.OTHER),
            state.copy(model = CheckResult.Model("Google", "Pixel 9")) to change(Value.MODEL, How.OTHER),
            state.copy(model = null) to change(Value.MODEL, How.NOT_TOLD),
            state.copy(osVersion = 150_000) to change(Value.ANDROID, How.OLDER),
            state.copy(osPatchLevel = 202_611) to change(Value.SYSTEM_PATCH, How.OLDER),
            state.copy(vendorPatchLevel = 202_610) to change(Value.VENDOR_PATCH, How.OLDER),
            state.copy(bootPatchLevel = 202_609) to change(Value.BOOT_PATCH, How.OLDER),
            state.copy(osVersion = null) to change(Value.ANDROID, How.NOT_TOLD),
            state.copy(osPatchLevel = null) to change(Value.SYSTEM_PATCH, How.NOT_TOLD),
            state.copy(vendorPatchLevel = null) to change(Value.VENDOR_PATCH, How.NOT_TOLD),
            state.copy(bootPatchLevel = null) to change(Value.BOOT_PATCH, How.NOT_TOLD),
            state.copy(bootHash = "dd".repeat(32)) to change(Value.BOOT_HASH, How.OTHER),
            state.copy(bootHash = null) to change(Value.BOOT_HASH, How.NOT_TOLD),
            // What an update brings, and what the hardware says now and did not before.
            state.copy(osVersion = 170_000) to newer(Value.ANDROID),
            state.copy(osPatchLevel = 202_701) to newer(Value.SYSTEM_PATCH),
            state.copy(vendorPatchLevel = 202_612) to newer(Value.VENDOR_PATCH),
            state.copy(bootPatchLevel = 202_611) to newer(Value.BOOT_PATCH),
        )
        for ((now, expected) in alone) assertEquals("$expected", expected, told(now))
        val untold = state.copy(bootHash = null, osVersion = null, osPatchLevel = null, vendorPatchLevel = null, bootPatchLevel = null, model = null)
        assertEquals(newer(Value.MODEL, Value.ANDROID, Value.SYSTEM_PATCH, Value.VENDOR_PATCH, Value.BOOT_PATCH), told(state, untold))
        assertEquals(newer(Value.BOOT_HASH), told(untold.copy(bootHash = "bb"), untold))
        // The digests of the system are told where the version and every patch level stayed, and not where one of them moved, either way.
        for (moved in listOf(state.copy(osVersion = 170_000), state.copy(osPatchLevel = 202_701), state.copy(vendorPatchLevel = 202_612), state.copy(bootPatchLevel = 202_611), state.copy(osPatchLevel = 202_601))) {
            assertEquals(told(moved), told(moved.copy(bootHash = "dd".repeat(32))))
        }
        // All at once: how the system was started stands first.
        val all = told(state.copy(deviceLocked = false, verifiedBoot = 2, bootKey = "", osVersion = 150_000, vendorPatchLevel = 202_701, model = null))
        assertEquals(listOf(Value.LOCK_STATE, Value.BOOT_STATE, Value.BOOT_KEY, Value.MODEL, Value.ANDROID), all.changes.map { it.value })
        assertEquals(listOf(Value.VENDOR_PATCH), all.newer)
    }

    @Test
    fun `a first check has nothing to compare with, and writes nothing down by itself`() {
        assertEquals(Told.First(pair, first, MayRemember.YES), memory.told(pair, null, first))
        val forNow = facts.copy(tied = null)
        assertEquals(Told.First(pair, forNow, MayRemember.NO_LASTING_KEY), memory.told(pair, null, forNow))
        assertEquals(emptyList<RememberedPhone>(), place.phones)
    }

    @Test
    fun `no change is told only of the same key and the same values, and an update is remembered with it`() {
        val phone = remembered("Maryam")
        today = today.plusDays(40)
        assertEquals(Told.NoChange(phone, facts, emptyList(), isWritten = true), memory.told(phone.pair, phone, facts))
        val later = phone.copy(last = today)
        assertEquals(listOf(later), place.phones)
        val updated = facts.copy(osPatchLevel = 202_701, bootHash = "dd".repeat(32))
        assertEquals(Told.NoChange(later, updated, listOf(Value.SYSTEM_PATCH), isWritten = true), memory.told(later.pair, later, updated))
        assertEquals(listOf(later.copy(state = PhoneState(updated))), place.phones)
        // A clock that was set back does not make the last check an earlier one.
        val now = place.phones.single()
        today = today.minusDays(90)
        memory.told(now.pair, now, updated)
        assertEquals(listOf(now), place.phones)
    }

    /** Else a phone that went back to an older system is told at the next check as one that did not change, and nobody was told why. */
    @Test
    fun `an update that could not be written down is told as such`() {
        val phone = remembered()
        val updated = facts.copy(osPatchLevel = 202_701)
        fun told() = memory.told(phone.pair, phone, updated) as Told.NoChange
        place.writes = false
        assertEquals(Told.NoChange(phone, updated, listOf(Value.SYSTEM_PATCH), isWritten = false), told())
        place.writes = true
        for (held in listOf(Held.Closed, Held.Lost, Held.Phones(emptyList()))) {
            place.held = held
            assertFalse("$held", told().isWritten)
            assertEquals(held, place.held)
        }
        place.held = Held.Phones(listOf(phone))
        assertTrue(told().isWritten)
    }

    /** A phone that was without power for long has a day of years ago, and the next result would name that as the day of the check before. */
    @Test
    fun `no first day is before the list that the answer was held against`() {
        today = LocalDate.of(2021, 5, 1)
        val list = requireNotNull(first.withdrawnKeysOf)
        val phone = remembered()
        assertEquals(list to list, phone.first to phone.last)
        assertEquals(Remembering.DONE, memory.remember(memory.told(phone.pair, phone, facts.copy(bootKey = "cc")), Yes.given()))
        assertEquals(list, place.phones.single().first)
        // A list without a day says nothing, and a right clock is believed.
        assertEquals(today, remembered(facts = first.copy(withdrawnKeysOf = null)).first)
        today = list.plusDays(1)
        assertEquals(today, remembered().first)
    }

    @Test
    fun `after a change the old values stay until the user says otherwise`() {
        val phone = remembered("Maryam")
        today = today.plusDays(40)
        val changed = facts.copy(bootKey = "cc".repeat(32), verifiedBoot = 1, osPatchLevel = 202_701)
        val told = memory.told(phone.pair, phone, changed)
        assertEquals(
            Told.Changed(phone, changed, Differences(listOf(Change(Value.BOOT_STATE, How.OTHER), Change(Value.BOOT_KEY, How.OTHER)), listOf(Value.SYSTEM_PATCH)), MayRemember.YES), told,
        )
        assertEquals("not even what is newer", listOf(phone), place.phones)
        assertEquals(Remembering.DONE, memory.remember(told, Yes.given()))
        // Its name and number stay, and its days begin anew: "no change since" is not to reach over this one.
        assertEquals(listOf(phone.copy(state = PhoneState(changed), first = today, last = today)), place.phones)
        // A second tap changes nothing, and no other phone is there for it.
        assertEquals(Remembering.DONE, memory.remember(told, Yes.given()))
        assertEquals(1, place.phones.size)
    }

    /** The field for the name begins with the one that the phone has, so what stands in it at the yes is what the user wants, also nothing. */
    @Test
    fun `with a change remembered the phone has the name that stood in the field`() {
        val phone = remembered("Maryam")
        assertNull(memory.told("99999", null, facts).nameBefore)
        for ((typed, name) in listOf(null to "Maryam", "Maryam" to "Maryam", " Reza" to "Reza", "" to null, "  " to null)) {
            place.write(listOf(phone))
            val told = memory.told(phone.pair, phone, facts.copy(bootKey = "cc".repeat(32), verifiedBoot = 1))
            assertEquals("Maryam", told.nameBefore)
            assertEquals(Remembering.DONE, memory.remember(told, Yes.given(), typed))
            assertEquals("\"$typed\"", name to phone.number, place.phones.single().run { this.name to number })
        }
        assertEquals("Maryam", memory.told(phone.pair, phone, facts.copy(tied = CheckResult.Tied.New(key()))).nameBefore)
    }

    @Test
    fun `a phone that does not answer as the one that is remembered is none of the other results`() {
        val phone = remembered()
        fun told(facts: CheckResult.Facts) = memory.told(phone.pair, phone, facts) as Told.NotRecognised
        val none = Differences(emptyList(), emptyList())
        val forNow = facts.copy(tied = null)
        assertEquals(Told.NotRecognised(phone, Unrecognised.FOR_NOW_ONLY, forNow, none, MayRemember.NO_LASTING_KEY), told(forNow))
        val other = facts.copy(tied = CheckResult.Tied.New(key()))
        assertEquals(Told.NotRecognised(phone, Unrecognised.NEW_KEY, other, none, MayRemember.YES), told(other))
        // Android ends the lasting key as the state changes, so a change mostly comes with a new one: it is told with it.
        val unlocked = told(other.copy(deviceLocked = false, verifiedBoot = 2, bootKey = "00"))
        assertEquals(listOf(Value.LOCK_STATE, Value.BOOT_STATE, Value.BOOT_KEY), unlocked.differences?.changes?.map { it.value })
        assertEquals(MayRemember.NOT_VOUCHED_FOR, unlocked.mayRemember)
        assertEquals(Unrecognised.OTHER_HARDWARE, told(facts.copy(chip = true)).why)
        assertEquals(Unrecognised.OTHER_APP, told(facts.copy(edition = AnswerEdition.PLAY)).why)
        // A new key that is not in the chip any more, and another edition's: why it is not recognised does not say so.
        assertEquals(listOf(Change(Value.CHIP, How.OTHER), Change(Value.EDITION, How.OTHER)), told(other.copy(chip = true, edition = AnswerEdition.PLAY)).differences?.changes)
        val another = memory.told(phone.pair, phone, CheckResult.NotMade(WhyNot.ANOTHER_KEY))
        assertEquals(Told.NotRecognised(phone, Unrecognised.ANOTHER_KEY, null, null, MayRemember.NO_LASTING_KEY), another)
        assertEquals(Remembering.REFUSED, memory.remember(another, Yes.given()))
        assertEquals(listOf(phone), place.phones)
        // The user knows that it is the same phone, which was reset: its new key stands in the old one's place.
        today = today.plusDays(1)
        assertEquals(Remembering.DONE, memory.remember(told(other), Yes.given()))
        assertEquals(listOf(phone.copy(key = (other.tied as CheckResult.Tied.New).key, first = today, last = today)), place.phones)
    }

    /** "Could not be made" is never "no change", and touches nothing that is remembered; nor is it a phone that was not recognised. */
    @Test
    fun `a check that could not be made says nothing of a change`() {
        val phone = remembered()
        today = today.plusDays(1)
        for (why in WhyNot.entries - WhyNot.ANOTHER_KEY) {
            val result = CheckResult.NotMade(why)
            for (before in listOf(phone, null)) {
                val told = memory.told(phone.pair, before, result)
                assertEquals(Told.NotMade(result), told)
                assertEquals(Remembering.REFUSED, memory.remember(told, Yes.given()))
            }
        }
        assertEquals(Told.NotMade(CheckResult.NotMade(WhyNot.ANOTHER_KEY)), memory.told(phone.pair, null, CheckResult.NotMade(WhyNot.ANOTHER_KEY)))
        assertEquals(listOf(phone), place.phones)
    }

    @Test
    fun `nothing is written down without a yes that holds`() {
        val told = memory.told(pair, null, first)
        val yes = Yes.given()
        assertTrue(yes.holds)
        // Everything was forgotten meanwhile.
        memory.forgetAll()
        assertFalse(yes.holds)
        assertEquals(Remembering.REFUSED, memory.remember(told, yes))
        assertEquals(emptyList<RememberedPhone>(), place.phones)
        assertEquals(Remembering.DONE, memory.remember(told, Yes.given()))
        // No change needs none, and gives nothing to say yes to.
        val phone = place.phones.single()
        assertEquals(Remembering.REFUSED, memory.remember(memory.told(pair, phone, facts), Yes.given()))
    }

    /** Its system can say anything, so "no change" would mean nothing. */
    @Test
    fun `a phone whose system nobody vouches for is not remembered`() {
        val phone = remembered()
        for (state in listOf(first.copy(deviceLocked = false), first.copy(deviceLocked = false, verifiedBoot = 2), first.copy(verifiedBoot = 2), first.copy(verifiedBoot = 3))) {
            for (told in listOf(memory.told(pair, null, state), memory.told(phone.pair, phone, state), memory.told(phone.pair, phone, state.copy(tied = CheckResult.Tied.Known)))) {
                assertEquals("$told", Remembering.REFUSED, memory.remember(told, Yes.given()))
            }
            // Only the lab's own phones, and only where the lab says so.
            unlockedCounts = true
            assertEquals(MayRemember.NOT_VOUCHED_FOR, (memory.told(pair, null, state) as Told.First).mayRemember)
            assertEquals(MayRemember.YES, (memory.told(pair, null, state.copy(test = true)) as Told.First).mayRemember)
            unlockedCounts = false
            assertEquals(MayRemember.NOT_VOUCHED_FOR, (memory.told(pair, null, state.copy(test = true)) as Told.First).mayRemember)
        }
        assertEquals(listOf(phone), place.phones)
        // One that is locked with a system of its own is.
        assertEquals(MayRemember.YES, (memory.told(pair, null, first.copy(verifiedBoot = 1)) as Told.First).mayRemember)
    }

    @Test
    fun `a phone has five digits that no other here has, and a number of its own`() {
        val phones = List(3) { remembered(facts = first.copy(tied = CheckResult.Tied.New(key()))) }
        assertEquals(listOf(1, 2, 3), phones.map { it.number })
        assertTrue(memory.forget(phones[1].pair))
        assertEquals(listOf(phones[0], phones[2]), place.phones)
        assertEquals("the lowest that is free", 2, memory.remember(memory.told("77777", null, first), Yes.given()).let { place.phones.last().number })
        // The digits of a question for a phone that is remembered are its own; for another they are none of these.
        assertEquals(phones[2].pair, memory.pairFor(phones[2]))
        // All but one of the pairs there are, so that the one that is left has to come.
        place.held = Held.Phones(List(99_999) { at -> phones[0].copy(pair = "%05d".format(at), number = at + 1) })
        assertEquals("99999", memory.pairFor(null))
        // Nobody knows which are taken while they cannot be read: then no new phone is asked, and one that is known can be.
        for (held in listOf(Held.Closed, Held.Lost)) {
            place.held = held
            assertNull(memory.pairFor(null))
            assertNull(memory.ask(null))
            assertEquals(phones[2].pair, memory.pairFor(phones[2]))
        }
        // And there is an end to them.
        place.held = Held.Phones(List(RememberedPhones.MOST) { at -> phones[0].copy(pair = "%05d".format(at), number = at + 1) })
        assertEquals(Remembering.FULL, memory.remember(memory.told("99999", null, first), Yes.given()))
        assertEquals(Remembering.FAILED, memory.remember(memory.told("00001", null, first.copy(tied = CheckResult.Tied.New(key()))), Yes.given()))
    }

    @Test
    fun `what cannot be read is not written over, and is not none`() {
        val phone = remembered()
        for (held in listOf(Held.Closed, Held.Lost)) {
            place.held = held
            memory.told(phone.pair, phone, facts)
            assertEquals(Remembering.FAILED, memory.remember(Told.First(pair, first, MayRemember.YES), Yes.given()))
            assertFalse(memory.forget(phone.pair))
            assertFalse(memory.rename(phone.pair, "x"))
            assertEquals(held, memory.held())
        }
        // All of it can be forgotten all the same.
        assertTrue(memory.forgetAll())
        assertEquals(emptyList<RememberedPhone>(), place.phones)
        place.writes = false
        assertEquals(Remembering.FAILED, memory.remember(memory.told(pair, null, first), Yes.given()))
    }

    /** Forgotten, or remembered anew, while a check of it was under way: the check's end brings nothing back. */
    @Test
    fun `a phone that was forgotten meanwhile is not written again`() {
        val phone = remembered()
        val changed = memory.told(phone.pair, phone, facts.copy(bootKey = "cc"))
        assertTrue(memory.forget(phone.pair))
        assertEquals("the last of them takes the store with it", 1, place.forgotten)
        memory.told(phone.pair, phone, facts.copy(osPatchLevel = 202_701))
        assertEquals(Remembering.FAILED, memory.remember(changed, Yes.given()))
        assertEquals(emptyList<RememberedPhone>(), place.phones)
    }

    @Test
    fun `a name is one line of bounded length`() {
        val phone = remembered("  Maryam's\nphone\u202e ")
        assertEquals("Maryam's phone", phone.name)
        assertTrue(memory.rename(phone.pair, "\u06af\u0648\u0634\u06cc\u200c\u0645\u0627\u062f\u0631"))
        assertEquals("\u06af\u0648\u0634\u06cc\u200c\u0645\u0627\u062f\u0631", place.phones.single().name)
        assertEquals(RememberedPhones.LONGEST_NAME, RememberedPhones.named("x".repeat(500))?.length)
        assertEquals("x".repeat(39), RememberedPhones.named("x".repeat(39) + "\ud83d\udcf1"))
        for (nothing in listOf("", "  ", "\u2066\u2069", "\u0000\u0007")) assertNull(RememberedPhones.named(nothing))
        assertTrue(memory.rename(phone.pair, " "))
        assertNull(place.phones.single().name)
    }

    /** Decision 7's list, and no more: a check's own day of the withdrawn keys, for one, is not in it, nor any check but the first and the last. */
    @Test
    fun `nothing else is remembered`() {
        fun values(type: Class<*>) = type.declaredFields.filter { !it.isSynthetic && !java.lang.reflect.Modifier.isStatic(it.modifiers) }.map { it.name }.toSet()
        assertEquals(setOf("pair", "number", "name", "key", "state", "first", "last"), values(RememberedPhone::class.java))
        assertEquals(setOf("way", "publicKey", "serials", "test"), values(LastingKey::class.java))
        assertEquals(
            setOf("edition", "chip", "deviceLocked", "verifiedBoot", "bootKey", "bootHash", "osVersion", "osPatchLevel", "vendorPatchLevel", "bootPatchLevel", "model"), values(PhoneState::class.java),
        )
    }

    private fun example(at: Int) = RememberedPhone(
        "%05d".format(at), at + 1, if (at == 0) null else "Name \u06f1", LastingKey(if (at == 0) Way.ATTESTS else Way.SIGNS, lasting.publicKey, listOf("1", "-7f"), test = at == 1),
        if (at == 0) state else PhoneState(AnswerEdition.ADVANCED, true, true, 1, "", null, null, null, null, null, null), today, today.plusDays(9),
    )

    @Test
    fun `what is remembered comes back from its bytes`() {
        for (count in listOf(0, 1, 2, RememberedPhones.MOST)) List(count, ::example).let { assertEquals(it, PhonesRecord.decode(PhonesRecord.encode(it))) }
        val record = PhonesRecord.encode(List(2, ::example))
        for (size in 0 until record.size) assertNull("$size", PhonesRecord.decode(record.copyOf(size)))
        assertNull(PhonesRecord.decode(record + 0))
        assertNull("of a later format", PhonesRecord.decode(record.copyOf().also { it[0] = 2 }))
        // Two phones of one pair or one number, and more than there is room for.
        val one = example(0)
        assertNull(PhonesRecord.decode(PhonesRecord.encode(listOf(one, one.copy(number = 2)))))
        assertNull(PhonesRecord.decode(PhonesRecord.encode(listOf(one, one.copy(pair = "00009")))))
        assertNull(PhonesRecord.decode(PhonesRecord.encode(List(RememberedPhones.MOST + 1, ::example))))
        // Values out of their bounds.
        for (bad in listOf(
            one.copy(pair = "1234"), one.copy(pair = "1234x"), one.copy(number = 0), one.copy(name = ""), one.copy(name = "x".repeat(161)), one.copy(key = one.key.copy(publicKey = "aa")),
            one.copy(key = one.key.copy(serials = emptyList())), one.copy(key = one.key.copy(serials = List(6) { "1" })), one.copy(state = state.copy(verifiedBoot = 4)),
            one.copy(state = state.copy(bootKey = "aa".repeat(65))), one.copy(state = state.copy(osPatchLevel = 202_613)), one.copy(state = state.copy(osVersion = -2)),
            one.copy(state = state.copy(model = CheckResult.Model("", "x"))),
        )) assertNull("$bad", PhonesRecord.decode(PhonesRecord.encode(listOf(bad))))
    }

    /** The bytes that a version of the app which is out wrote have to be read by every later one: this is one phone as format 1 has it. */
    @Test
    fun `the format on the disk is the one that is written down here`() {
        val publicKey = "3059301306072a8648ce3d020106082a8648ce3d03010703420004" + "0102030405060708".repeat(8)
        val phone = RememberedPhone("12345", 3, "N", LastingKey(Way.ATTESTS, publicKey, listOf("1", "ab"), test = false), state.copy(bootHash = null), LocalDate.ofEpochDay(20_000), LocalDate.ofEpochDay(20_001))
        fun number(value: Int) = MadeStatements.hex(ByteBuffer.allocate(4).putInt(value).array())
        fun string(hex: String) = number(hex.length / 2) + hex
        fun words(text: String) = string(MadeStatements.hex(text.toByteArray()))
        val expected = "01" + number(1) + words("12345") + number(3) + words("N") + number(1) + string(publicKey) + words("1 ab") + number(0) +
            number(1) + number(0) + number(1) + number(0) + string("aa".repeat(32)) + number(-1) + number(160_000) + number(202_612) + number(202_611) + number(202_610) +
            words("Google") + words("Pixel 9 Pro\u00e9") + number(20_000) + number(20_001)
        assertEquals(expected, MadeStatements.hex(PhonesRecord.encode(listOf(phone))))
    }

    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    /** A keystore's key, as far as the JVM has one, with what a real keystore does besides: it throws in each call, makes no key at all, or has one that it does not let be used. */
    private inner class MadeSeal : Seal {
        var key: SecretKey? = null
        var fails: Exception? = null
        var opensNothing = false
        var makesNone = false

        /** The key that there is can never be used, as one that Android 12 made on a phone without a screen lock; another can. */
        var unusable: SecretKey? = null
        private fun usable(key: SecretKey) = key.also { if (it === unusable) throw GeneralSecurityException("Required super decryption key is not in memory") }

        override fun seal(plain: ByteArray): ByteArray {
            fails?.let { throw it }
            val key = usable(key ?: if (makesNone) throw ProviderException("no screen lock") else newKey().also { key = it })
            return Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.ENCRYPT_MODE, key)
                iv + doFinal(plain)
            }
        }

        override fun open(sealed: ByteArray): Unsealed {
            fails?.let { throw it }
            if (opensNothing) return Unsealed.Closed
            val key = usable(key ?: return Unsealed.Lost)
            return try {
                Cipher.getInstance("AES/GCM/NoPadding").run {
                    init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12))
                    Unsealed.Plain(doFinal(sealed, 12, sealed.size - 12))
                }
            } catch (_: GeneralSecurityException) {
                Unsealed.Lost
            }
        }

        override fun destroy() {
            fails?.let { throw it }
            key = null
        }
    }

    /** Files as Android's AtomicFile writes them where the disk fails: nothing is thrown, and the file is [left] as it says. */
    private class LoggingIo(val left: (File, ByteArray) -> Unit) : LockedFile.Io by LockedFile.Io.FILES {
        override fun write(file: File, bytes: ByteArray) = left(file, bytes)
    }

    private fun inFolder(use: (File) -> Unit) {
        val folder = Files.createTempDirectory("remembered").toFile()
        try {
            use(File(folder, "remembered-phones"))
        } finally {
            folder.deleteRecursively()
        }
    }

    private fun memoryIn(place: PhonesPlace) = RememberedPhones({ place }, { today })

    /** On Android 12 such a key stays under its name for ever, and no phone could ever be remembered, a screen lock set later or not. */
    @Test
    fun `a key that stands without a file does not stand in the way`() = inFolder { file ->
        val seal = MadeSeal().apply { key = newKey().also { unusable = it } }
        val memory = memoryIn(SealedPhones(file, LockedFile.Io.FILES, seal))
        assertEquals(Remembering.DONE, memory.remember(memory.told(pair, null, first), Yes.given()))
        val phone = (memory.held() as Held.Phones).phones.single()
        // But one that has a file is not given up for a failure, whatever is written.
        val kept = seal.key
        seal.unusable = kept
        assertFalse(memory.rename(pair, "x"))
        assertEquals(Held.Closed, memory.held())
        seal.unusable = null
        assertEquals(Held.Phones(listOf(phone)) to kept, memory.held() to seal.key)
    }

    @Test
    fun `a phone that makes no key remembers nothing, and says so`() = inFolder { file ->
        val memory = memoryIn(SealedPhones(file, LockedFile.Io.FILES, MadeSeal().apply { makesNone = true }))
        assertEquals(Remembering.FAILED, memory.remember(memory.told(pair, null, first), Yes.given()))
        assertEquals(Held.Phones(emptyList()), memory.held())
    }

    @Test
    fun `a writing that failed without a word is not taken for done`() = inFolder { file ->
        val seal = MadeSeal()
        val disk = SealedPhones(file, LockedFile.Io.FILES, seal)
        for (left in listOf<(File, ByteArray) -> Unit>({ _, _ -> }, { to, bytes -> to.writeBytes(bytes.copyOf(bytes.size / 2)) })) {
            val memory = memoryIn(SealedPhones(file, LoggingIo(left), seal))
            assertEquals(Remembering.FAILED, memory.remember(memory.told(pair, null, first), Yes.given()))
            file.delete()
        }
        // Where the new file did not come into the old one's place, an update is told as not remembered, and the old one is as it was.
        assertTrue(disk.write(listOf(example(0))))
        val memory = memoryIn(SealedPhones(file, LoggingIo { _, _ -> }, seal))
        assertFalse((memory.told(example(0).pair, example(0), facts) as Told.NoChange).isWritten)
        assertFalse(memory.rename(example(0).pair, "x"))
        assertEquals(Held.Phones(listOf(example(0))), disk.read())
    }

    /** A day before 1970 or after 2243, by a clock that is far off, would make a record that no version reads: all the phones in it would be lost. */
    @Test
    fun `what could not be read again is not written`() = inFolder { file ->
        val disk = SealedPhones(file, LockedFile.Io.FILES, MadeSeal())
        assertTrue(disk.write(listOf(example(0))))
        for (day in listOf(LocalDate.of(1969, 12, 31), LocalDate.of(2300, 1, 1))) {
            today = day
            val memory = memoryIn(disk)
            assertEquals(Remembering.FAILED, memory.remember(memory.told(pair, null, first.copy(withdrawnKeysOf = null)), Yes.given()))
            assertEquals(1, (disk.read() as Held.Phones).phones.size)
        }
    }

    /** The errors of a keystore, in each form that Android gives them: the last is its service that is gone. */
    private val errors = listOf(GeneralSecurityException("keystore"), ProviderException("keystore"), IOException("keystore"), IllegalStateException("Could not connect to Keystore service"))

    @Test
    fun `the file goes whatever the keystore does, and what stays is told`() = inFolder { file ->
        val seal = MadeSeal()
        val disk = SealedPhones(file, LockedFile.Io.FILES, seal)
        for (error in errors) {
            seal.fails = null
            assertTrue(disk.write(listOf(example(0))))
            seal.fails = error
            assertEquals("$error", Held.Closed, disk.read())
            assertFalse("the key is there still", memoryIn(disk).forgetAll())
            assertFalse("$error", file.exists())
        }
        seal.fails = null
        assertTrue(memoryIn(disk).forgetAll())
        assertNull(seal.key)
    }

    /** The result is there, and the question is used up: a keystore that fails as it is written down must not cost it. */
    @Test
    fun `a check without a change is told where the keystore fails after it`() = inFolder { file ->
        val seal = MadeSeal()
        val disk = SealedPhones(file, LockedFile.Io.FILES, seal)
        val phone = example(0)
        assertTrue(disk.write(listOf(phone)))
        for (error in errors) {
            seal.fails = error
            assertEquals(Told.NoChange(phone, facts, emptyList(), isWritten = false), memoryIn(disk).told(phone.pair, phone, facts))
        }
    }

    /** Android 12 to 14 refuse such a key without a screen lock, delete it with the screen lock, and do not let it be used after an unlocking by a face. */
    @Test
    fun `the key is made for an unlocked phone alone, but not on Android 12 to 14`() {
        assertEquals(listOf(29, 30, 35, 36, 37), (29..37).filter(KeystoreSeal::needsUnlocked))
    }

    @Test
    fun `on the disk it is one sealed file, there only while something is remembered`() {
        val folder = Files.createTempDirectory("remembered").toFile()
        try {
            val file = File(folder, "remembered-phones")
            val seal = MadeSeal()
            val sealed = SealedPhones(file, LockedFile.Io.FILES, seal)
            assertEquals(Held.Phones(emptyList()), sealed.read())
            val memory = RememberedPhones({ sealed }, { today })
            assertEquals(Remembering.DONE, memory.remember(memory.told(pair, null, first), Yes.given(), "Maryam"))
            val phone = (memory.held() as Held.Phones).phones.single()
            assertEquals("Maryam" to pair, phone.name to phone.pair)
            val bytes = file.readBytes()
            for (secret in listOf("Maryam", pair, "Pixel", "1 -7f")) assertFalse(secret, String(bytes, Charsets.ISO_8859_1).contains(secret))
            // A change to a byte of it, and a key that is gone, are told as lost and never as nothing remembered.
            file.writeBytes(bytes.copyOf().also { it[bytes.size / 2] = (it[bytes.size / 2] + 1).toByte() })
            assertEquals(Held.Lost, sealed.read())
            // So is what opens and is no record of this format, as one that a later version wrote.
            file.writeBytes(seal.seal(byteArrayOf(2, 0, 0, 0, 0)))
            assertEquals(Held.Lost, sealed.read())
            file.writeBytes(bytes)
            // A keystore that fails for now: nothing is read and nothing written, and all is there when it works again.
            for (error in errors) {
                seal.fails = error
                assertEquals(Held.Closed, sealed.read())
                assertFalse(sealed.write(listOf(phone)))
                seal.fails = null
                assertEquals(Held.Phones(listOf(phone)), sealed.read())
            }
            seal.opensNothing = true
            assertFalse("sealed by a key that does not open it again", sealed.write(emptyList()))
            seal.opensNothing = false
            assertArrayEquals(bytes, file.readBytes())
            val kept = seal.key
            seal.key = null
            assertEquals(Held.Lost, sealed.read())
            seal.key = kept
            // With the last phone goes the file, and the key that could open a copy of it.
            assertTrue(memory.forget(pair))
            assertFalse(file.exists())
            assertNull(seal.key)
            assertEquals(Held.Phones(emptyList()), sealed.read())
        } finally {
            folder.deleteRecursively()
        }
    }

    /** ADR 0047, decision 3: under the setting nothing goes to the disk, and the screen's going off takes it from the memory, a yes from before with it. */
    @Test
    fun `under the setting that keeps nothing it is in memory until the screen turns off`() {
        val memory = RememberedPhones({ SessionPhones }, { today })
        assertEquals(Remembering.DONE, memory.remember(memory.told(pair, null, first), Yes.given()))
        val phone = (memory.held() as Held.Phones).phones.single()
        assertEquals(Told.NoChange(phone, facts, emptyList(), isWritten = true), memory.told(pair, phone, facts))
        val told = memory.told("54321", null, first)
        val yes = Yes.given()
        SessionMemory.clear()
        assertEquals(Held.Phones(emptyList()), memory.held())
        assertEquals(Remembering.REFUSED, memory.remember(told, yes))
        memory.told(pair, phone, facts)
        assertEquals(Held.Phones(emptyList()), memory.held())
    }

    /** What the setting and a wipe call: both stores, whatever becomes of the first. */
    @Test
    fun `all that is kept of a check goes at once`() {
        remembered()
        val yes = Yes.given()
        var keys = 0
        SecondPhoneKept.forget(place) { keys++ }
        assertEquals(emptyList<RememberedPhone>() to 1, place.phones to keys)
        assertFalse(yes.holds)
        val stubborn = object : PhonesPlace by place {
            override fun forget(): Boolean = throw IllegalStateException("keystore")
        }
        SecondPhoneKept.forget(stubborn) { keys++ }
        assertEquals(2, keys)
    }
}
