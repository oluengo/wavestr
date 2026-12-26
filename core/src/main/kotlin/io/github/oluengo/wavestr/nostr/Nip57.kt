package io.github.oluengo.wavestr.nostr

/** Mensaje del chat de un directo (NIP-53, kind 1311). */
data class ChatMessage(
    val id: String,
    val pubkey: String,
    val content: String,
    val createdAt: Long,
    val streamAddress: String,
) {
    companion object {
        fun from(e: Event): ChatMessage? {
            if (e.kind != Kinds.LIVE_CHAT) return null
            val a = e.tagValues("a").firstOrNull { it.startsWith("${Kinds.LIVE_EVENT}:") } ?: return null
            if (e.content.isBlank()) return null
            return ChatMessage(e.id, e.pubkey, e.content.trim(), e.createdAt, a)
        }
    }
}

/** Recibo de zap (NIP-57, kind 9735) ya interpretado. */
data class ZapReceipt(
    val id: String,
    /** Quien paga: autor de la zap request incluida en "description". */
    val senderPubkey: String?,
    val recipientPubkey: String?,
    val amountSats: Long,
    val comment: String,
    val streamAddress: String?,
    val createdAt: Long,
    /** Zap a un mensaje concreto (etiqueta e), no al stream. */
    val eventId: String? = null,
    /** Quien firma el recibo: debe ser el servidor Lightning de quien cobra (su `nostrPubkey`). */
    val signerPubkey: String? = null,
) {
    companion object {
        /**
         * Solo cuentan los recibos firmados por el servidor Lightning de quien cobra ([serverKey]: la `nostrPubkey`
         * de su LNURL). Si no se puede saber, no se suman (cualquiera podría publicar un recibo falso).
         */
        suspend fun onlyGenuine(zaps: List<ZapReceipt>, serverKey: suspend (recipient: String) -> String?): List<ZapReceipt> {
            val keys = HashMap<String, String?>()
            for (r in zaps.mapNotNull { it.recipientPubkey }.distinct()) keys[r] = runCatching { serverKey(r) }.getOrNull()
            return zaps.filter { z -> val k = z.recipientPubkey?.let { keys[it] }; k != null && k.equals(z.signerPubkey, ignoreCase = true) }
        }

        fun from(e: Event): ZapReceipt? {
            if (e.kind != Kinds.ZAP_RECEIPT) return null
            val request = e.tag("description")?.let(Event::fromJson)
            // Importe: preferimos la factura (lo realmente pagado); si no, el "amount" de la petición (msats).
            val sats = e.tag("bolt11")?.let(Bolt11::amountSats)
                ?: request?.tag("amount")?.toLongOrNull()?.div(1000)
                ?: return null
            if (sats <= 0) return null
            return ZapReceipt(
                id = e.id,
                senderPubkey = request?.pubkey ?: e.tag("P"),
                recipientPubkey = e.tag("p"),
                amountSats = sats,
                comment = request?.content?.trim().orEmpty(),
                streamAddress = e.tagValues("a").firstOrNull { it.startsWith("${Kinds.LIVE_EVENT}:") }
                    ?: request?.tagValues("a")?.firstOrNull { it.startsWith("${Kinds.LIVE_EVENT}:") },
                createdAt = e.createdAt,
                eventId = e.tag("e") ?: request?.tag("e"),
                signerPubkey = e.pubkey,
            )
        }
    }
}

/** Reacción NIP-25 (kind 7) a un mensaje del chat ([eventId]) o al propio stream (sin [eventId]). */
data class Reaction(val id: String, val pubkey: String, val emoji: String, val eventId: String?, val createdAt: Long) {
    companion object {
        fun from(e: Event, streamAddress: String): Reaction? {
            if (e.kind != Kinds.REACTION) return null
            val target = e.tagValues("e").lastOrNull()
            if (target == null && streamAddress !in e.tagValues("a")) return null
            val emoji = when (val c = e.content.trim()) {
                "", "+" -> "❤️"
                "-" -> return null
                else -> if (c.startsWith(":") && c.endsWith(":")) "❤️" else c.take(8)
            }
            return Reaction(e.id, e.pubkey, emoji, target, e.createdAt)
        }

        /** Etiquetas de una reacción: a un mensaje (con su autor) o al stream (con su anfitrión). */
        fun tags(streamAddress: String, targetPubkey: String, eventId: String?): List<List<String>> = buildList {
            eventId?.let { add(listOf("e", it)) }
            add(listOf("p", targetPubkey))
            add(listOf("a", streamAddress))
            add(listOf("k", if (eventId != null) Kinds.LIVE_CHAT.toString() else Kinds.LIVE_EVENT.toString()))
        }
    }
}

/** Lectura del importe de una factura Lightning (BOLT 11) sin dependencias. */
object Bolt11 {
    private val HRP = Regex("^ln(?:bc|tb|bcrt|tbs)(\\d+)([munp]?)1", RegexOption.IGNORE_CASE)

    /** Satoshis de la factura, o null si no lleva importe o no se entiende. */
    fun amountSats(invoice: String): Long? {
        val m = HRP.find(invoice.trim().removePrefix("lightning:")) ?: return null
        val n = m.groupValues[1].toBigDecimalOrNull() ?: return null
        val btc = when (m.groupValues[2].lowercase()) {
            "m" -> n.movePointLeft(3)
            "u" -> n.movePointLeft(6)
            "n" -> n.movePointLeft(9)
            "p" -> n.movePointLeft(12)
            else -> n
        }
        return btc.movePointRight(8).setScale(0, java.math.RoundingMode.DOWN).toLong()
    }
}

/** Total de sats de una lista de recibos, sin contar duplicados. */
fun List<ZapReceipt>.totalSats(): Long = distinctBy { it.id }.sumOf { it.amountSats }
