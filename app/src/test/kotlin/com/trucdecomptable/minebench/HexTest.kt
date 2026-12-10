package com.trucdecomptable.minebench

import com.trucdecomptable.minebench.core.Hex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Non-régression 3.3 : `Hex.decode` ne contrôlait que la parité et décodait un caractère
 * invalide en 0xFF, produisant un en-tête faux sans message.
 */
class HexTest {

    @Test
    fun decode_accepte_majuscules_et_minuscules() {
        assertArrayEquals(byteArrayOf(0x00, 0x1f, 0xab.toByte(), 0xff.toByte()), Hex.decode("001fAbFf"))
        assertArrayEquals(Hex.decode("001fabff"), Hex.decode("001FABFF"))
    }

    @Test
    fun decode_refuse_un_caractere_non_hexadecimal() {
        val e = try {
            Hex.decode("00zz")
            null
        } catch (ex: IllegalArgumentException) {
            ex
        }
        assertEquals("caractère hex invalide 'z' à la position 2", e?.message)
    }

    @Test(expected = IllegalArgumentException::class)
    fun decode_refuse_une_longueur_impaire() {
        Hex.decode("abc")
    }

    @Test(expected = IllegalArgumentException::class)
    fun decode_refuse_un_espace_interne() {
        Hex.decode("00 11")
    }
}
