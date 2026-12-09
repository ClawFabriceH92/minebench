package com.trucdecomptable.minebench

import com.trucdecomptable.minebench.net.StratumErrors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StratumErrorsTest {

    @Test
    fun `traduit le code 23 en clair`() {
        val lisible = StratumErrors.lisible("[23, \"Low difficulty share\", null]")
        assertTrue(lisible!!.contains("difficulté trop basse"))
        assertTrue(lisible.contains("Low difficulty share"))
    }

    @Test
    fun `traduit le code 21 en job perime`() {
        val lisible = StratumErrors.lisible("[21, \"Job not found\", null]")
        assertTrue(lisible!!.contains("job périmé"))
    }

    @Test
    fun `ignore le message generique Other Unknown`() {
        val lisible = StratumErrors.lisible("[20, \"Other/Unknown\", null]")
        assertEquals("erreur inconnue du pool", lisible)
    }

    @Test
    fun `garde un code inconnu lisible`() {
        val lisible = StratumErrors.lisible("[99, \"Boom\", null]")
        assertTrue(lisible!!.contains("code 99"))
        assertTrue(lisible.contains("Boom"))
    }

    @Test
    fun `renvoie null quand il n y a pas d erreur`() {
        assertNull(StratumErrors.lisible(null))
        assertNull(StratumErrors.lisible("null"))
        assertNull(StratumErrors.lisible(""))
    }
}
