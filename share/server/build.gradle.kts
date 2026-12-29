plugins {
    id("emberlight.android.library")
    id("emberlight.server.isolation")
    id("emberlight.serialization")
}

android {
    defaultConfig {
        // Keep-Regeln, die mit dem Server in jede App wandern (R8, ADR 0012). Nur die nötigen dontwarn-Zeilen.
        consumerProguardFiles("consumer-rules.pro")
        // Nur für die Geräteprobe zu TLS mit dem Keystore (ADR 0029, src/androidTest). `check` baut sie nicht.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}

dependencies {
    // Space-Domäne und Speicher (ADR 0014). Der Server ruft nur deren öffentliche Typen auf.
    implementation(project(":share:space"))
    // Hotspot des Gastgebers (Paket 4.2). Seine Typen stehen im Zustand des Betriebs, den die Oberfläche liest.
    api(project(":share:network"))
    // Eingebetteter Server (ADR 0012, ADR 0013). Nur CIO, keine weiteren Engines. partial-content für Range-Antworten.
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.partial.content)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.core.ktx)

    // Ende-zu-Ende: Client der Gast-App gegen den Server über TLS (ADR 0029). Nur Tests, der Server nutzt ihn nicht.
    testImplementation(project(":share:client"))
    androidTestImplementation(project(":share:client"))
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)

    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
    // Schließt die Datenbank in den Tests, die den Index selbst öffnen (Paket 3.3).
    testImplementation(libs.androidx.room.runtime)
}

// Browser-Tests der Gäste-Seite (ADR 0019, Paket 3.5a-3). Sie laufen als eigener Test-Task nach den Unit-Tests. In derselben
// JVM stören sie den Socket-Test „Gegenprobe“ (LingeringCloseSocketTest). Der Browserverkehr hinterlässt Verbindungen auf
// dem Loopback, die das Timing dieses Tests verändern. Ohne Chrome oder Node 22 überspringt der Test lokal, mit CI=true
// schlägt er fehl. `check` hängt den Task an.
afterEvaluate {
    val unitTests = tasks.named<Test>("testDebugUnitTest")
    unitTests.configure { exclude("**/GuestBrowserTest*") }
    val browserTests =
        tasks.register<Test>("browserTest") {
            group = "verification"
            description = "Browser-Tests der Gäste-Seite (Node und Chrome headless). Läuft nach den Unit-Tests."
            testClassesDirs = unitTests.get().testClassesDirs
            classpath = unitTests.get().classpath
            include("**/GuestBrowserTest*")
            mustRunAfter(unitTests)
            // Eingaben, die Node und der Server laden. Gradle kennt sie sonst nicht: Nach reinen JS-Änderungen würde der Task
            // UP-TO-DATE melden oder aus dem Cache kommen, ohne dass der Browser lief.
            inputs.dir(file("src/test/browser"))
            inputs.dir(file("src/main/assets/guest"))
            // Protokoll je Testdatei (überschrieben, nie gelöscht). Die Ausgabe des Tasks.
            val browserLog = layout.buildDirectory.dir("browser-test-log")
            outputs.dir(browserLog)
            systemProperty("emberlight.browserTestLog", browserLog.get().asFile.absolutePath)
            // Kein Cache-Treffer: Der Lauf hängt an Chrome, Node und der Uhr, und ein übersprungener Lauf zählt als Erfolg.
            // Ein Treffer würde einen Browser-Lauf vortäuschen, der nie stattfand.
            outputs.cacheIf { false }
        }
    tasks.named("check") { dependsOn(browserTests) }
}
