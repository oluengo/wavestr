package io.github.oluengo.wavestr.update

import io.github.oluengo.wavestr.data.MemoryStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    private val stable = """{"tag_name":"v0.17.0","name":"Wavestr 0.17.0","html_url":"https://github.com/oluengo/wavestr/releases/tag/v0.17.0"}"""
    private val beta = """{"tag_name":"wavestr-beta","name":"Wavestr Beta 0.16.0-beta.160","html_url":"https://github.com/oluengo/wavestr/releases/tag/wavestr-beta"}"""

    /** GitHub simulado: cuenta las peticiones y devuelve lo que se le diga. */
    private class FakeGitHub(var reply: () -> HttpReply) {
        val urls = mutableListOf<String>()
        val get: HttpGet = { url -> urls += url; reply() }
    }

    @Test fun versions() {
        assertTrue(Versions.compare("0.16.0", "0.15.9") > 0)
        assertTrue(Versions.compare("v0.16.0", "0.16.0") == 0)
        assertTrue(Versions.compare("0.16.0", "0.16.0-beta.9") > 0)
        assertTrue(Versions.compare("0.16.0-beta.160", "0.16.0-beta.152") > 0)
        assertTrue(Versions.compare("0.16.0-beta.3", "0.15.0-beta.200") > 0)
        assertEquals("0.16.0-beta.160", Versions.find("Wavestr Beta 0.16.0-beta.160"))
    }

    // «Buscar ahora», los tres resultados (canal estable).
    @Test fun checkNowNewVersion() = runTest {
        val gh = FakeGitHub { HttpReply(200, stable) }
        val r = UpdateChecker(gh.get).check("0.16.0", beta = false)
        assertEquals(CheckResult.NewVersion(ReleaseInfo("0.17.0", "https://github.com/oluengo/wavestr/releases/tag/v0.17.0")), r)
        assertEquals(listOf("https://api.github.com/repos/oluengo/wavestr/releases/latest"), gh.urls)
    }

    @Test fun checkNowUpToDate() = runTest {
        assertEquals(CheckResult.UpToDate("0.17.0"), UpdateChecker(FakeGitHub { HttpReply(200, stable) }.get).check("0.17.0", false))
    }

    @Test fun checkNowOffline() = runTest {
        val down = FakeGitHub { throw java.io.IOException("sin red") }
        assertEquals(CheckResult.Offline, UpdateChecker(down.get).check("0.16.0", false))
        assertEquals(CheckResult.Offline, UpdateChecker(FakeGitHub { HttpReply(403, "rate limit") }.get).check("0.16.0", false))
        assertEquals(CheckResult.Offline, UpdateChecker(FakeGitHub { HttpReply(200, "<html>") }.get).check("0.16.0", false))
        assertEquals(1, down.urls.size) // sin reintentos
    }

    // Canal beta: compara con la beta y solo con ella; si no hay beta publicada, al día.
    @Test fun betaChannel() = runTest {
        val gh = FakeGitHub { HttpReply(200, beta) }
        val r = UpdateChecker(gh.get).check("0.16.0-beta.152", beta = true)
        assertEquals("0.16.0-beta.160", (r as CheckResult.NewVersion).release.version)
        assertEquals("https://api.github.com/repos/oluengo/wavestr/releases/tags/wavestr-beta", gh.urls.single())
        assertEquals(CheckResult.UpToDate("0.16.0-beta.160"), UpdateChecker(gh.get).check("0.16.0-beta.160", true))
        assertEquals(CheckResult.UpToDate("0.16.0-beta.1"), UpdateChecker(FakeGitHub { HttpReply(404, "") }.get).check("0.16.0-beta.1", true))
    }

    // Selector: de serie No; con No no mira solo, pero «Buscar ahora» sí.
    @Test fun selectorOffByDefault() = runTest {
        val gh = FakeGitHub { HttpReply(200, stable) }
        val m = UpdateManager(MemoryStore(), UpdateChecker(gh.get), "0.16.0", false)
        assertFalse(m.enabled.value)
        assertNull(m.autoCheck())
        assertTrue(gh.urls.isEmpty())
        assertTrue(m.checkNow() is CheckResult.NewVersion)
        assertEquals(1, gh.urls.size)
    }

    // Con Sí: como mucho una vez al día y una sola vez por versión.
    @Test fun dailyAndOncePerVersion() = runTest {
        var t = 1_000_000L
        val gh = FakeGitHub { HttpReply(200, stable) }
        val store = MemoryStore()
        val m = UpdateManager(store, UpdateChecker(gh.get), "0.16.0", false) { t }
        m.setEnabled(true)
        assertEquals("0.17.0", m.autoCheck()?.version)
        assertNull(m.autoCheck()) // mismo día: no vuelve a mirar
        assertEquals(1, gh.urls.size)
        t += UpdateManager.DAY_MS
        assertNull(m.autoCheck()) // otro día: mira, pero de la 0.17.0 ya avisó
        assertEquals(2, gh.urls.size)
        // Se queda guardado (al abrir otra vez la app).
        val again = UpdateManager(store, UpdateChecker(gh.get), "0.16.0", false) { t }
        assertTrue(again.enabled.value)
        assertFalse(again.isDue())
    }

    @Test fun autoCheckOfflineIsSilent() = runTest {
        val m = UpdateManager(MemoryStore(), UpdateChecker({ throw java.net.SocketTimeoutException() }), "0.16.0", false)
        m.setEnabled(true)
        assertNull(m.autoCheck())
        assertFalse(m.isDue()) // no reintenta hasta mañana
    }

    // La pregunta de la primera vez: una sola vez.
    @Test fun firstRunQuestion() {
        val store = MemoryStore()
        val m = UpdateManager(store, UpdateChecker({ HttpReply(200, stable) }), "0.16.0", false)
        assertTrue(m.shouldAsk)
        assertTrue(m.askPending.value)
        m.answerFirstRun(false)
        assertFalse(m.shouldAsk)
        assertFalse(m.askPending.value)
        // Se pregunta una sola vez: otra instancia (otro arranque) ya no pregunta.
        assertFalse(UpdateManager(store, UpdateChecker({ HttpReply(200, stable) }), "0.16.0", false).askPending.value)
        assertFalse(m.enabled.value)
        val yes = UpdateManager(MemoryStore(), UpdateChecker({ HttpReply(200, stable) }), "0.16.0", false)
        yes.answerFirstRun(true)
        assertTrue(yes.enabled.value)
        // Cambiarlo en Ajustes también cuenta como respondido.
        val viaSettings = UpdateManager(MemoryStore(), UpdateChecker({ HttpReply(200, stable) }), "0.16.0", false)
        viaSettings.setEnabled(false)
        assertFalse(viaSettings.shouldAsk)
    }
}
