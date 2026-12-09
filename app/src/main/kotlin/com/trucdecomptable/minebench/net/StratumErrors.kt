package com.trucdecomptable.minebench.net

import org.json.JSONArray

/**
 * Traduit les codes d'erreur renvoyés par un pool Stratum en clair.
 *
 * Un pool répond `[20, "Other/Unknown", null]` : illisible pour qui n'a pas le
 * protocole en tête, et impossible à distinguer d'une vraie panne. Les codes
 * 20 à 25 sont ceux du protocole Stratum v1 ; le message du pool est conservé
 * entre parenthèses quand il apporte une information.
 */
object StratumErrors {

    private val CODES = mapOf(
        20 to "erreur inconnue du pool",
        21 to "job périmé : le pool a envoyé un nouveau bloc entre-temps",
        22 to "share en double : déjà envoyée pour ce job",
        23 to "difficulté trop basse : la share est sous le seuil demandé par le pool",
        24 to "worker non autorisé : vérifie l'adresse BTC et le nom du worker",
        25 to "non abonné au pool : reconnexion nécessaire",
    )

    /** Message lisible à partir du champ `error` brut d'une réponse Stratum. */
    fun lisible(brut: String?): String? {
        if (brut.isNullOrBlank() || brut == "null") return null
        val tableau = runCatching { JSONArray(brut) }.getOrNull()
            // Certains pools renvoient un objet ou une chaîne simple.
            ?: return brut.trim().ifBlank { null }

        val code = tableau.optInt(0, -1)
        val messagePool = tableau.optString(1, "").trim()
        val base = CODES[code] ?: if (code >= 0) "refus du pool (code $code)" else "refus du pool"
        val detail = if (
            messagePool.isNotEmpty() &&
            !messagePool.equals("other/unknown", ignoreCase = true) &&
            messagePool != "null"
        ) {
            " : $messagePool"
        } else {
            ""
        }
        return base + detail
    }
}
