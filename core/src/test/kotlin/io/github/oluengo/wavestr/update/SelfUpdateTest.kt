package io.github.oluengo.wavestr.update

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class SelfUpdateTest {
    private val own = ApkInfo("io.github.oluengo.wavestr", 19, setOf("aa11"))
    private val release = ReleaseInfo(
        "0.17.0", "https://github.com/oluengo/wavestr/releases/tag/v0.17.0",
        apkUrl = "https://github.com/oluengo/wavestr/releases/download/v0.17.0/wavestr-0.17.0.apk", apkSize = 4_400_000, apkSha256 = "beef",
    )

    /** Android simulado. */
    private class FakeAndroid(
        var permission: Boolean = true,
        var online: Boolean = true,
        var update: ApkInfo? = ApkInfo("io.github.oluengo.wavestr", 20, setOf("aa11")),
        var sha: String = "beef",
        val own: ApkInfo,
    ) : InstallPlatform {
        val events = mutableListOf<String>()
        private val apk = File("wavestr-update.apk")
        override fun canInstall() = permission
        override fun openInstallPermission() { events += "open-settings" }
        override suspend fun download(url: String, progress: (Int?) -> Unit): File {
            events += "download $url"
            if (!online) throw IOException("sin red")
            progress(50); progress(100)
            return apk
        }
        override fun inspect(apk: File) = update
        override fun self() = own
        override fun sha256(file: File) = sha
        override fun install(apk: File) { events += "install" }
        override fun delete(file: File) { events += "delete" }
    }

    @Test fun sameSignatureGoesOn() = runTest {
        val a = FakeAndroid(own = own)
        val u = SelfUpdater(a)
        u.start(release)
        assertEquals(InstallState.Confirming, u.state.value)
        assertTrue("install" in a.events)
        assertFalse("delete" in a.events)
        // Android confirma: el archivo se borra.
        u.androidAnswered(true)
        assertEquals(InstallState.Idle, u.state.value)
        assertEquals("delete", a.events.last())
    }

    @Test fun otherSignatureStops() = runTest {
        val a = FakeAndroid(own = own, update = ApkInfo("io.github.oluengo.wavestr", 20, setOf("ff99")))
        val u = SelfUpdater(a)
        u.start(release)
        assertEquals(InstallState.BadSignature, u.state.value)
        assertFalse("install" in a.events)
        assertEquals("delete", a.events.last())
    }

    @Test fun otherSha256Stops() = runTest {
        val a = FakeAndroid(own = own, sha = "0000")
        val u = SelfUpdater(a)
        u.start(release)
        assertEquals(InstallState.BadSignature, u.state.value)
        assertFalse("install" in a.events)
        assertTrue("delete" in a.events)
    }

    @Test fun otherAppOrNotAnApkStops() {
        assertEquals(ApkCheck.Verdict.BAD_SIGNATURE, ApkCheck.verdict(own, ApkInfo("com.other", 20, setOf("aa11")), null, "x"))
        assertEquals(ApkCheck.Verdict.BAD_SIGNATURE, ApkCheck.verdict(own, null, null, "x"))
        assertEquals(ApkCheck.Verdict.BAD_SIGNATURE, ApkCheck.verdict(own, ApkInfo(own.packageName, 20, emptySet()), null, "x"))
        assertEquals(ApkCheck.Verdict.NOT_NEWER, ApkCheck.verdict(own, ApkInfo(own.packageName, 19, setOf("aa11")), null, "x"))
        // Sin SHA-256 publicado basta el certificado.
        assertEquals(ApkCheck.Verdict.OK, ApkCheck.verdict(own, ApkInfo(own.packageName, 20, setOf("aa11")), null, "x"))
    }

    @Test fun withoutPermissionExplainsAndOpensSettings() = runTest {
        val a = FakeAndroid(own = own, permission = false)
        val u = SelfUpdater(a)
        u.start(release)
        assertEquals(InstallState.NeedsPermission, u.state.value)
        assertEquals(listOf("open-settings"), a.events)
        // Vuelve sin activarlo: sigue explicándolo.
        u.resumed()
        assertEquals(InstallState.NeedsPermission, u.state.value)
        // Lo activa y vuelve: sigue sola.
        a.permission = true
        u.resumed()
        assertEquals(InstallState.Confirming, u.state.value)
        assertTrue("install" in a.events)
    }

    @Test fun offline() = runTest {
        val a = FakeAndroid(own = own, online = false)
        val u = SelfUpdater(a)
        u.start(release)
        assertEquals(InstallState.Offline, u.state.value)
        assertFalse("install" in a.events)
        u.reset()
        assertEquals(InstallState.Idle, u.state.value)
    }

    @Test fun cancelledInAndroidDeletesTheFile() = runTest {
        val a = FakeAndroid(own = own)
        val u = SelfUpdater(a)
        u.start(release)
        u.androidAnswered(false)
        assertEquals(InstallState.Failed, u.state.value)
        assertEquals("delete", a.events.last())
    }

    // WAV-008: si Android no responde, «Actualizar» se puede cerrar o repetir.
    @Test fun noAnswerFromAndroidCanCloseOrRetry() = runTest {
        val a = FakeAndroid(own = own)
        val u = SelfUpdater(a)
        u.start(release)
        assertEquals(InstallState.Confirming, u.state.value)
        assertFalse("esperar a Android no bloquea", u.busy)
        // Repetir: vuelve a descargar e instalar (borrando el archivo anterior).
        u.start(release)
        assertEquals(InstallState.Confirming, u.state.value)
        assertEquals(2, a.events.count { it == "install" })
        assertTrue("delete" in a.events)
        // Cerrar: vuelve a reposo y borra.
        u.reset()
        assertEquals(InstallState.Idle, u.state.value)
        assertEquals("delete", a.events.last())
    }

    // El canal: la estable coge «wavestr-X.apk»; la beta, «wavestr-beta-….apk»; con su tamaño y SHA-256.
    @Test fun channelApk() = runTest {
        val assets = """[
            {"name":"wavestr-beta-0.17.0-beta.200.apk","size":4500000,"digest":"sha256:BBBB","browser_download_url":"https://github.com/oluengo/wavestr/releases/download/wavestr-beta/wavestr-beta-0.17.0-beta.200.apk"},
            {"name":"wavestr-0.17.0-linux-amd64.deb","size":1,"browser_download_url":"https://github.com/oluengo/wavestr/releases/download/v0.17.0/wavestr-0.17.0-linux-amd64.deb"},
            {"name":"wavestr-0.17.0.apk","size":4400000,"digest":"sha256:AAAA","browser_download_url":"https://github.com/oluengo/wavestr/releases/download/v0.17.0/wavestr-0.17.0.apk"}
        ]"""
        val stable = """{"tag_name":"v0.17.0","html_url":"https://github.com/oluengo/wavestr/releases/tag/v0.17.0","assets":$assets}"""
        val r = (UpdateChecker({ HttpReply(200, stable) }).check("0.16.1", false) as CheckResult.NewVersion).release
        assertEquals("https://github.com/oluengo/wavestr/releases/download/v0.17.0/wavestr-0.17.0.apk", r.apkUrl)
        assertEquals(4_400_000L, r.apkSize)
        assertEquals("aaaa", r.apkSha256)
        val beta = """{"tag_name":"wavestr-beta","name":"Wavestr Beta 0.17.0-beta.200","html_url":"x","assets":$assets}"""
        val b = (UpdateChecker({ HttpReply(200, beta) }).check("0.16.1-beta.152", true) as CheckResult.NewVersion).release
        assertEquals("https://github.com/oluengo/wavestr/releases/download/wavestr-beta/wavestr-beta-0.17.0-beta.200.apk", b.apkUrl)
        assertEquals("bbbb", b.apkSha256)
        // Un APK de otro sitio no vale.
        val foreign = """{"tag_name":"v0.17.0","html_url":"x","assets":[{"name":"wavestr-0.17.0.apk","browser_download_url":"https://evil.example/wavestr-0.17.0.apk"}]}"""
        assertNull((UpdateChecker({ HttpReply(200, foreign) }).check("0.16.1", false) as CheckResult.NewVersion).release.apkUrl)
    }
}
