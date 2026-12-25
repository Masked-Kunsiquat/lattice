package com.lattice.core.data.backup.lock

import com.lattice.core.data.backup.BackupFormatException
import com.lattice.core.data.backup.BackupProblem
import java.io.ByteArrayOutputStream
import kage.Age
import kage.crypto.scrypt.ScryptRecipient
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal const val PASSWORD = "correct horse battery staple"
internal const val CODE = "7K3M-9QXT-2VBH-WN5R-C8JD-P4GF"

/** Easy to guess, so the tests are quick. */
internal val quickLock = BackupLock(workFactor = 4)

internal fun BackupLock.open(locks: BackupLocks, secret: String) = open(locks.password, locks.recoveryCode, secret)

internal fun BackupLock.keyFor(locks: BackupLocks, secret: String) = assertIs<Unlocking.Opened>(open(locks, secret)).key

class BackupLockTest {
    private val locks = quickLock.make(PASSWORD, CODE)

    @Test fun thePasswordAndTheCodeEachOpenTheSameKey() {
        assertEquals(locks.publicHalf, quickLock.keyFor(locks, PASSWORD).publicHalf)
        assertEquals(locks.publicHalf, quickLock.keyFor(locks, CODE).publicHalf)
    }

    @Test fun theCodeOpensHoweverItIsTyped() {
        for (typed in listOf(CODE.lowercase(), CODE.replace("-", ""), " 7k3m 9qxt 2vbh wn5r c8jd p4gf ")) {
            assertIs<Unlocking.Opened>(quickLock.open(locks, typed), typed)
        }
        assertEquals("0011-0011-0011-0011-0011-0011", BackupLock.recoveryCodeOf("OoIl-0O1L-ooii-OOLL-00il-oO1i"))
    }

    @Test fun nothingElseOpensIt() {
        val near = listOf(
            "", " ", "correct horse battery stapl", "$PASSWORD ", PASSWORD.uppercase(), "Correct horse battery staple",
            CODE.dropLast(1), CODE.dropLast(1) + "G", "8" + CODE.drop(1), "$CODE-$CODE", CODE.reversed(),
        )
        for (secret in near) assertIs<Unlocking.Wrong>(quickLock.open(locks, secret), "\"$secret\" opened it")
    }

    /** A password that could be a code is still a password. */
    @Test fun aPasswordShapedLikeACodeOpens() {
        val shaped = CODE.reversed()
        assertIs<Unlocking.Opened>(quickLock.open(quickLock.make(shaped, CODE), shaped))
    }

    /** Keyboards send "é" as one letter or as two. */
    @Test fun anAccentedPasswordOpensHoweverItIsSent() {
        val made = quickLock.make("caf\u00e9 au lait long", CODE)
        assertIs<Unlocking.Opened>(quickLock.open(made, "cafe\u0301 au lait long"))
    }

    @Test fun aNewPasswordKeepsTheKeyAndTheCode() {
        val changed = quickLock.changePassword(locks, quickLock.keyFor(locks, CODE), "another long password")
        assertEquals(locks.publicHalf, changed.publicHalf)
        assertContentEquals(locks.recoveryCode, changed.recoveryCode)
        assertEquals(locks.publicHalf, quickLock.keyFor(changed, "another long password").publicHalf)
        assertIs<Unlocking.Wrong>(quickLock.open(changed, PASSWORD))
        // What was locked before keeps the password it had.
        assertIs<Unlocking.Opened>(quickLock.open(locks, PASSWORD))
    }

    @Test fun anotherKeysLocksAreNotChanged() {
        val other = quickLock.keyFor(quickLock.make(PASSWORD, CODE), PASSWORD)
        assertFailsWith<IllegalArgumentException> { quickLock.changePassword(locks, other, "another long password") }
    }

    /** Nothing may repeat: not the key, not the salt, not the code. */
    @Test fun everythingRandomIsNewEachTime() {
        val many = List(40) { quickLock.make(PASSWORD, CODE) }
        assertEquals(40, many.map { it.publicHalf }.toSet().size)
        assertEquals(40, many.map { saltOf(it.password) }.toSet().size)
        assertTrue(many.none { saltOf(it.password) == saltOf(it.recoveryCode) })
        assertEquals(2_000, List(2_000) { BackupLock.newRecoveryCode() }.toSet().size)
    }

    private fun saltOf(locked: ByteArray) = locked.decodeToString().lineSequence().first { it.startsWith("-> scrypt") }.split(' ')[2]

    @Test fun aRecoveryCodeIsSixGroupsOfFourAndUsesEveryLetter() {
        val codes = List(2_000) { BackupLock.newRecoveryCode() }
        assertTrue(codes.all { Regex("[0-9A-HJKMNP-TV-Z]{4}(-[0-9A-HJKMNP-TV-Z]{4}){5}").matches(it) })
        assertTrue(codes.all { BackupLock.recoveryCodeOf(it) == it })
        val counts = codes.joinToString("").filter { it != '-' }.groupingBy { it }.eachCount()
        assertEquals(32, counts.size)
        // 48,000 letters, 1,500 of each expected: far outside this and the choice is not even.
        assertTrue(counts.values.all { it in 1_250..1_750 }, counts.toString())
    }

    @Test fun whatIsNotACodeIsNotTakenForOne() {
        for (typed in listOf(
            "",
            PASSWORD,
            CODE.dropLast(1),
            CODE + "0",
            CODE.replace('7', 'U'),
            "é" + CODE.drop(1),
        )) {
            assertNull(BackupLock.recoveryCodeOf(typed), typed)
        }
    }

    /** A made-up file could ask for so much memory that the app dies. */
    @Test fun aLockAskingForTooMuchWorkIsRefusedAtOnce() {
        for (factor in listOf(18, 20, 24)) {
            val header = locks.password.decodeToString().substringBefore("\n---").replace(Regex("(-> scrypt \\S+) 4"), "$1 $factor")
            val greedy = header.toByteArray() + locks.password.copyOfRange(header.length - (factor.toString().length - 1), locks.password.size)
            assertEquals(BackupProblem.DAMAGED_ZIP, assertFailsWith<BackupFormatException> { quickLock.open(greedy, greedy, PASSWORD) }.problem)
        }
    }

    /** A damaged lock must not be called a wrong password: people would doubt one that is right (CodeRabbit on #217). */
    @Test fun aMisshapenLockIsDamagedNotWrong() {
        val text = locks.password.toString(Charsets.ISO_8859_1)
        val salt = saltOf(locks.password)
        val broken = mapOf(
            "a short salt" to text.replace(salt, "AA"),
            "a long salt" to text.replace(salt, salt + "AAAA"),
            "no salt" to text.replace("$salt ", ""),
            "a letter in the work" to text.replace("$salt 4", "$salt x"),
            "a short body" to text.replace(Regex("(-> scrypt [^\n]+\n[^\n]{20})[^\n]+"), "$1"),
            "another kind of lock" to text.replace("-> scrypt", "-> scrypz"),
            "nothing" to "",
        )
        for ((what, lock) in broken) {
            assertNotEquals(text, lock, what)
            val given = runCatching { quickLock.open(lock.toByteArray(Charsets.ISO_8859_1), locks.recoveryCode, PASSWORD) }
            assertIs<BackupFormatException>(given.exceptionOrNull(), "$what gave $given")
        }
    }

    @Test fun aCodeThatCouldNeverBeTypedBackIsNotLockedWith() {
        for (code in listOf("", CODE.lowercase(), CODE.replace("-", ""), PASSWORD)) assertFailsWith<IllegalArgumentException> { quickLock.make(PASSWORD, code) }
    }

    @Test fun aLockHoldingSomethingElseIsDamaged() {
        val out = ByteArrayOutputStream()
        Age.encryptStream(listOf(ScryptRecipient(PASSWORD.toByteArray(), 4)), out).use { it.write("not a key".toByteArray()) }
        assertFailsWith<BackupFormatException> { quickLock.open(out.toByteArray(), locks.recoveryCode, PASSWORD) }
    }

    @Test fun aPublicHalfIsKnownFromATornOne() {
        assertTrue(BackupLock.isPublicHalf(locks.publicHalf))
        for (torn in listOf(
            "",
            "age1pq1",
            locks.publicHalf.dropLast(1),
            locks.publicHalf.replaceRange(
                40,
                41,
                if (locks.publicHalf[40] ==
                    'q'
                ) {
                    "p"
                } else {
                    "q"
                },
            ),
        )) {
            assertFalse(BackupLock.isPublicHalf(torn))
        }
    }

    @Test fun theKeyNeverPrintsItself() = assertEquals("BackupKey", quickLock.keyFor(locks, PASSWORD).toString())

    /** The real cost, once: what a phone's file asks for. */
    @Test fun theRealLockIsMadeWithTheRealCost() {
        val real = BackupLock().make(PASSWORD, CODE)
        assertTrue(real.password.decodeToString().contains(Regex("-> scrypt \\S+ 17\n")))
        assertEquals(real.publicHalf, BackupLock().keyFor(real, CODE).publicHalf)
        assertNotEquals(locks.publicHalf, real.publicHalf)
    }
}
