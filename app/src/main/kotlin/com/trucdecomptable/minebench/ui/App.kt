package com.trucdecomptable.minebench.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.trucdecomptable.minebench.BuildConfig
import com.trucdecomptable.minebench.core.BenchmarkRunner
import com.trucdecomptable.minebench.core.Economics
import com.trucdecomptable.minebench.core.Format
import com.trucdecomptable.minebench.core.HashEngine
import com.trucdecomptable.minebench.core.NetInfo
import com.trucdecomptable.minebench.core.PalierMeasure
import com.trucdecomptable.minebench.core.PalierSpec
import com.trucdecomptable.minebench.core.Sensors
import com.trucdecomptable.minebench.core.ThermalStatus
import com.trucdecomptable.minebench.core.VersionCompare
import com.trucdecomptable.minebench.net.BlockOpReturns
import com.trucdecomptable.minebench.net.BtcNetwork
import com.trucdecomptable.minebench.net.ExplorerClient
import com.trucdecomptable.minebench.net.OpReturnHit
import com.trucdecomptable.minebench.net.RecentBlock
import com.trucdecomptable.minebench.net.ReleaseInfo
import com.trucdecomptable.minebench.net.UpdateClient
import com.trucdecomptable.minebench.service.MiningConfig
import com.trucdecomptable.minebench.service.MiningService
import com.trucdecomptable.minebench.service.MiningState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun MineBenchApp(sensors: Sensors) {
    var tab by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var update by remember { mutableStateOf<ReleaseInfo?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateStatus by remember { mutableStateOf("") }
    var bannerDismissed by remember { mutableStateOf(false) }

    fun checkUpdate() {
        if (checkingUpdate) return
        scope.launch {
            checkingUpdate = true
            updateStatus = "vérification…"
            runCatching { UpdateClient.fetchLatest() }
                .onSuccess {
                    update = it
                    updateStatus = if (VersionCompare.isNewer(it.version, BuildConfig.VERSION_NAME)) {
                        "Mise à jour disponible : v${it.version}"
                    } else {
                        "À jour (v${BuildConfig.VERSION_NAME})"
                    }
                }
                .onFailure {
                    updateStatus = "vérification impossible : ${it.message ?: it.javaClass.simpleName}"
                }
            checkingUpdate = false
        }
    }

    LaunchedEffect(Unit) { checkUpdate() }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Text("B") },
                    label = { Text("Benchmark") }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Text("M") },
                    label = { Text("Minage") }
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Text("E") },
                    label = { Text("Explorateur") }
                )
                NavigationBarItem(
                    selected = tab == 3,
                    onClick = { tab = 3 },
                    icon = { Text("i") },
                    label = { Text("Infos") }
                )
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val u = update
            if (u != null && !bannerDismissed && VersionCompare.isNewer(u.version, BuildConfig.VERSION_NAME)) {
                UpdateBanner(
                    info = u,
                    onDownload = { openUrl(context, u.apkUrl) },
                    onDismiss = { bannerDismissed = true }
                )
            }
            Box(Modifier.fillMaxSize()) {
                when (tab) {
                    0 -> BenchmarkScreen(sensors)
                    1 -> MiningScreen()
                    2 -> ExplorerScreen()
                    else -> InfoScreen(
                        update = update,
                        checking = checkingUpdate,
                        status = updateStatus,
                        onCheck = { checkUpdate() },
                        onOpenUrl = { openUrl(context, it) }
                    )
                }
            }
        }
    }
}

/** Ouvre une URL dans le navigateur (téléchargement de l'APK, page des releases). */
private fun openUrl(context: android.content.Context, url: String) {
    runCatching {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

@Composable
private fun UpdateBanner(info: ReleaseInfo, onDownload: () -> Unit, onDismiss: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Mise à jour disponible : v${info.version}", style = MaterialTheme.typography.titleSmall)
            Text(
                "Version installée : v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onDownload) { Text("Télécharger l'APK") }
                OutlinedButton(onClick = onDismiss) { Text("Plus tard") }
            }
        }
    }
}

// ---------------------------------------------------------------- Benchmark

@Composable
fun BenchmarkScreen(sensors: Sensors) {
    val cores = Runtime.getRuntime().availableProcessors()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var net by remember { mutableStateOf(NetInfo.fallback()) }
    var netLoaded by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(10) }
    var engines by remember { mutableStateOf(setOf(HashEngine.MD, HashEngine.PURE)) }
    val threadChoices = remember(cores) {
        listOf(1, 2, maxOf(1, cores / 2), cores).distinct().sorted()
    }
    var threads by remember { mutableStateOf(setOf(2)) }
    var duties by remember { mutableStateOf(setOf(100, 50)) }
    val results = remember { androidx.compose.runtime.mutableStateListOf<PalierMeasure>() }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var statusText by remember { mutableStateOf("prêt") }

    LaunchedEffect(Unit) {
        net = BtcNetwork.fetch()
        netLoaded = true
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Réseau Bitcoin", style = MaterialTheme.typography.titleMedium)
                Text("Hashrate réseau : ${Format.hashrate(net.networkHashrate)}")
                Text("Difficulté : ${String.format(Locale.FRANCE, "%.3e", net.difficulty)}")
                Text("Prix BTC : ${Format.eur(net.btcPriceEur)}")
                Text("Source : ${if (netLoaded) net.origin else "chargement…"}", style = MaterialTheme.typography.bodySmall)
            }
        }

        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Durée par palier", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 20).forEach { s ->
                        FilterChip(selected = seconds == s, onClick = { seconds = s }, label = { Text("$s s") })
                    }
                }
                Text("Moteur de hachage", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HashEngine.entries.forEach { e ->
                        FilterChip(
                            selected = engines.contains(e),
                            onClick = {
                                engines = if (engines.contains(e)) engines - e else engines + e
                            },
                            label = { Text(e.label) }
                        )
                    }
                }
                Text("Threads", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    threadChoices.forEach { t ->
                        FilterChip(
                            selected = threads.contains(t),
                            onClick = { threads = if (threads.contains(t)) threads - t else threads + t },
                            label = { Text(if (t == cores) "$t (tous)" else "$t") }
                        )
                    }
                }
                Text("Charge CPU (duty cycle)", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(100, 50, 25).forEach { d ->
                        FilterChip(
                            selected = duties.contains(d),
                            onClick = { duties = if (duties.contains(d)) duties - d else duties + d },
                            label = { Text("$d %") }
                        )
                    }
                }
                Button(
                    enabled = !running && engines.isNotEmpty() && threads.isNotEmpty() && duties.isNotEmpty(),
                    onClick = {
                        scope.launch {
                            running = true
                            results.clear()
                            val runner = BenchmarkRunner(sensors)
                            val specs = buildList {
                                engines.forEach { e ->
                                    threads.sorted().forEach { t ->
                                        duties.sortedDescending().forEach { d ->
                                            add(PalierSpec(e, t, d, seconds))
                                        }
                                    }
                                }
                            }
                            specs.forEachIndexed { index, spec ->
                                statusText = "${index + 1}/${specs.size} : ${spec.engine.label}, " +
                                    "${spec.threads} thread(s), ${spec.dutyPercent} %"
                                progress = index.toFloat() / specs.size
                                val measure = runCatching {
                                    withContext(Dispatchers.Default) { runner.run(spec) }
                                }.getOrElse { error ->
                                    statusText = "palier interrompu: ${error.javaClass.simpleName}"
                                    null
                                }
                                if (measure != null) results.add(measure)
                            }
                            progress = 1f
                            statusText = "terminé (${results.size} paliers)"
                            running = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (running) "Mesure en cours…" else "Lancer le benchmark")
                }
                if (running) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
                Text(statusText, style = MaterialTheme.typography.bodySmall)
            }
        }

        if (results.isNotEmpty()) {
            Text("Résultats", style = MaterialTheme.typography.titleMedium)
            results.sortedByDescending { it.hashrate }.forEach { measure ->
                ResultCard(measure, net)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val report = buildReport(results, net, cores)
                    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_SUBJECT, "MineBench : rapport de benchmark")
                        putExtra(android.content.Intent.EXTRA_TEXT, report)
                    }
                    context.startActivity(android.content.Intent.createChooser(intent, "Partager le rapport"))
                }) { Text("Partager le rapport") }
                OutlinedButton(onClick = { results.clear() }) { Text("Vider") }
            }
        }
        Text(
            "Rappel : aucun téléphone n'est rentable pour miner du Bitcoin. Le benchmark sert à mesurer " +
                "le débit réel, l'échauffement et l'effet de la limitation CPU.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun ResultCard(measure: PalierMeasure, net: NetInfo) {
    val eco = Economics.estimate(measure.hashrate, net)
    Card(colors = CardDefaults.cardColors()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                "${measure.spec.engine.label} · ${measure.spec.threads} thread(s) · ${measure.spec.dutyPercent} %",
                style = MaterialTheme.typography.titleSmall
            )
            Text("Débit : ${Format.hashrate(measure.hashrate)}", fontFamily = FontFamily.Monospace)
            Text("Hashes : ${measure.hashes} en ${measure.elapsedMs / 1000.0} s", style = MaterialTheme.typography.bodySmall)
            Text(
                "Batterie : ${Format.temp(measure.tempStartC)} → ${Format.temp(measure.tempEndC)} · " +
                    "thermique ${ThermalStatus.label(measure.thermalEnd)}",
                style = MaterialTheme.typography.bodySmall
            )
            Text("Part du réseau : ${Format.share(eco.shareOfNetwork)}", style = MaterialTheme.typography.bodySmall)
            Text("Revenu espéré : ${Format.eur(eco.revenueEurPerDay)} / jour", style = MaterialTheme.typography.bodySmall)
            Text("1 € en ${Format.duration(eco.daysToEarnOneEur)}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun buildReport(results: List<PalierMeasure>, net: NetInfo, cores: Int): String {
    val sb = StringBuilder()
    sb.append("MineBench, rapport de benchmark\n")
    sb.append("Cœurs détectés : ").append(cores).append('\n')
    sb.append("Réseau : ").append(Format.hashrate(net.networkHashrate))
        .append(" · difficulté ").append(String.format(Locale.FRANCE, "%.3e", net.difficulty))
        .append(" · BTC ").append(Format.eur(net.btcPriceEur)).append('\n')
    sb.append("Source réseau : ").append(net.origin).append("\n\n")
    results.sortedByDescending { it.hashrate }.forEach { m ->
        val eco = Economics.estimate(m.hashrate, net)
        sb.append("- ").append(m.spec.engine.label)
            .append(" | ").append(m.spec.threads).append(" thread(s)")
            .append(" | ").append(m.spec.dutyPercent).append(" %")
            .append(" | ").append(Format.hashrate(m.hashrate))
            .append(" | batterie ").append(Format.temp(m.tempStartC)).append("→").append(Format.temp(m.tempEndC))
            .append(" | thermique ").append(ThermalStatus.label(m.thermalEnd))
            .append(" | revenu ").append(Format.eur(eco.revenueEurPerDay)).append("/j")
            .append('\n')
    }
    return sb.toString()
}

// -------------------------------------------------------------------- Minage

@Composable
fun MiningScreen() {
    val context = LocalContext.current
    val cores = Runtime.getRuntime().availableProcessors()
    // rememberSaveable : la configuration survit à une rotation, sinon l'écran réaffichait
    // les valeurs par défaut alors que le service tournait avec d'autres.
    var host by rememberSaveable { mutableStateOf("solo.ckpool.org") }
    var port by rememberSaveable { mutableStateOf("3333") }
    var worker by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("x") }
    var threads by rememberSaveable { mutableStateOf(2f) }
    var duty by rememberSaveable { mutableStateOf(50f) }
    var maxTemp by rememberSaveable { mutableStateOf(42f) }
    var minBattery by rememberSaveable { mutableStateOf(20f) }
    var requireCharging by rememberSaveable { mutableStateOf(true) }
    var formError by remember { mutableStateOf<String?>(null) }

    val running by MiningState.running.collectAsState()
    val status by MiningState.status.collectAsState()
    val pool by MiningState.pool.collectAsState()
    val hashrate by MiningState.hashrate.collectAsState()
    val accepted by MiningState.sharesAccepted.collectAsState()
    val rejected by MiningState.sharesRejected.collectAsState()
    val difficulty by MiningState.difficulty.collectAsState()
    val jobId by MiningState.jobId.collectAsState()
    val uptime by MiningState.uptimeMs.collectAsState()
    val temp by MiningState.batteryTempC.collectAsState()
    val battery by MiningState.batteryPercent.collectAsState()
    val thermal by MiningState.thermalStatus.collectAsState()
    val dutyEffective by MiningState.dutyEffective.collectAsState()
    val blockFound by MiningState.blockFound.collectAsState()
    val log by MiningState.log.collectAsState()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pool Stratum", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(host, { host = it }, label = { Text("Hôte") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(port, { port = it }, label = { Text("Port") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(worker, { worker = it },
                    label = { Text("Worker (adresse BTC.nom)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text("Mot de passe") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Rappel : en solo lottery, l'adresse BTC sert d'identifiant de compte.", style = MaterialTheme.typography.bodySmall)
            }
        }

        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Limitation CPU et garde-fous", style = MaterialTheme.typography.titleMedium)
                Text("Threads : ${threads.toInt()} sur $cores")
                Slider(value = threads, onValueChange = { threads = it }, valueRange = 1f..cores.toFloat(),
                    steps = maxOf(0, cores - 2))
                Text("Charge CPU max : ${duty.toInt()} %")
                Slider(value = duty, onValueChange = { duty = it }, valueRange = 10f..100f, steps = 8)
                Text("Température : réduction à ${maxTemp.toInt()} °C, arrêt à ${maxTemp.toInt() + 3} °C")
                Slider(value = maxTemp, onValueChange = { maxTemp = it }, valueRange = 35f..50f, steps = 14)
                Text("Batterie minimale : ${minBattery.toInt()} %")
                Slider(value = minBattery, onValueChange = { minBattery = it }, valueRange = 5f..50f, steps = 8)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = requireCharging, onCheckedChange = { requireCharging = it })
                    Text("  Miner uniquement en charge")
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !running,
                onClick = {
                    // Validation unique (mêmes règles que le service) : le port invalide
                    // était remplacé en silence par 3333 et l'hôte vide n'était pas refusé.
                    val cfg = MiningConfig(
                        host = host.trim(),
                        port = port.trim().toIntOrNull() ?: -1,
                        worker = worker.trim(),
                        password = password,
                        threads = threads.toInt(),
                        dutyPercent = duty.toInt(),
                        maxTempC = maxTemp.toDouble(),
                        minBatteryPercent = minBattery.toInt(),
                        requireCharging = requireCharging
                    )
                    val errors = cfg.validate()
                    formError = errors.takeIf { it.isNotEmpty() }?.joinToString(" · ")
                    if (errors.isEmpty()) MiningService.start(context, cfg)
                },
                modifier = Modifier.weight(1f)
            ) { Text("Démarrer") }
            OutlinedButton(
                enabled = running,
                onClick = { MiningService.stop(context) },
                modifier = Modifier.weight(1f)
            ) { Text("Arrêter") }
        }
        formError?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Session", style = MaterialTheme.typography.titleMedium)
                Text("État : $status")
                if (pool.isNotBlank()) Text("Pool : $pool", style = MaterialTheme.typography.bodySmall)
                Text("Hashrate : ${Format.hashrate(hashrate)}", fontFamily = FontFamily.Monospace)
                Text("Shares : $accepted acceptées / $rejected refusées")
                Text("Difficulté pool : $difficulty · job $jobId", style = MaterialTheme.typography.bodySmall)
                Text("Durée : ${uptime / 1000} s · charge effective $dutyEffective %")
                Text("Batterie : ${if (battery != null) "$battery %" else "n/d"} · ${Format.temp(temp)} · thermique ${ThermalStatus.label(thermal)}")
                if (blockFound) Text("BLOC TROUVÉ !", color = MaterialTheme.colorScheme.primary)
            }
        }

        if (log.isNotEmpty()) {
            Card {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Journal", style = MaterialTheme.typography.titleMedium)
                    log.forEach { line ->
                        Text(line, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------- Explorateur

@Composable
fun ExplorerScreen() {
    val scope = rememberCoroutineScope()
    val defilement = rememberScrollState()
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<BlockOpReturns?>(null) }
    var latest by remember { mutableStateOf<List<RecentBlock>?>(null) }
    var loadingLatest by remember { mutableStateOf(false) }
    var latestError by remember { mutableStateOf("") }

    fun runSearch(q: String) {
        if (q.isBlank() || loading) return
        scope.launch {
            loading = true
            result = null
            status = "recherche…"
            runCatching {
                val client = ExplorerClient()
                val hash = client.resolveBlockHash(q)
                status = "lecture des transactions…"
                client.scanOpReturns(hash)
            }.onSuccess { res ->
                result = res
                status = "${res.hits.size} OP_RETURN sur ${res.scannedTx} transaction(s) examinée(s)"
            }.onFailure {
                status = "erreur : ${it.message ?: it.javaClass.simpleName}"
            }
            loading = false
        }
    }

    fun loadLatest() {
        if (loadingLatest) return
        scope.launch {
            loadingLatest = true
            latestError = ""
            runCatching { ExplorerClient().fetchLatestBlocks() }
                .onSuccess { latest = it }
                .onFailure { latestError = "erreur : ${it.message ?: it.javaClass.simpleName}" }
            loadingLatest = false
        }
    }

    LaunchedEffect(Unit) { if (latest == null) loadLatest() }

    // Un résultat arrivait sous les dix cartes de blocs : on remonte pour le voir.
    LaunchedEffect(result) {
        if (result != null) defilement.animateScrollTo(0)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(defilement).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Explorateur de bloc", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Recherche un bloc par hauteur (ex. 966856) ou par hash, puis lit les messages " +
                        "OP_RETURN inscrits dans ses transactions. Lecture seule, via mempool.space.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    query, { query = it },
                    label = { Text("Hauteur ou hash de bloc") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Button(
                    enabled = !loading && query.isNotBlank(),
                    onClick = { runSearch(query) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (loading) "Recherche…" else "Chercher") }
                if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
            }
        }

        result?.let { res ->
            Card {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Bloc ${res.block.height}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        res.block.id,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                    if (res.block.timestampSec > 0) {
                        Text(
                            "Horodatage : ${Format.time(res.block.timestampSec * 1000)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        "Transactions : ${res.scannedTx} examinée(s) sur ${res.block.txCount}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (res.block.txCount > res.scannedTx) {
                        Text(
                            "Analyse limitée aux ${res.scannedTx} premières transactions du bloc.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            if (res.hits.isEmpty()) {
                Text(
                    "Aucune sortie OP_RETURN dans les transactions examinées.",
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                Text("OP_RETURN trouvés (${res.hits.size})", style = MaterialTheme.typography.titleMedium)
                res.hits.forEach { hit -> OpReturnCard(hit) }
            }
        }


        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Derniers blocs", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(enabled = !loadingLatest, onClick = { loadLatest() }) {
                        Text("Rafraîchir")
                    }
                }
                if (loadingLatest) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (latestError.isNotEmpty()) {
                    Text(latestError, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        latest?.forEach { block ->
            RecentBlockCard(block, onReadOpReturn = {
                query = block.height.toString()
                runSearch(query)
            })
        }

        Text(
            "OP_RETURN sert à inscrire de petites données (messages, horodatages, marqueurs de " +
                "protocole) dans une sortie de transaction non dépensable.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun OpReturnCard(hit: OpReturnHit) {
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                "tx ${hit.txid.take(16)}… · sortie #${hit.voutIndex} · ${hit.data.dataSize()} octets",
                style = MaterialTheme.typography.titleSmall
            )
            val texte = hit.data.decodedText()
            val protocole = hit.data.protocole()
            Text(
                "Contenu : " + hit.data.nature() + (protocole?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
            if (texte != null) {
                Text("Texte : $texte", style = MaterialTheme.typography.bodyMedium)
            }
            val hex = hit.data.hex()
            Text(
                "Hex : " + if (hex.length > 160) hex.take(160) + "…" else hex,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun RecentBlockCard(block: RecentBlock, onReadOpReturn: () -> Unit) {
    val shortHash = if (block.id.length >= 20) "${block.id.take(10)}…${block.id.takeLast(10)}" else block.id
    val ageSec = System.currentTimeMillis() / 1000 - block.timestampSec
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Bloc ${block.height}", style = MaterialTheme.typography.titleSmall)
            Text(shortHash, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            Text(
                "${Format.ago(ageSec)} · ${Format.time(block.timestampSec * 1000)}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "${block.txCount} transactions · ${Format.size(block.sizeBytes)}",
                style = MaterialTheme.typography.bodySmall
            )
            Text("nonce ${block.nonce}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            OutlinedButton(onClick = onReadOpReturn) { Text("Lire les OP_RETURN") }
        }
    }
}

// --------------------------------------------------------------------- Infos

@Composable
fun InfoScreen(
    update: ReleaseInfo?,
    checking: Boolean,
    status: String,
    onCheck: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    var net by remember { mutableStateOf<NetInfo?>(null) }
    var topBlock by remember { mutableStateOf<RecentBlock?>(null) }
    var netLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        netLoading = true
        net = runCatching { BtcNetwork.fetch() }.getOrNull()
        topBlock = runCatching { ExplorerClient().fetchLatestBlocks().firstOrNull() }.getOrNull()
        netLoading = false
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("MineBench ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Trois usages : mesurer le débit SHA-256d réel de l'appareil (benchmark), " +
                        "miner pour de vrai sur un pool Stratum avec limitation de charge (minage), " +
                        "et lire les OP_RETURN d'un bloc de la blockchain (explorateur, lecture seule)."
                )
                Text(
                    "Aucune rentabilité : un téléphone produit de l'ordre de 0,000001 € par jour au cours " +
                        "et à la difficulté actuels. L'application sert à apprendre, mesurer, et éventuellement " +
                        "tenter la loterie du minage solo.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Limitation CPU : nombre de threads, duty cycle (part du temps réellement travaillée), " +
                        "arrêt sur température de batterie, arrêt sur statut thermique du système, arrêt si " +
                        "l'appareil est débranché ou sous le seuil de batterie.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Attention : chauffer un téléphone en continu dégrade la batterie. Google Play interdit " +
                        "les applications de minage, cette application se distribue en APK direct.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Réseau Bitcoin (en direct)", style = MaterialTheme.typography.titleMedium)
                if (netLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                val n = net
                if (n != null) {
                    Text("Hashrate réseau : ${Format.hashrate(n.networkHashrate)}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Difficulté : ${String.format(Locale.FRANCE, "%.3e", n.difficulty)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("Prix BTC : ${Format.eur(n.btcPriceEur)}", style = MaterialTheme.typography.bodySmall)
                    Text("Source : ${n.origin}", style = MaterialTheme.typography.bodySmall)
                } else if (!netLoading) {
                    Text("Indisponible (hors ligne).", style = MaterialTheme.typography.bodySmall)
                }
                topBlock?.let { b ->
                    Text(
                        "Dernier bloc : #${b.height} (${Format.ago(System.currentTimeMillis() / 1000 - b.timestampSec)})",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Appareil", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Modèle : ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Cœurs CPU : ${Runtime.getRuntime().availableProcessors()}",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "ABIs : ${android.os.Build.SUPPORTED_ABIS.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Application", style = MaterialTheme.typography.titleMedium)
                Text("Paquet : ${BuildConfig.APPLICATION_ID}", style = MaterialTheme.typography.bodySmall)
                Text(
                    "Version : ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Connexions réseau : mempool.space et CoinGecko (infos réseau), api.github.com " +
                        "(mises à jour), et le pool Stratum que vous configurez.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedButton(
                    onClick = { onOpenUrl("https://github.com/ClawFabriceH92/minebench") },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Dépôt GitHub") }
                OutlinedButton(
                    onClick = { onOpenUrl("https://github.com/ClawFabriceH92/minebench/releases/latest") },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Releases / APK") }
            }
        }

        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Mises à jour", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Version installée : v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall
                )
                Button(
                    enabled = !checking,
                    onClick = onCheck,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (checking) "Vérification…" else "Vérifier les mises à jour") }
                if (checking) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
                update?.let { info ->
                    if (VersionCompare.isNewer(info.version, BuildConfig.VERSION_NAME)) {
                        Button(
                            onClick = { onOpenUrl(info.apkUrl) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Télécharger la v${info.version}") }
                    }
                    OutlinedButton(
                        onClick = { onOpenUrl(info.releaseUrl) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Voir les releases GitHub") }
                }
                Text(
                    "Distribution hors Play Store : l'app vérifie les releases GitHub et propose le " +
                        "téléchargement de l'APK (installation manuelle à confirmer sur l'appareil).",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
