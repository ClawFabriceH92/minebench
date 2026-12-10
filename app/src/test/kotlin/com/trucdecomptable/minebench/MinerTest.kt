package com.trucdecomptable.minebench

import com.trucdecomptable.minebench.core.Block
import com.trucdecomptable.minebench.core.HashEngine
import com.trucdecomptable.minebench.core.HashLoop
import com.trucdecomptable.minebench.core.Miner
import com.trucdecomptable.minebench.core.MiningWork
import com.trucdecomptable.minebench.core.NonceSpace
import com.trucdecomptable.minebench.core.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Non-régression 2.3 de la revue : HashLoop suit le job courant pour l'en-tête, mais la
 * lambda onHash étiquetait les shares avec l'ancien travail. Toute share produite après
 * un changement de job doit porter le nouveau jobId.
 */
class MinerTest {

    private fun header(): ByteArray =
        Block.header(0x20000000L, ByteArray(32), ByteArray(32), 0L, 0x1d00ffffL, 0L)

    /** Cible impossible à atteindre : aucune share n'est un bloc. */
    private val neverBlock = Target(ByteArray(32))

    /** Cible triviale : tous les hashes sont des shares. */
    private val alwaysShare = Target(ByteArray(32) { 0xff.toByte() })

    private fun work(jobId: String): MiningWork =
        MiningWork(jobId, header(), alwaysShare, neverBlock, "00000001", "68c5a1b4")

    @Test
    fun une_share_ne_porte_jamais_un_job_perime() {
        val miner = Miner(HashEngine.MD, threads = 1, dutyPercent = 100)
        val oldJobAfterSwitch = AtomicInteger()
        val newJobShares = AtomicInteger()
        val graceUntil = AtomicLong(Long.MAX_VALUE)
        val other = AtomicInteger()

        miner.updateWork(work("A"))
        miner.start(
            onShare = { share ->
                when (share.jobId) {
                    "A" -> if (System.nanoTime() > graceUntil.get()) oldJobAfterSwitch.incrementAndGet()
                    "B" -> newJobShares.incrementAndGet()
                    else -> other.incrementAndGet()
                }
            },
            onBlock = { }
        )
        Thread.sleep(150)
        miner.updateWork(work("B"))
        // Marge de 20 ms pour la share déjà en cours de calcul au moment du changement.
        graceUntil.set(System.nanoTime() + 20_000_000L)
        Thread.sleep(300)
        miner.stop()

        assertEquals("shares étiquetées avec l'ancien job après changement", 0, oldJobAfterSwitch.get())
        assertEquals("jobId inconnu", 0, other.get())
        assertTrue("le nouveau job doit produire des shares", newJobShares.get() > 0)
    }

    @Test
    fun duty_nul_ne_divise_pas_par_zero() {
        val loop = HashLoop(HashEngine.MD) { 0 }
        val counter = AtomicLong(0)
        val space = NonceSpace()
        val h = header()
        var hashes = 0
        val finished = loop.run(200, counter, space, { h }) { _, _ -> hashes++ }
        assertTrue(finished)
        assertTrue("la boucle doit avoir tourné malgré duty = 0", counter.get() > 0)
        assertEquals(counter.get(), hashes.toLong())
    }

    @Test
    fun un_travail_remplace_interrompt_la_tranche() {
        val loop = HashLoop(HashEngine.MD) { 100 }
        val counter = AtomicLong(0)
        val space = NonceSpace()
        // Le premier appel fournit l'en-tête, le suivant annonce un travail remplacé.
        var calls = 0
        val finished = loop.run(5_000, counter, space, {
            calls++
            if (calls <= 1) header() else null
        })
        assertTrue("la tranche doit être interrompue, pas boucler 5 s", !finished)
    }
}
