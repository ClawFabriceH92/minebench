package com.trucdecomptable.minebench

import com.trucdecomptable.minebench.core.OpReturn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpReturnNatureTest {

    private fun inscription(texte: String): String {
        val octets = texte.toByteArray(Charsets.UTF_8)
        val push = if (octets.size <= 75) {
            "%02x".format(octets.size)
        } else {
            "4c%02x".format(octets.size)
        }
        return "6a" + push + octets.joinToString("") { "%02x".format(it) }
    }

    @Test
    fun `un texte utf8 est reconnu comme texte`() {
        val data = OpReturn.parse(inscription("Horodatage cabinet 2026"))!!
        assertEquals("texte", data.nature())
        assertEquals("Horodatage cabinet 2026", data.decodedText())
    }

    @Test
    fun `une empreinte de 32 octets est decrite comme empreinte`() {
        val script = "6a20" + "ab".repeat(32)
        val data = OpReturn.parse(script)!!
        assertNull(data.decodedText())
        assertTrue(data.nature().contains("empreinte"))
    }

    @Test
    fun `un hash160 de 20 octets est reconnu`() {
        val data = OpReturn.parse("6a14" + "cd".repeat(20))!!
        assertTrue(data.nature().contains("hash160"))
    }

    @Test
    fun `un marqueur omni est identifie`() {
        val data = OpReturn.parse(inscription("omni"))!!
        assertEquals("Omni Layer", data.protocole())
    }

    @Test
    fun `un petit marqueur est decrit par sa taille`() {
        val data = OpReturn.parse("6a020102")!!
        assertTrue(data.nature().contains("marqueur court"))
    }
}
