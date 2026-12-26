package io.github.oluengo.wavestr.nostr

import io.github.oluengo.wavestr.crypto.Secp256k1
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** WAV-008: lo que llega de los relays se comprueba (id y firma) y los zaps solo cuentan si los firma el servidor de quien cobra. */
class EventValidationTest {
    private val sk = ByteArray(32) { (it + 1).toByte() }
    private val other = ByteArray(32) { (it + 7).toByte() }
    private val good = EventSigning.sign(0, emptyList(), """{"name":"Oscar"}""", sk, createdAt = 1_700_000_000)
    /** Mismo autor y firma, otro contenido (perfil falsificado). */
    private val forgedContent = good.copy(content = """{"name":"Estafa","lud16":"robo@mal.example"}""")
    /** Id recalculado pero firmado por otra clave. */
    private val forgedSig = EventSigning.sign(0, emptyList(), """{"name":"Estafa"}""", other, createdAt = 1_700_000_001).let {
        it.copy(pubkey = good.pubkey, id = EventSigning.computeId(good.pubkey, it.createdAt, it.kind, it.tags, it.content))
    }

    /** Relay de mentira: responde al REQ con [events] y EOSE. */
    private fun relay(events: List<Event>): MockWebServer = MockWebServer().apply {
        enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val arr = NostrJson.parseToJsonElement(text) as JsonArray
                if ((arr[0] as JsonPrimitive).content != "REQ") return
                val sub = (arr[1] as JsonPrimitive).content
                events.forEach { e -> webSocket.send(buildJsonArray { add("EVENT"); add(sub); add(e.toJson()) }.toString()) }
                webSocket.send(buildJsonArray { add("EOSE"); add(sub) }.toString())
            }
            override fun onOpen(webSocket: WebSocket, response: Response) {}
        }))
        start()
    }

    private fun query(pool: RelayPool, server: MockWebServer) = runBlocking {
        pool.query(listOf(server.url("/").toString().replace("http", "ws")), listOf(Filter(kinds = listOf(0))), timeoutMs = 5_000)
    }

    @Test fun forgedEventsAreDropped() {
        val events = listOf(good, forgedContent, forgedSig)
        // Antes (sin comprobar): llegan los tres.
        val before = relay(events)
        val got0 = query(RelayPool(OkHttpClient(), verifier = { true }), before)
        assertTrue("sin comprobar, se cuela lo falso", got0.any { "Estafa" in it.content })
        runCatching { before.shutdown() }
        // Ahora: solo el bueno.
        val after = relay(events)
        val got = query(RelayPool(OkHttpClient()), after)
        runCatching { after.shutdown() }
        assertEquals(listOf(good.id), got.map { it.id })
        assertEquals(good.content, got.single().content)
    }

    @Test fun cacheDoesNotLetAForgedCopyThrough() {
        var calls = 0
        val pool = RelayPool(OkHttpClient(), verifier = { calls++; EventSigning.verify(it) })
        assertTrue(pool.valid(good))
        assertTrue(pool.valid(good))
        assertEquals("la firma se comprueba una vez", 1, calls)
        assertFalse("mismo id y firma con otro contenido", pool.valid(forgedContent))
        assertFalse(pool.valid(forgedSig))
    }

    private fun receipt(signer: ByteArray, recipient: String, sats: Long) = ZapReceipt(
        id = "z$sats", senderPubkey = "s", recipientPubkey = recipient, amountSats = sats, comment = "", streamAddress = null,
        createdAt = 1, signerPubkey = Secp256k1.pubkey(signer).toHex(),
    )

    @Test fun onlyReceiptsSignedByTheRecipientsServerCount() = runTest {
        val server = ByteArray(32) { 3 }
        val faker = ByteArray(32) { 9 }
        val zaps = listOf(receipt(server, "host", 1000), receipt(faker, "host", 21_000_000), receipt(server, "nolnurl", 50))
        val keys = mapOf("host" to Secp256k1.pubkey(server).toHex())
        // Antes: se sumaban todos.
        assertEquals(21_001_050L, zaps.sumOf { it.amountSats })
        val ok = ZapReceipt.onlyGenuine(zaps) { keys[it] }
        assertEquals("solo el del servidor de quien cobra; si no se sabe, no suma", listOf(1000L), ok.map { it.amountSats })
    }

    @Test fun receiptCarriesItsSigner() {
        val request = EventSigning.sign(Kinds.ZAP_REQUEST, listOf(listOf("amount", "1000000"), listOf("p", "host")), "", other)
        val r = EventSigning.sign(Kinds.ZAP_RECEIPT, listOf(listOf("p", "host"), listOf("description", request.toJson().toString())), "", sk)
        assertEquals(r.pubkey, ZapReceipt.from(r)?.signerPubkey)
    }
}
