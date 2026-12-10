package com.trucdecomptable.minebench.service

import com.trucdecomptable.minebench.core.Format
import kotlinx.coroutines.flow.MutableStateFlow

data class MiningConfig(
    val host: String = "solo.ckpool.org",
    val port: Int = 3333,
    val worker: String = "",
    val password: String = "x",
    val threads: Int = 2,
    val dutyPercent: Int = 50,
    val maxTempC: Double = 42.0,
    val minBatteryPercent: Int = 20,
    val requireCharging: Boolean = true,
    val kwhPriceEur: Double = 0.21
) {
    /**
     * Validation unique, appelée par l'UI et par le service : l'hôte et le port
     * étaient auparavant acceptés tels quels (hôte vide = boucle de reconnexion,
     * port invalide = 3333 silencieux).
     */
    fun validate(): List<String> = buildList {
        if (host.isBlank()) add("hôte du pool vide")
        if (port !in 1..65535) add("port hors de 1-65535")
        if (worker.isBlank()) add("worker vide (adresse BTC.nom)")
        if (threads < 1) add("nombre de threads inférieur à 1")
        if (dutyPercent !in 1..100) add("charge CPU hors de 1-100 %")
        if (!maxTempC.isFinite() || maxTempC <= 0.0) add("température limite invalide")
        if (minBatteryPercent !in 0..100) add("batterie minimale hors de 0-100 %")
    }
}

/** État partagé entre le service de minage et l'interface. */
object MiningState {

    val running = MutableStateFlow(false)
    val status = MutableStateFlow("arrêté")
    val pool = MutableStateFlow("")
    val difficulty = MutableStateFlow(1.0)
    val jobId = MutableStateFlow("-")
    val hashrate = MutableStateFlow(0.0)
    val sharesAccepted = MutableStateFlow(0)
    val sharesRejected = MutableStateFlow(0)
    val blockFound = MutableStateFlow(false)
    val uptimeMs = MutableStateFlow(0L)
    val batteryTempC = MutableStateFlow<Double?>(null)
    val batteryPercent = MutableStateFlow<Int?>(null)
    val thermalStatus = MutableStateFlow(0)
    val dutyEffective = MutableStateFlow(100)
    val log = MutableStateFlow<List<String>>(emptyList())

    /** Début de session : tous les champs de la session précédente sont effacés. */
    fun reset() {
        status.value = "démarrage"
        pool.value = ""
        difficulty.value = 1.0
        jobId.value = "-"
        hashrate.value = 0.0
        sharesAccepted.value = 0
        sharesRejected.value = 0
        blockFound.value = false
        uptimeMs.value = 0L
        batteryTempC.value = null
        batteryPercent.value = null
        thermalStatus.value = 0
        dutyEffective.value = 100
        log.value = emptyList()
    }

    /** Arrêt : plus de hashrate, de difficulté ni de job affichés comme s'ils étaient live. */
    fun finish(statusLabel: String) {
        running.value = false
        status.value = statusLabel
        pool.value = ""
        difficulty.value = 1.0
        jobId.value = "-"
        hashrate.value = 0.0
    }

    fun addLog(message: String) {
        val line = Format.time(System.currentTimeMillis()) + "  " + message
        log.value = (listOf(line) + log.value).take(80)
    }
}
