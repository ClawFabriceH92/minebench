package com.trucdecomptable.minebench

import com.trucdecomptable.minebench.core.NonceSpace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/**
 * Non-régression 2.1 / 2.2 de la revue : l'espace de nonce 32 bits doit être parcouru
 * en entier avant de boucler, et deux threads ne doivent jamais calculer le même nonce.
 */
class NonceSpaceTest {

    @Test
    fun les_lots_sont_contigus_et_couvrent_les_2_puissance_32_nonces() {
        val space = NonceSpace()
        var expected = 0L
        var slices = 0
        while (true) {
            val slice = space.allocate(1024) ?: break
            assertEquals("les lots doivent être contigus", expected, slice.start)
            assertTrue("taille de lot invalide", slice.count in 1..1024)
            expected += slice.count
            slices++
        }
        assertEquals(NonceSpace.SPACE, expected)
        assertEquals((NonceSpace.SPACE / 1024).toInt(), slices)
        assertTrue(space.isExhausted())
        assertNull("un espace épuisé ne doit plus rien allouer", space.allocate(1))
    }

    @Test
    fun reset_remet_le_compteur_a_zero() {
        val space = NonceSpace()
        space.allocate(64)
        space.reset()
        val slice = space.allocate(64)
        assertEquals(0L, slice?.start)
    }

    @Test
    fun des_threads_concurrents_ne_reservent_jamais_le_meme_nonce() {
        val space = NonceSpace()
        val slices = Collections.synchronizedList(mutableListOf<NonceSpace.Slice>())
        val threads = (0 until 4).map {
            Thread {
                repeat(2_000) {
                    space.allocate(256)?.let { slice -> slices.add(slice) }
                }
            }.apply { start() }
        }
        threads.forEach { it.join() }

        val sorted = slices.sortedBy { it.start }
        assertEquals("aucun lot perdu", 4 * 2_000, sorted.size)
        for (i in 1 until sorted.size) {
            val previous = sorted[i - 1]
            assertTrue(
                "chevauchement entre ${previous.start} et ${sorted[i].start}",
                previous.start + previous.count <= sorted[i].start
            )
        }
    }
}
