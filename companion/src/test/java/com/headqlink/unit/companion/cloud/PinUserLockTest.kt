package com.headqlink.unit.companion.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.GeneralSecurityException

/** The saved vehicle PIN only opens after the user unlocked the phone; older PINs move to that key (#134). */
class PinUserLockTest {

    @get:Rule val tmp = TemporaryFolder()

    /** Reversible "encryption" for tests. */
    private open class PlainBox : CarCloudStore.Box {
        override fun seal(plain: ByteArray): ByteArray = byteArrayOf(7) + plain.map { (it.toInt() xor 0x5A).toByte() }
        override fun open(sealed: ByteArray): ByteArray = sealed.drop(1).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        override fun destroy() {}
    }

    /** Like the Keystore key bound to the user: refuses unless the phone was unlocked. */
    private class UserBox : PlainBox() {
        var unlocked = false
        var invalidated = false
        private fun check() {
            if (invalidated) throw GeneralSecurityException("KeyPermanentlyInvalidated")
            if (!unlocked) throw CarCloudStore.PinLockedException()
        }
        override fun seal(plain: ByteArray): ByteArray { check(); return super.seal(plain) }
        override fun open(sealed: ByteArray): ByteArray { check(); return super.open(sealed) }
        /** Like deleting the Keystore entry: the next use creates a fresh, valid key. */
        override fun destroy() { invalidated = false }
    }

    private fun locked(block: () -> Unit) {
        try {
            block()
            fail("should ask to unlock the phone")
        } catch (e: CarCloudStore.PinLockedException) {
            // expected
        }
    }

    @Test fun savingAndUsingThePinNeedTheUser() {
        val dir = tmp.newFolder("carcloud")
        val user = UserBox()
        val st = CarCloudStore(dir, null, PlainBox(), user)
        assertTrue(st.savingPinNeedsUser())
        locked { st.savePin("1234") }
        assertFalse(st.hasPin())
        user.unlocked = true
        st.savePin("1234")
        assertTrue(File(dir, "pin_auth.bin").isFile)
        assertFalse(File(dir, "pin.bin").isFile)
        user.unlocked = false
        assertTrue(st.hasPin())
        assertTrue(st.pinNeedsUser())
        locked { st.pin() }
        user.unlocked = true
        assertEquals("1234", st.pin())
    }

    @Test fun anOlderPinMovesToTheUserKeyOnlyAfterUnlocking() {
        val dir = tmp.newFolder("carcloud")
        val box = PlainBox()
        CarCloudStore(dir, null, box, null).savePin("987654")
        assertTrue(File(dir, "pin.bin").isFile)
        val user = UserBox()
        val st = CarCloudStore(dir, null, box, user)
        assertTrue(st.hasPin())
        assertTrue(st.pinNeedsUser())
        locked { st.pin() }
        assertTrue("still there until unlocked", File(dir, "pin.bin").isFile)
        user.unlocked = true
        assertEquals("987654", st.pin())
        assertFalse(File(dir, "pin.bin").isFile)
        assertTrue(File(dir, "pin_auth.bin").isFile)
        user.unlocked = false
        locked { st.pin() }
    }

    @Test fun phonesWithoutScreenLockKeepWorkingAsBefore() {
        val dir = tmp.newFolder("carcloud")
        val st = CarCloudStore(dir, null, PlainBox(), null)
        assertFalse(st.savingPinNeedsUser())
        st.savePin("2468")
        assertFalse(st.pinNeedsUser())
        assertEquals("2468", st.pin())
    }

    @Test fun aPinThatCanNoLongerBeOpenedIsDropped() {
        val dir = tmp.newFolder("carcloud")
        val user = UserBox().apply { unlocked = true }
        val st = CarCloudStore(dir, null, PlainBox(), user)
        st.savePin("1357")
        user.invalidated = true
        assertNull(st.pin())
        assertFalse(st.hasPin())
    }

    /** #142: after the fingerprints changed, the dead key used to make every later save fail. */
    @Test fun aDeadKeyIsReplacedWhenSavingAgain() {
        val dir = tmp.newFolder("carcloud")
        val user = UserBox().apply { unlocked = true }
        val st = CarCloudStore(dir, null, PlainBox(), user)
        st.savePin("1357")
        user.invalidated = true
        st.savePin("2468")
        assertEquals("2468", st.pin())
    }

    @Test fun aDroppedPinCanBeSavedAgain() {
        val dir = tmp.newFolder("carcloud")
        val user = UserBox().apply { unlocked = true }
        val st = CarCloudStore(dir, null, PlainBox(), user)
        st.savePin("1357")
        user.invalidated = true
        assertNull(st.pin())
        st.savePin("9753")
        assertEquals("9753", st.pin())
    }

    @Test fun savingAfterAKeyChangeStillNeedsTheUser() {
        val dir = tmp.newFolder("carcloud")
        val user = UserBox().apply { unlocked = false; invalidated = true }
        val st = CarCloudStore(dir, null, PlainBox(), user)
        locked { st.savePin("1234") }
        assertFalse(st.hasPin())
    }

    @Test fun deletingRemovesBothFiles() {
        val dir = tmp.newFolder("carcloud")
        val box = PlainBox()
        CarCloudStore(dir, null, box, null).savePin("1111")
        val user = UserBox().apply { unlocked = true }
        val st = CarCloudStore(dir, null, box, user)
        st.savePin("2222")
        CarCloudStore(dir, null, box, null).savePin("3333")
        st.deletePin()
        assertFalse(st.hasPin())
    }

    /** A phone whose fingerprint-bound key never works (Honor Magic V5, Android 17, #142/#146). */
    @Test fun aPhoneWithoutAWorkingFingerprintKeySavesThePinLikeBefore() {
        val dir = tmp.newFolder("carcloud")
        val user = UserBox().apply { invalidated = true }
        val box = PlainBox()
        val st = CarCloudStore(dir, null, box, user)
        assertTrue(st.savingPinNeedsUser())
        assertFalse(st.pinUserLockOff())
        st.savePinWithoutUserLock("4321")
        assertTrue(st.pinUserLockOff())
        assertTrue(File(dir, "pin.bin").isFile)
        assertFalse(File(dir, "pin_auth.bin").isFile)
        // From now on nothing asks for the fingerprint on this phone, and the PIN opens straight away.
        assertFalse(st.savingPinNeedsUser())
        assertFalse(st.pinNeedsUser())
        assertEquals("4321", st.pin())
        assertTrue("not moved to the fingerprint key", File(dir, "pin.bin").isFile)
        // A new store on the same phone remembers it.
        val again = CarCloudStore(dir, null, box, UserBox())
        assertFalse(again.savingPinNeedsUser())
        again.savePin("5555")
        assertEquals("5555", again.pin())
        assertFalse(File(dir, "pin_auth.bin").isFile)
    }

    @Test fun phonesWithoutAScreenLockAreNeverMarked() {
        val dir = tmp.newFolder("carcloud")
        val st = CarCloudStore(dir, null, PlainBox(), null)
        st.savePin("1111")
        assertFalse(st.pinUserLockOff())
        assertEquals("1111", st.pin())
    }
}
