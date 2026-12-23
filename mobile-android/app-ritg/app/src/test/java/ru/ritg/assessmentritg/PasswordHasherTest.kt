package ru.ritg.assessmentritg

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ritg.assessmentritg.data.auth.PasswordHasher

class PasswordHasherTest {

    private val hasher = PasswordHasher(iterations = 1_000)

    @Test
    fun `hash does not contain the password and verifies`() {
        val password = "Vt#Admin2026"
        val hash = hasher.hash(password)

        assertFalse(hash.contains(password))
        assertTrue(hash.startsWith("pbkdf2_sha256\$1000\$"))
        assertTrue(hasher.verify(password, hash))
    }

    @Test
    fun `wrong password is rejected`() {
        val hash = hasher.hash("Vt#Admin2026")

        assertFalse(hasher.verify("Vt#Admin2027", hash))
        assertFalse(hasher.verify("", hash))
    }

    @Test
    fun `same password gets different salts`() {
        val first = hasher.hash("password123")
        val second = hasher.hash("password123")

        assertNotEquals(first, second)
        assertTrue(hasher.verify("password123", first))
        assertTrue(hasher.verify("password123", second))
    }

    @Test
    fun `broken hash is rejected instead of throwing`() {
        assertFalse(hasher.verify("password123", ""))
        assertFalse(hasher.verify("password123", "plain-text-password"))
        assertFalse(hasher.verify("password123", "pbkdf2_sha256\$not-a-number\$aa\$bb"))
        assertFalse(hasher.verify("password123", "pbkdf2_sha256\$1000\$zz\$bb"))
    }

    @Test
    fun `weak parameters are marked for rehash`() {
        val fresh = hasher.hash("password123")
        assertFalse(hasher.needsRehash(fresh))

        assertTrue(hasher.needsRehash("pbkdf2_sha256\$500\$aa\$bb"))
        assertTrue(hasher.needsRehash("pbkdf2_sha1\$1000\$aa\$bb"))
        assertTrue(hasher.needsRehash("plain-text"))
    }
}
