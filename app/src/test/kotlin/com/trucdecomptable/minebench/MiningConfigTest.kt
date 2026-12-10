package com.trucdecomptable.minebench

import com.trucdecomptable.minebench.service.MiningConfig
import org.junit.Assert.assertTrue
import org.junit.Test

/** Non-régression 2.14 : hôte et port doivent être validés comme le worker. */
class MiningConfigTest {

    private val valid = MiningConfig(worker = "bc1qexemple.nom")

    @Test
    fun une_configuration_valide_ne_produit_aucune_erreur() {
        assertTrue(valid.validate().isEmpty())
    }

    @Test
    fun un_hote_vide_est_refuse() {
        assertTrue(valid.copy(host = "  ").validate().any { it.contains("hôte") })
    }

    @Test
    fun un_port_hors_bornes_est_refuse() {
        assertTrue(valid.copy(port = 0).validate().any { it.contains("port") })
        assertTrue(valid.copy(port = 99_999).validate().any { it.contains("port") })
    }

    @Test
    fun un_worker_vide_est_refuse() {
        assertTrue(valid.copy(worker = "").validate().any { it.contains("worker") })
    }

    @Test
    fun une_charge_nulle_est_refusee() {
        assertTrue(valid.copy(dutyPercent = 0).validate().any { it.contains("charge") })
    }
}
