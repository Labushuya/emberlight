package io.github.labushuya.emberlight.share.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Wächter (ADR 0028): Ein Server entsteht und bindet nur an einer Stelle, und dort steht die WLAN-Prüfung. Wer einen
 * zweiten Weg baut, muss hier vorbei.
 */
class WifiGateGuardTest {
    private val sources =
        File("src/main/kotlin")
            .walkTopDown()
            .filter { it.extension == "kt" }
            .associate { it.name to it.readText().replace("\r\n", "\n") }

    @Test
    fun aServerIsBoundOnlyBehindTheWifiCheck() {
        val calls = sources.flatMap { (name, text) -> Regex("""[sS]erver\.start\(""").findAll(text).map { name } }
        assertEquals(listOf("SpaceRunner.kt"), calls)

        val bind = sources.getValue("SpaceRunner.kt").substringAfter("private suspend fun bind(")
        assertTrue(
            "Die Prüfung muss in bind() vor dem Start stehen.",
            bind.substringBefore("server.start(").contains("host.wifiVerdict(address) != WifiVerdict.Allowed"),
        )
    }

    @Test
    fun serversAreCreatedByTheServiceOnly() {
        val creators = sources.filterValues { Regex("""(?<!class )KtorLocalServer\(""").containsMatchIn(it) }.keys
        assertEquals(setOf("SpaceServerService.kt"), creators)
    }
}
