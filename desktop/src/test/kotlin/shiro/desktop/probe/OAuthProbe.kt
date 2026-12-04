package shiro.desktop.probe

import eu.kanade.tachiyomi.data.social.matrix.RustMatrixClientFactory
import eu.kanade.tachiyomi.data.social.platform.MatrixStoreKeys
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import shiro.desktop.platform.DesktopAppDirectories
import java.nio.file.Files

@EnabledIfEnvironmentVariable(named = "SHIRO_PROBE", matches = "1")
class OAuthProbe {
    @Test
    fun probe() = runBlocking {
        val root = Files.createTempDirectory("probe").toFile()
        val dirs = DesktopAppDirectories(root.resolve("data"), root.resolve("cache"))
        val factory = RustMatrixClientFactory(dirs, MatrixStoreKeys { ByteArray(32) { 7 } })
        var t = System.currentTimeMillis()
        fun step(name: String) { val n = System.currentTimeMillis(); println("PROBE $name ${n - t} ms"); t = n }
        val client = withTimeout(60_000) { factory.create("https://matrix.org") }
        step("build")
        val details = withTimeout(60_000) { client.homeserverLoginDetails() }
        step("loginDetails oauth=${details.supportsOauthLogin()}")
        val data = withTimeout(90_000) {
            client.urlForOauth(
                oauthConfiguration = org.matrix.rustcomponents.sdk.OAuthConfiguration(
                    clientName = "Shiro",
                    redirectUri = "http://127.0.0.1:53111/oauth",
                    clientUri = "https://dipitmoun.workers.dev",
                    logoUri = null,
                    tosUri = null,
                    policyUri = null,
                    staticRegistrations = emptyMap(),
                ),
                prompt = org.matrix.rustcomponents.sdk.OAuthPrompt.Login,
                loginHint = null,
                deviceId = null,
                additionalScopes = null,
            )
        }
        step("urlForOauth " + data.loginUrl().take(80))
    }
}
