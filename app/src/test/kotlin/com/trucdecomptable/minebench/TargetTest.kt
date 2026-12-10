package com.trucdecomptable.minebench

import com.trucdecomptable.minebench.core.Block
import com.trucdecomptable.minebench.core.Hex
import com.trucdecomptable.minebench.core.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

class TargetTest {

    @Test
    fun compact_diff1_correspond_a_la_cible_de_reference() {
        assertEquals(Hex.encode(Target.DIFF1.bytes), Hex.encode(Target.fromCompact(0x1d00ffffL).bytes))
    }

    @Test
    fun difficulte_du_bloc_966856_est_coherente() {
        // nbits du bloc 966856 = 386020702 (0x1702355e)
        val target = Target.fromCompact(386020702L)
        val ratio = BigDecimal(Target.DIFF1.toBigInteger())
            .divide(BigDecimal(target.toBigInteger()), MathContext(10))
        val difficulty = ratio.toDouble()
        assertEquals(1.274507897158431e14, difficulty, 1e12)
    }

    @Test
    fun le_hash_du_bloc_966856_atteint_sa_cible() {
        val target = Target.fromCompact(386020702L)
        val hashInternal = Hex.reverse(Hex.decode("00000000000000000001c94c809c87c7d4306ee93db7c6c56bd04ce57fe13b5e"))
        assertTrue(target.meets(hashInternal))
    }

    @Test
    fun un_hash_trop_grand_ne_passe_pas() {
        val target = Target.fromCompact(386020702L)
        assertFalse(target.meets(ByteArray(32) { 0xff.toByte() }))
        assertTrue(target.meets(ByteArray(32)))
    }

    @Test
    fun difficulte_1_correspond_a_la_cible_de_reference() {
        assertEquals(
            Hex.encode(Target.DIFF1.bytes),
            Hex.encode(Target.fromDifficulty(1.0).bytes)
        )
    }

    @Test
    fun une_difficulte_superieure_a_9_2_millions_ne_sature_pas() {
        // Avant correctif, `difficulty * 1e12` dépassait Long.MAX_VALUE et la cible
        // restait figée à celle de 9,223e6 (shares d/9,2e6 fois trop dures).
        val target = Target.fromDifficulty(1.0e9)
        val ratio = BigDecimal(Target.DIFF1.toBigInteger())
            .divide(BigDecimal(target.toBigInteger()), MathContext(10))
            .toDouble()
        assertEquals("la cible doit valoir diff1 / 1e9", 1.0e9, ratio, 1.0e6)
    }

    @Test
    fun la_cible_decroit_quand_la_difficulte_augmente() {
        assertTrue(Target.fromDifficulty(2.0).toBigInteger() < Target.fromDifficulty(1.0).toBigInteger())
        assertTrue(Target.fromDifficulty(1.0e12).toBigInteger() < Target.fromDifficulty(1.0e9).toBigInteger())
    }

    @Test(expected = IllegalArgumentException::class)
    fun une_difficulte_nulle_est_refusee() {
        Target.fromDifficulty(0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun une_difficulte_negative_est_refusee() {
        Target.fromDifficulty(-1.0)
    }
}
