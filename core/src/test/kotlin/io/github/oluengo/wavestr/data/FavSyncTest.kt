package io.github.oluengo.wavestr.data

import io.github.oluengo.wavestr.nostr.Event
import io.github.oluengo.wavestr.radio.Station
import io.github.oluengo.wavestr.radio.StreamVariant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** WAV-006: favoritos en Nostr entre dispositivos y cuentas, sin perder nada ni resucitar lo borrado. */
class FavSyncTest {
    private fun st(id: String) = Station(id, "Radio $id", listOf(StreamVariant("https://x/$id", "AAC", 128)))
    private fun fav(id: String) = FavItem(id, FavItem.Kind.STATION, "Radio $id", station = st(id), addedAt = 1)

    /** Nostr de mentira: el último evento de cada cuenta (sin cifrar: el texto va tal cual). */
    private class FakeNostr {
        val latest = HashMap<String, Event>()
        var clock = 1_000L
        var online = true
    }

    /** Un dispositivo con su biblioteca y su almacén. */
    private inner class Device(val nostr: FakeNostr, var account: String) {
        var library = Library()
        val store = MemoryStore()
        val core = FavSyncCore(
            store,
            object : FavSyncIO {
                override suspend fun fetchLatest() = if (nostr.online) nostr.latest[account] else null
                override suspend fun decrypt(cipher: String) = cipher
                override suspend fun publish(json: String): FavSyncIO.Published {
                    if (!nostr.online) return FavSyncIO.Published.Offline
                    val at = ++nostr.clock
                    nostr.latest[account] = Event("id$at", account, at, 30078, listOf(listOf("d", "wavestr/favorites")), json)
                    return FavSyncIO.Published.Ok(at)
                }
            },
            { library },
            { f -> library = f(library) },
        )
        suspend fun sync() = core.sync()
        fun keys() = library.favorites.map { it.key }.toSet()
    }

    @Test fun twoDevicesAddDifferentThings() = runTest {
        val n = FakeNostr()
        val a = Device(n, "A"); val b = Device(n, "A")
        a.library = a.library.add(fav("1")); a.sync()
        b.sync()
        assertEquals(setOf("1"), b.keys())
        // Cada uno añade algo distinto y sube su cambio (antes: se subía sin bajar y se perdía lo del otro).
        a.library = a.library.add(fav("2")); a.sync()
        b.library = b.library.add(fav("3")); b.sync()
        assertEquals(setOf("1", "2", "3"), b.keys())
        a.sync()
        assertEquals(setOf("1", "2", "3"), a.keys())
    }

    @Test fun oneDeletesTheOtherAdds() = runTest {
        val n = FakeNostr()
        val a = Device(n, "A"); val b = Device(n, "A")
        a.library = Library().add(fav("1")).add(fav("2")); a.sync()
        b.sync()
        a.library = a.library.remove("1"); a.sync()            // A borra 1
        b.library = b.library.add(fav("3")); b.sync()          // B añade 3 (sin saber del borrado)
        assertEquals("lo borrado en A no vuelve", setOf("2", "3"), b.keys())
        a.sync()
        assertEquals(setOf("2", "3"), a.keys())
        // Y al revés: B borra 2 mientras A no cambia nada.
        b.library = b.library.remove("2"); b.sync()
        a.sync()
        assertEquals(setOf("3"), a.keys())
    }

    @Test fun bothDeleteAndAddKeepsEverythingRight() = runTest {
        val n = FakeNostr()
        val a = Device(n, "A"); val b = Device(n, "A")
        a.library = Library().add(fav("1")).add(fav("2")).add(fav("3")); a.sync(); b.sync()
        a.library = a.library.remove("1").add(fav("4")); a.sync()
        b.library = b.library.remove("2").add(fav("5")); b.sync()
        assertEquals(setOf("3", "4", "5"), b.keys())
        a.sync()
        assertEquals(setOf("3", "4", "5"), a.keys())
    }

    @Test fun accountAThenBWithFavouritesInBoth() = runTest {
        val n = FakeNostr()
        // La cuenta B ya tiene favoritos en Nostr (de otro dispositivo), y es más antigua.
        val other = Device(n, "B")
        other.library = Library().add(fav("b1")); other.sync()
        val d = Device(n, "A")
        d.library = Library().add(fav("a1")); d.sync()
        // Cambio de cuenta: se olvida lo guardado de A (como hacen Android y PC con pubkey).
        d.account = "B"; d.core.forget()
        d.sync()
        assertTrue("trae lo de B", "b1" in d.keys())
        assertTrue("no pierde lo de aquí", "a1" in d.keys())
        assertEquals("lo de A en Nostr no se toca", "[\"a1\"]", Regex("\"key\":\"(\\w+)\"").findAll(n.latest["A"]!!.content).map { "\"" + it.groupValues[1] + "\"" }.toList().toString())
        // Y en B, después, borrar funciona.
        d.library = d.library.remove("b1"); d.sync()
        other.sync()
        assertFalse("b1" in other.keys())
    }

    @Test fun withoutAccountMemoryTheOldBugLosesB() = runTest {
        // Lo que pasaba sin olvidar la cuenta: el «remote_at» de A (más nuevo) hacía ignorar el evento de B.
        val n = FakeNostr()
        val other = Device(n, "B"); other.library = Library().add(fav("b1")); other.sync()
        val d = Device(n, "A"); d.library = Library().add(fav("a1")); d.sync()
        d.account = "B" // sin forget()
        d.sync()
        assertFalse("reproduce el fallo de la web: b1 no llega", "b1" in d.keys())
    }

    @Test fun offlineDoesNotLoseTheBase() = runTest {
        val n = FakeNostr()
        val a = Device(n, "A"); val b = Device(n, "A")
        a.library = Library().add(fav("1")); a.sync(); b.sync()
        n.online = false
        a.library = a.library.remove("1")
        assertEquals(FavSyncCore.Outcome.OFFLINE, a.sync())
        n.online = true
        b.library = b.library.add(fav("2")); b.sync()
        a.sync()
        assertEquals(setOf("2"), a.keys())
    }

    @Test fun merge3Rules() {
        val base = Library().add(fav("1")).add(fav("2"))
        val local = base.remove("1").add(fav("3"))
        val remote = base.remove("2").add(fav("4"))
        assertEquals(setOf("3", "4"), LibraryMerge.merge3(base, local, remote).favorites.map { it.key }.toSet())
        // Sin base: se suma todo.
        assertEquals(setOf("1", "2", "3", "4"), LibraryMerge.merge3(null, local, remote).favorites.map { it.key }.toSet())
        // Mismo favorito cambiado en los dos: gana lo local.
        val l2 = base.move("1", null).let { it.copy(favorites = it.favorites.map { f -> if (f.key == "1") f.copy(title = "local") else f }) }
        val r2 = base.copy(favorites = base.favorites.map { f -> if (f.key == "1") f.copy(title = "remoto") else f })
        assertEquals("local", LibraryMerge.merge3(base, l2, r2).favorites.first { it.key == "1" }.title)
        // Cambiado solo en Nostr: gana Nostr.
        assertEquals("remoto", LibraryMerge.merge3(base, base, r2).favorites.first { it.key == "1" }.title)
    }
}
