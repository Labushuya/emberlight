package io.github.labushuya.emberlight.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.util.zip.ZipFile

/**
 * Prüfung der Lizenzliste im fertigen Release-APK (ADR 0020). Die App lädt `raw/aboutlibraries` nur über den Namen zur
 * Laufzeit. R8 darf die Ressource deshalb entfernen. Dann zeigt „Über & Lizenzen“ im Release nur einen Hinweis.
 *
 * Geprüft wird der Inhalt und nicht der Dateiname, weil Resource-Path-Shortening den Pfad im APK verkürzt. Die Liste gilt als
 * vorhanden, wenn ein Eintrag des APK mit dem JSON-Kopf der Bibliotheksliste beginnt und mindestens eine Bibliothek nennt.
 * Eine leere Liste (`"libraries":[]`) gilt als fehlend.
 */
object ReleaseLicenseGuard {
    /** Zahl der Bytes je Eintrag, die geprüft werden. Der Kopf der Liste steht am Anfang der Datei. */
    const val HEAD_BYTES = 512

    private val listHead = Regex("""\A\s*\{\s*"libraries"\s*:\s*\[\s*\{\s*"uniqueId"\s*:""")

    /** Prüft den Kopf eines Eintrags auf den Anfang einer nicht leeren Bibliotheksliste. */
    fun hasLicenseList(head: String): Boolean = listHead.containsMatchIn(head)

    /**
     * Liest die ersten [HEAD_BYTES] Bytes jedes Eintrags und sucht die Liste. Gibt den Namen des Eintrags zurück,
     * sonst `null`.
     */
    fun findLicenseListEntry(apk: java.io.File): String? =
        ZipFile(apk).use { zip ->
            zip
                .entries()
                .asSequence()
                .filter { !it.isDirectory }
                .firstOrNull { entry ->
                    val head = zip.getInputStream(entry).use { it.readNBytes(HEAD_BYTES) }
                    hasLicenseList(String(head, Charsets.UTF_8))
                }?.name
        }
}

/** Bricht ab, wenn das Release-APK keine Lizenzliste oder nur eine leere enthält. */
abstract class CheckReleaseLicenseListTask : DefaultTask() {
    /** Ausgabeverzeichnis der APK-Artefakte der Release-Variante. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apkDirectory: DirectoryProperty

    @TaskAction
    fun check() {
        val apks =
            apkDirectory
                .get()
                .asFile
                .listFiles { file -> file.isFile && file.name.endsWith(".apk") }
                .orEmpty()
        if (apks.size != 1) {
            throw GradleException(
                "Erwartet genau eine Release-APK in ${apkDirectory.get().asFile}, gefunden: ${apks.size}.",
            )
        }
        if (ReleaseLicenseGuard.findLicenseListEntry(apks.single()) == null) {
            throw GradleException(
                "Die Release-APK enthält keine Lizenzliste (raw/aboutlibraries) oder nur eine leere. " +
                    "Der Bildschirm „Über & Lizenzen“ wäre im Release leer. " +
                    "Siehe docs/adr/0020-lizenzhinweise-in-der-app.md und die Keep-Datei app/src/main/res/raw/keep.xml.",
            )
        }
    }
}
