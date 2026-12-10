package com.trucdecomptable.minebench.core

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport

/** Moteur de hachage comparé dans le benchmark. */
enum class HashEngine(val label: String) {
    MD("MessageDigest (natif)"),
    PURE("Kotlin pur (JIT)")
}

data class PalierSpec(
    val engine: HashEngine,
    val threads: Int,
    val dutyPercent: Int,
    val seconds: Int
)

data class PalierMeasure(
    val spec: PalierSpec,
    val hashes: Long,
    val elapsedMs: Long,
    val hashrate: Double,
    val tempStartC: Double?,
    val tempEndC: Double?,
    val thermalStart: Int,
    val thermalEnd: Int
)

/**
 * Espace de nonce 32 bits partagé par tous les threads d'un même travail.
 *
 * Chaque thread réserve un lot contigu : deux threads ne calculent jamais le même nonce.
 * Un pas de 1 par thread (ancien code) faisait recalculer à chaque thread les nonces des
 * autres, et une base `iteration * 0x08000000` rebouclait sur 2^32 toutes les 16 s.
 * Quand l'espace est épuisé ([isExhausted]), l'appelant doit changer d'extranonce2.
 */
class NonceSpace {

    class Slice(val start: Long, val count: Int)

    private val cursor = AtomicLong(0L)

    @Volatile private var exhausted = false

    /** Réserve [count] nonces contigus ; null quand les 2^32 valeurs ont été parcourues. */
    fun allocate(count: Int): Slice? {
        require(count > 0) { "count doit être > 0" }
        if (exhausted) return null
        val start = cursor.getAndAdd(count.toLong())
        if (start >= SPACE) {
            exhausted = true
            return null
        }
        val n = minOf(count.toLong(), SPACE - start).toInt()
        if (start + n >= SPACE) exhausted = true
        return Slice(start, n)
    }

    fun isExhausted(): Boolean = exhausted

    fun reset() {
        cursor.set(0L)
        exhausted = false
    }

    companion object {
        const val SPACE = 0x1_0000_0000L
    }
}

/**
 * Boucle de hachage partagée : découpe le travail en petits lots puis dort
 * le temps nécessaire pour respecter le duty cycle demandé (limitation CPU).
 */
class HashLoop(
    private val engine: HashEngine,
    private val dutyProvider: () -> Int
) {
    private val chunk = 1024

    /**
     * @return false si la tranche a été interrompue : travail remplacé
     *         ([headerProvider] renvoie null) ou espace de nonce épuisé.
     */
    fun run(
        durationMs: Long,
        counter: AtomicLong,
        nonceSpace: NonceSpace,
        headerProvider: () -> ByteArray?,
        onHash: ((nonce: Long, hash: ByteArray) -> Unit)? = null
    ): Boolean {
        val md = if (engine == HashEngine.MD) Sha256Md() else null
        val pure = if (engine == HashEngine.PURE) Sha256Pure() else null
        val out = ByteArray(32)
        val deadline = System.nanoTime() + durationMs * 1_000_000L
        var header = headerProvider() ?: return false
        var step = 0L
        while (System.nanoTime() < deadline) {
            val t0 = System.nanoTime()
            var produced = 0
            while (produced < chunk) {
                val slice = nonceSpace.allocate(chunk - produced) ?: return false
                for (k in 0 until slice.count) {
                    val nonce = (slice.start + k) and 0xffffffffL
                    Hex.writeUInt32LE(header, 76, nonce)
                    if (md != null) md.doubleHash(header, 0, Block.HEADER_SIZE, out)
                    else pure!!.doubleHash(header, 0, Block.HEADER_SIZE, out)
                    onHash?.invoke(nonce, out)
                }
                counter.addAndGet(slice.count.toLong())
                produced += slice.count
            }
            step += chunk
            // Un duty nul ferait une division par zéro et tuerait le thread en silence.
            val duty = dutyProvider().coerceIn(1, 100)
            if (duty < 100) {
                val workNs = System.nanoTime() - t0
                val sleepNs = workNs * (100 - duty) / duty
                if (sleepNs > 0) LockSupport.parkNanos(sleepNs)
            }
            if (step >= 8192) {
                // headerProvider renvoie null quand un nouveau travail remplace celui-ci :
                // on interrompt la tranche au lieu de continuer sur l'ancien en-tête.
                val next = headerProvider() ?: return false
                if (next !== header) header = next
                step = 0
            }
        }
        return true
    }
}

/** Exécute un palier de benchmark et mesure débit + températures. */
class BenchmarkRunner(private val sensors: Sensors) {

    fun run(spec: PalierSpec, onTick: (elapsedMs: Long) -> Unit = {}): PalierMeasure {
        val counter = AtomicLong(0)
        val nonceSpace = NonceSpace()
        val durationMs = spec.seconds * 1000L
        val loop = HashLoop(spec.engine) { spec.dutyPercent }
        val placeholder = Block.header(0x20000000L, ByteArray(32), ByteArray(32), 0L, 0x1d00ffffL, 0L)
        val headerRef = AtomicReference(placeholder)
        val tempStart = sensors.batteryTempC()
        val thermalStart = sensors.thermalStatus()
        val started = System.nanoTime()
        val threads = (0 until spec.threads).map { idx ->
            Thread { loop.run(durationMs, counter, nonceSpace, headerProvider = { headerRef.get() }) }
                .apply { name = "bench-$idx"; start() }
        }
        val watcher = Thread {
            var stopped = false
            while (!stopped && threads.any { it.isAlive }) {
                try {
                    onTick((System.nanoTime() - started) / 1_000_000L)
                    Thread.sleep(250)
                } catch (e: InterruptedException) {
                    stopped = true
                } catch (t: Throwable) {
                    // un tick en échec ne doit pas arrêter le moniteur de progression
                }
            }
        }
        watcher.isDaemon = true
        watcher.start()
        threads.forEach { it.join() }
        watcher.interrupt()
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L
        val hashes = counter.get()
        return PalierMeasure(
            spec = spec,
            hashes = hashes,
            elapsedMs = elapsedMs,
            hashrate = if (elapsedMs > 0) hashes * 1000.0 / elapsedMs else 0.0,
            tempStartC = tempStart,
            tempEndC = sensors.batteryTempC(),
            thermalStart = thermalStart,
            thermalEnd = sensors.thermalStatus()
        )
    }
}

data class MiningWork(
    val jobId: String,
    val header: ByteArray,
    val shareTarget: Target,
    val blockTarget: Target,
    val xn2Hex: String,
    val ntimeHex: String
)

data class ShareFound(
    val jobId: String,
    val xn2Hex: String,
    val ntimeHex: String,
    val nonce: Long,
    val hashDisplay: String,
    val isBlock: Boolean
)

/** Moteur de minage réel : threads, duty cycle, détection de share et de bloc. */
class Miner(
    private val engine: HashEngine,
    private val threads: Int,
    dutyPercent: Int
) {
    init {
        require(threads >= 1) { "threads doit être >= 1" }
    }

    @Volatile private var duty: Int = dutyPercent.coerceIn(MIN_DUTY, 100)

    fun setDuty(percent: Int) {
        duty = percent.coerceIn(MIN_DUTY, 100)
    }

    private val running = AtomicBoolean(false)
    private val counter = AtomicLong(0)
    private val workRef = AtomicReference<MiningWork?>(null)
    private val nonceSpace = NonceSpace()
    private var workers: List<Thread> = emptyList()

    /** Fournit le travail suivant quand l'espace de nonce 32 bits est épuisé. */
    @Volatile private var workRefresher: (() -> MiningWork?)? = null

    private val rotating = AtomicBoolean(false)

    fun isRunning(): Boolean = running.get()

    fun updateWork(work: MiningWork) {
        workRef.set(work)
    }

    /**
     * Appelé quand les 2^32 nonces du travail courant ont été parcourus : le service
     * incrémente alors l'extranonce2 et renvoie un nouvel en-tête. Sans cela, le mineur
     * recommencerait le même espace (shares en double, hashrate perdu).
     */
    fun setWorkRefresher(provider: () -> MiningWork?) {
        workRefresher = provider
    }

    fun start(onShare: (ShareFound) -> Unit, onBlock: (ShareFound) -> Unit) {
        if (running.getAndSet(true)) return
        counter.set(0)
        nonceSpace.reset()
        val loop = HashLoop(engine) { duty }
        workers = (0 until threads).map { idx ->
            Thread {
              try {
                while (running.get()) {
                    val work = workRef.get()
                    if (work == null) {
                        Thread.sleep(100)
                        continue
                    }
                    loop.run(
                        durationMs = 500,
                        counter = counter,
                        nonceSpace = nonceSpace,
                        // Un nouveau travail (job ou difficulté) annule la tranche en cours :
                        // on ne continue pas à hasher l'ancien en-tête.
                        headerProvider = { workRef.get()?.takeIf { it === work }?.header },
                        onHash = { nonce: Long, hash: ByteArray ->
                            // Le travail courant est relu ici : une share ne doit jamais
                            // être étiquetée avec un jobId périmé.
                            val current = workRef.get()
                            if (current === work && work.shareTarget.meets(hash)) {
                                val found = ShareFound(
                                    jobId = current.jobId,
                                    xn2Hex = current.xn2Hex,
                                    ntimeHex = current.ntimeHex,
                                    nonce = nonce,
                                    hashDisplay = Block.displayHash(hash),
                                    isBlock = current.blockTarget.meets(hash)
                                )
                                if (found.isBlock) onBlock(found) else onShare(found)
                            }
                        }
                    )
                    if (nonceSpace.isExhausted()) rotateWork()
                }
              } catch (e: InterruptedException) {
                // arrêt demandé
              } catch (t: Throwable) {
                // on ne laisse pas une erreur tuer l'application
              }
            }.apply { name = "mine-$idx"; start() }
        }
    }

    private fun rotateWork() {
        if (!rotating.compareAndSet(false, true)) {
            Thread.sleep(100)
            return
        }
        try {
            val refresher = workRefresher
            if (refresher == null) {
                // Aucun renouvellement possible : on repart sur le même espace plutôt
                // que d'arrêter de miner.
                nonceSpace.reset()
                return
            }
            val next = refresher()
            if (next != null) {
                workRef.set(next)
                nonceSpace.reset()
            } else {
                // Pas de nouveau travail : on réessaie au prochain passage.
                Thread.sleep(200)
            }
        } finally {
            rotating.set(false)
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        workers.forEach { it.interrupt() }
        workers.forEach { runCatching { it.join(2000) } }
        workers = emptyList()
    }

    fun hashes(): Long = counter.get()

    fun resetCounter() = counter.set(0)

    private companion object {
        const val MIN_DUTY = 5
    }
}
