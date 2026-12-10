package com.trucdecomptable.minebench.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.trucdecomptable.minebench.MainActivity
import com.trucdecomptable.minebench.R
import com.trucdecomptable.minebench.android.AndroidSensors
import com.trucdecomptable.minebench.core.Format
import com.trucdecomptable.minebench.core.HashEngine
import com.trucdecomptable.minebench.core.Miner
import com.trucdecomptable.minebench.core.MiningWork
import com.trucdecomptable.minebench.net.StratumErrors
import com.trucdecomptable.minebench.core.ShareFound
import com.trucdecomptable.minebench.core.ThermalStatus
import com.trucdecomptable.minebench.net.JobBuilder
import com.trucdecomptable.minebench.net.StratumClient
import com.trucdecomptable.minebench.net.StratumJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Service de minage : client Stratum + moteur de hachage + garde-fous
 * (température batterie, statut thermique, niveau de charge).
 */
class MiningService : Service() {

    companion object {
        const val ACTION_START = "com.trucdecomptable.minebench.action.START"
        const val ACTION_STOP = "com.trucdecomptable.minebench.action.STOP"
        private const val CHANNEL_ID = "minage"
        private const val NOTIFICATION_ID = 4210

        /**
         * Configuration remise au service sans passer par les extras d'Intent : le mot de
         * passe du pool n'apparaît plus dans `dumpsys activity intents`.
         */
        @Volatile private var pendingConfig: MiningConfig? = null

        fun start(context: Context, config: MiningConfig) {
            pendingConfig = config
            val intent = Intent(context, MiningService::class.java).apply { action = ACTION_START }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            // stopService fonctionne même si le service n'existe plus ; startService lève
            // une exception depuis Android 8 (avalée par l'ancien runCatching), et le
            // bouton « Arrêter » ne faisait alors rien.
            context.stopService(Intent(context, MiningService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var session: Job? = null
    private var client: StratumClient? = null
    private var miner: Miner? = null
    private var sensors: AndroidSensors? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var config = MiningConfig()
    private var extranonce1 = ""
    private var extranonce2Size = 4
    private var shareDifficulty = 1.0
    private var startedAt = 0L

    /** Dernier job reçu : sert à reconstruire le travail (vardiff, épuisement du nonce). */
    private var lastJob: StratumJob? = null
    private var extranonce2Counter = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSession("arrêt demandé")
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val cfg = pendingConfig
                if (cfg == null) {
                    MiningState.addLog("Refusé : configuration absente (service relancé par le système)")
                    MiningState.status.value = "configuration absente"
                    stopSelf()
                    return START_NOT_STICKY
                }
                // Un START pendant une session ne doit pas changer les seuils de garde-fous
                // d'une session déjà lancée avec d'autres valeurs.
                if (MiningState.running.value || session?.isActive == true) {
                    MiningState.addLog("Démarrage ignoré : une session est déjà en cours")
                    return START_STICKY
                }
                config = cfg
                startForeground(NOTIFICATION_ID, buildNotification("démarrage…"))
                startSession()
            }
            else -> {
                // Redémarrage système sans Intent : aucune configuration à reprendre.
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    private fun startSession() {
        if (session?.isActive == true) return
        val errors = config.validate()
        if (errors.isNotEmpty()) {
            errors.forEach { MiningState.addLog("Refusé : $it") }
            MiningState.status.value = "configuration invalide : ${errors.first()}"
            MiningState.running.value = false
            NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        MiningState.reset()
        MiningState.running.value = true
        MiningState.pool.value = "${config.host}:${config.port}"
        MiningState.dutyEffective.value = config.dutyPercent
        startedAt = System.currentTimeMillis()
        sensors = AndroidSensors(this)
        lastJob = null
        extranonce2Counter = 0

        if (config.requireCharging && sensors?.isCharging() == false) {
            MiningState.addLog("Refusé : l'appareil n'est pas en charge")
            MiningState.status.value = "non branché"
            MiningState.running.value = false
            NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "minebench:mining")
            .also { it.acquire(6 * 60 * 60 * 1000L) }

        val m = Miner(HashEngine.MD, config.threads, config.dutyPercent)
        m.setWorkRefresher { nextWork() }
        miner = m
        m.start(
            onShare = { share ->
                MiningState.addLog("share trouvée nonce=${String.format("%08x", share.nonce)}")
                client?.submit(share.jobId, share.xn2Hex, share.ntimeHex, share.nonce)
            },
            onBlock = { share: ShareFound ->
                MiningState.blockFound.value = true
                MiningState.addLog("BLOC TROUVÉ ! hash=${share.hashDisplay}")
                client?.submit(share.jobId, share.xn2Hex, share.ntimeHex, share.nonce)
            }
        )

        val c = StratumClient(
            host = config.host,
            port = config.port,
            worker = config.worker,
            password = config.password,
            listener = object : StratumClient.Listener {
                override fun onState(state: String) {
                    MiningState.status.value = state
                    MiningState.addLog(state)
                }

                override fun onExtranonce(extranonce1Hex: String, extranonce2SizeBytes: Int) {
                    extranonce1 = extranonce1Hex
                    extranonce2Size = extranonce2SizeBytes
                    MiningState.addLog("extranonce1=$extranonce1Hex (xn2 sur $extranonce2SizeBytes octets)")
                }

                override fun onJob(job: StratumJob) {
                    lastJob = job
                    extranonce2Counter = 0
                    MiningState.jobId.value = job.jobId
                    buildWork(job, xn2Hex())?.let { miner?.updateWork(it) }
                }

                override fun onDifficulty(difficulty: Double) {
                    if (!difficulty.isFinite() || difficulty <= 0.0) {
                        MiningState.addLog("difficulté invalide ignorée : $difficulty")
                        return
                    }
                    shareDifficulty = difficulty
                    MiningState.difficulty.value = difficulty
                    MiningState.addLog("difficulté pool = $difficulty")
                    // Le pool peut changer la difficulté sans renvoyer de job (vardiff) :
                    // sans reconstruction, les shares étaient testées contre l'ancienne cible.
                    lastJob?.let { job -> buildWork(job, xn2Hex())?.let { miner?.updateWork(it) } }
                }

                override fun onShareResult(accepted: Boolean, error: String?) {
                    if (accepted) {
                        MiningState.sharesAccepted.value += 1
                        MiningState.addLog("share ACCEPTÉE")
                    } else {
                        MiningState.sharesRejected.value += 1
                        MiningState.addLog(
                            "share REFUSÉE : " +
                                (StratumErrors.lisible(error) ?: "raison non précisée par le pool"),
                        )
                    }
                }

                override fun onLog(line: String) {
                    MiningState.addLog(line)
                }
            }
        )
        client = c
        c.start()

        session = scope.launch {
            var lastHashes = 0L
            while (isActive && MiningState.running.value) {
                delay(1000)
                val hashes = m.hashes()
                MiningState.hashrate.value = (hashes - lastHashes).toDouble()
                lastHashes = hashes
                MiningState.uptimeMs.value = System.currentTimeMillis() - startedAt
                // applyGuards peut arrêter la session : ne pas reposter la notification
                // « minage en cours » derrière un arrêt thermique ou batterie.
                if (!applyGuards(m)) return@launch
                updateNotification()
            }
        }
    }

    /** Extranonce2 courant, sur la largeur annoncée par le pool. */
    private fun xn2Hex(): String {
        val width = extranonce2Size * 2
        return java.lang.Long.toHexString(extranonce2Counter).padStart(width, '0').takeLast(width)
    }

    private fun buildWork(job: StratumJob, xn2: String): MiningWork? =
        runCatching { JobBuilder.build(job, extranonce1, xn2, shareDifficulty) }
            .onFailure { MiningState.addLog("job invalide: ${it.message}") }
            .getOrNull()

    /**
     * Travail suivant quand les 2^32 nonces du travail courant sont épuisés : même job,
     * extranonce2 incrémenté. Sans cela le mineur refaisait indéfiniment le même espace.
     */
    private fun nextWork(): MiningWork? {
        val job = lastJob ?: return null
        val max = (1L shl (8 * extranonce2Size.coerceIn(1, 8))) - 1
        if (extranonce2Counter >= max) {
            MiningState.addLog("extranonce2 épuisé : attente d'un nouveau job")
            return null
        }
        extranonce2Counter += 1
        return buildWork(job, xn2Hex())
    }

    /**
     * Garde-fous : température, statut thermique, batterie.
     * @return false si la session a été arrêtée.
     */
    private fun applyGuards(m: Miner): Boolean {
        val s = sensors ?: return true
        val temp = s.batteryTempC()
        val thermal = s.thermalStatus()
        val battery = s.batteryPercent()
        MiningState.batteryTempC.value = temp
        MiningState.batteryPercent.value = battery
        MiningState.thermalStatus.value = thermal

        if (temp != null && temp >= config.maxTempC + 3.0) {
            MiningState.addLog("ARRÊT : batterie à ${Format.temp(temp)} (limite ${Format.temp(config.maxTempC)})")
            stopSession("arrêt thermique")
            return false
        }
        if (thermal >= 3) {
            MiningState.addLog("ARRÊT : statut thermique ${ThermalStatus.label(thermal)}")
            stopSession("arrêt thermique système")
            return false
        }
        if (battery != null && battery <= config.minBatteryPercent) {
            MiningState.addLog("ARRÊT : batterie à $battery %")
            stopSession("batterie faible")
            return false
        }
        if (config.requireCharging && !s.isCharging()) {
            MiningState.addLog("ARRÊT : appareil débranché")
            stopSession("débranché")
            return false
        }
        val target = when {
            thermal == 2 || (temp != null && temp >= config.maxTempC) -> maxOf(10, MiningState.dutyEffective.value / 2)
            else -> config.dutyPercent
        }
        if (target != MiningState.dutyEffective.value) {
            MiningState.dutyEffective.value = target
            m.setDuty(target)
            MiningState.addLog("charge réduite à $target % (temp ${Format.temp(temp)})")
        }
        return true
    }

    private fun stopSession(reason: String) {
        session?.cancel()
        session = null
        client?.stop()
        client = null
        miner?.stop()
        miner = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        lastJob = null
        // État final cohérent : plus de hashrate ni de job de la session terminée.
        MiningState.finish(reason)
        MiningState.addLog("session terminée: $reason")
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        session?.cancel()
        session = null
        client?.stop()
        client = null
        miner?.stop()
        miner = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        lastJob = null
        // Le système peut tuer le service sans passer par stopSession : sans cet état final,
        // l'UI restait bloquée sur « en cours » avec « Démarrer » désactivé.
        if (MiningState.running.value) {
            MiningState.finish("service arrêté")
            MiningState.addLog("session terminée: service arrêté par le système")
        }
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
                    .apply { description = getString(R.string.notif_channel_desc) }
            )
        }
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, MiningService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("MineBench : minage en cours")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "Arrêter", stop)
            .build()
    }

    private fun updateNotification() {
        // Ceinture et bretelles : ne jamais reposter une notification « en cours » après arrêt.
        if (!MiningState.running.value) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val text = "hashrate ${Format.hashrate(MiningState.hashrate.value)} · " +
            "shares ${MiningState.sharesAccepted.value}/${MiningState.sharesRejected.value} · " +
            "charge ${MiningState.dutyEffective.value} % · ${Format.temp(MiningState.batteryTempC.value)}"
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }
}
