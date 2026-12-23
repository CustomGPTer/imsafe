// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.jj.imsafe.capture.PlateFinder
import uk.jj.imsafe.data.MessageValues
import uk.jj.imsafe.data.MessageWording
import uk.jj.imsafe.data.OutgoingSms
import uk.jj.imsafe.data.PhoneNumbers
import uk.jj.imsafe.data.PinStore
import uk.jj.imsafe.data.Replies
import uk.jj.imsafe.data.ReplyMeaning
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.SmsState
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.sms.SmsSender
import java.util.Calendar

class TemplatesTest {
    private fun at(h: Int, m: Int): Long = Calendar.getInstance().apply {
        set(2026, 10, 21, h, m, 0)
    }.timeInMillis

    @Test fun photoWithLocationAndDrive() {
        val v = MessageValues(
            name = "Jon", time = at(22, 41), latitude = 53.471234, longitude = -2.293456,
            accuracyMetres = 8.4f, battery = 41, photoWillFollow = true,
        )
        assertEquals(
            "ImSafe: Jon sent you their location at 22:41. Location: https://maps.google.com/?q=53.47123,-2.29346 " +
                "(accurate to about 8 m). Battery 41%. A photo link will follow.",
            Templates.render(MessageWording().photo, v),
        )
    }

    @Test fun taxiWithoutPlateOrDriveHasNoGaps() {
        val v = MessageValues(name = "Jon", time = at(9, 5), latitude = 51.5, longitude = -0.12, accuracyMetres = 250f)
        val out = Templates.render(MessageWording().taxi, v)
        assertEquals(
            "ImSafe: Jon is getting into a taxi at 09:05. Location: https://maps.google.com/?q=51.50000,-0.12000 (rough, within about 250 m).",
            out,
        )
        assertFalse(out.contains("  "))
        assertFalse(out.contains("{"))
    }

    @Test fun taxiWithPlate() {
        val v = MessageValues(name = "Jon", time = at(9, 5), latitude = 51.5, longitude = -0.12, accuracyMetres = 5f, plate = "AB12 CDE", battery = 90)
        assertTrue(Templates.render(MessageWording().taxi, v).contains("taxi at 09:05. Plate: AB12 CDE. Location:"))
    }

    @Test fun missingLocationSaysItWillFollow() {
        val out = Templates.render(MessageWording().photo, MessageValues(name = "Jon", time = at(1, 2)))
        assertTrue(out.contains("Location not found yet. If it's found, it will follow in another text."))
    }

    @Test fun oldFixSaysSo() {
        val v = MessageValues(name = "J", time = at(1, 2), latitude = 1.0, longitude = 2.0, accuracyMetres = 10f, fixAgeMillis = 5 * 60_000L)
        assertTrue(Templates.locationPhrase(v).contains("from 5 min earlier"))
    }

    @Test fun inviteUsesBothNames() {
        val out = Templates.render(MessageWording().invite, MessageValues(name = "Jon", contactFirstName = "Sam", time = 0))
        assertTrue(out.startsWith("Hi Sam, Jon has added you"))
        assertTrue(out.contains("reply YES to accept"))
    }

    @Test fun blankNameStillReads() {
        val out = Templates.render("{name} at {time}", MessageValues(name = " ", time = at(10, 0)))
        assertEquals("Your contact at 10:00", out)
    }

    @Test fun unknownTokensAreReported() {
        assertEquals(listOf("nmae"), Templates.unknownTokens("Hi {nmae} {time}"))
        assertTrue(Templates.unknownTokens(MessageWording().invite).isEmpty())
        assertTrue(Templates.unknownTokens(MessageWording().photo).isEmpty())
        assertTrue(Templates.unknownTokens(MessageWording().taxi).isEmpty())
        assertTrue(Templates.unknownTokens(MessageWording().photoLink).isEmpty())
        assertTrue(Templates.unknownTokens(Templates.LOCATION_FOLLOW_UP).isEmpty())
    }

    @Test fun standardMessagesFitInTwoTexts() {
        // 160 characters per single text; two joined texts carry 306.
        val v = MessageValues(
            name = "Alexandra", time = at(22, 41), latitude = -33.865143, longitude = 151.209900,
            accuracyMetres = 1200f, fixAgeMillis = 15 * 60_000L, battery = 100, plate = "AB12 CDE", photoWillFollow = true,
        )
        assertTrue(Templates.render(MessageWording().taxi, v).length <= 306)
        assertTrue(Templates.render(MessageWording().photo, v).length <= 306)
    }
}

class PhoneNumbersTest {
    @Test fun ukMobileForms() {
        assertEquals("+447911123456", PhoneNumbers.normalise("07911 123456"))
        assertEquals("+447911123456", PhoneNumbers.normalise("+44 7911 123456"))
        assertEquals("+447911123456", PhoneNumbers.normalise("0044 7911-123-456"))
        assertEquals("+447911123456", PhoneNumbers.normalise("(07911) 123 456"))
    }

    @Test fun rejectsRubbish() {
        assertNull(PhoneNumbers.normalise(""))
        assertNull(PhoneNumbers.normalise("12345"))
        assertNull(PhoneNumbers.normalise("hello"))
        assertNull(PhoneNumbers.normalise("07700"))
    }

    @Test fun sameLineDifferentWriting() {
        assertTrue(PhoneNumbers.same("07911123456", "+447911123456"))
        assertFalse(PhoneNumbers.same("07911123456", "07911123457"))
    }

    @Test fun landlineSpotted() {
        assertTrue(PhoneNumbers.looksLikeLandline("+441612345678"))
        assertFalse(PhoneNumbers.looksLikeLandline("+447911123456"))
    }

    @Test fun displaysNationally() {
        assertEquals("07911 123456", PhoneNumbers.display("+447911123456"))
    }
}

class RepliesTest {
    @Test fun yesForms() {
        listOf("YES", "yes", "Yes!", " y ", "Yes please", "Yes, that's fine", "Yep x", "yeah of course", "Accept", "I accept").forEach {
            assertEquals(it, ReplyMeaning.YES, Replies.meaning(it))
        }
    }

    @Test fun noForms() {
        listOf("NO", "no thanks", "Nope", "STOP", "n").forEach { assertEquals(it, ReplyMeaning.NO, Replies.meaning(it)) }
    }

    @Test fun otherTextsIgnored() {
        listOf(
            "", "Running late, see you soon", "Why did you add me?", "not sure",
            "yes I'll be there at 8 but can you bring the charger and the keys too",
        ).forEach { assertEquals(it, ReplyMeaning.OTHER, Replies.meaning(it)) }
    }
}

class PlateFinderTest {
    @Test fun currentStyle() {
        assertEquals("AB12 CDE", PlateFinder.find(listOf("AB12 CDE")))
        assertEquals("AB12 CDE", PlateFinder.find(listOf("ab12cde")))
        assertEquals("AB12 CDE", PlateFinder.find(listOf("TAXI", "AB12 CDE", "0161 123 4567")))
        assertEquals("AB12 CDE", PlateFinder.find(listOf("TAXI AB12 CDE 0161")))
    }

    @Test fun commonMisreads() {
        assertEquals("AB12 CDE", PlateFinder.find(listOf("AB1Z CDE")))
        assertEquals("MA70 OXR", PlateFinder.find(listOf("MA7O OXR")))
    }

    @Test fun olderStyles() {
        assertEquals("A123 BCD", PlateFinder.find(listOf("A123 BCD")))
        assertEquals("ABC 123D", PlateFinder.find(listOf("ABC 123D")))
    }

    @Test fun nothingThere() {
        assertNull(PlateFinder.find(listOf("HACKNEY CARRIAGE", "LICENSED")))
        assertNull(PlateFinder.find(emptyList()))
    }
}

class RetryRulesTest {
    private fun msg(state: SmsState, attempts: Int, createdAgo: Long, updatedAgo: Long, now: Long) = OutgoingSms(
        id = "x", contactName = "Sam", number = "+447911123456", body = "b", kind = SmsKind.PHOTO,
        state = state, attempts = attempts, createdAt = now - createdAgo, updatedAt = now - updatedAgo,
    )

    @Test fun retriesFailedAndStuck() {
        val now = 10_000_000_000L
        val due = SmsSender.dueForRetry(
            listOf(
                msg(SmsState.FAILED, 1, 60_000, 60_000, now),
                msg(SmsState.SENDING, 1, 600_000, 400_000, now),
                msg(SmsState.SENDING, 1, 60_000, 30_000, now),
                msg(SmsState.SENT, 1, 60_000, 60_000, now),
                msg(SmsState.FAILED, SmsSender.MAX_ATTEMPTS, 60_000, 60_000, now),
                msg(SmsState.FAILED, 1, SmsSender.GIVE_UP_AFTER_MS + 1, 60_000, now),
                msg(SmsState.NO_PERMISSION, 0, 60_000, 60_000, now),
            ),
            now,
        )
        assertEquals(2, due.size)
    }

    @Test fun pendingTracking() {
        val now = 10_000_000_000L
        assertTrue(SmsSender.stillPending(listOf(msg(SmsState.SENDING, 1, 1000, 1000, now)), now))
        assertFalse(SmsSender.stillPending(listOf(msg(SmsState.DELIVERED, 1, 1000, 1000, now)), now))
    }
}

class PinTest {
    @Test fun hashingIsStable() {
        val salt = ByteArray(16) { it.toByte() }
        val a = PinStore.derive("1234", salt, 1000)
        val b = PinStore.derive("1234", salt, 1000)
        val c = PinStore.derive("1235", salt, 1000)
        assertTrue(a.contentEquals(b))
        assertFalse(a.contentEquals(c))
    }

    @Test fun validPins() {
        assertTrue(PinStore.isValid("1234"))
        assertTrue(PinStore.isValid("12345678"))
        assertFalse(PinStore.isValid("123"))
        assertFalse(PinStore.isValid("123456789"))
        assertFalse(PinStore.isValid("12a4"))
    }
}
