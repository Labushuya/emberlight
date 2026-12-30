package io.github.labushuya.emberlight.share.space

import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes

/** Verstoß gegen die Pfadregeln des Space-Speichers. Wird wie ein ungültiger Argumentwert behandelt. */
class UnsafeStoragePathException(
    message: String,
) : IllegalArgumentException(message)

/**
 * Dateiablage eines Space unter `<spacesDir>/<spaceId>/` (ADR 0013, Speicher). Alle Zugriffe laufen über diese Klasse.
 *
 * Namen kommen nie vom Client. Gespeichert wird unter dem SHA-256 des Inhalts (inhaltsadressiert) oder unter einem
 * zufälligen Temp-Namen. Jeder Pfad wird geprüft: nur einfache Namen ohne Trennzeichen, keine Symlinks auf jeder
 * Ebene, das Ergebnis liegt unterhalb der Space-Wurzel.
 *
 * Dateien und Ordner können jederzeit verschwinden, weil parallel ein Medium, ein Teilnehmer oder der Space gelöscht
 * wird. Zwischen einer Prüfung und dem Zugriff gilt das als „nicht vorhanden“, nie als Fehler.
 */
class SpaceStorage internal constructor(
    spacesDir: File,
    val spaceId: SpaceId,
    /** Nur für Tests: läuft unmittelbar vor dem Auflösen eines Pfads und erzwingt so die Reihenfolge eines Wettlaufs. */
    internal var beforeRealPath: (Path) -> Unit,
) {
    constructor(spacesDir: File, spaceId: SpaceId) : this(spacesDir, spaceId, {})

    private val base: Path = spacesDir.toPath().toAbsolutePath().normalize()
    private val directory: Path = base.resolve(spaceId.value)
    private val realRoot: Path

    init {
        try {
            Files.createDirectories(directory)
        } catch (raced: FileAlreadyExistsException) {
            // createDirectories meldet das auch, wenn der Ordner zwischen Anlegen und Nachsehen wieder verschwand.
            if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) throw raced
        }
        rejectSymlinks(directory)
        beforeRealPath(directory)
        realRoot =
            try {
                directory.toRealPath()
            } catch (gone: NoSuchFileException) {
                // Der Space wird gerade gelöscht. Seine Dateien gelten damit als nicht vorhanden.
                base.toRealPath().resolve(spaceId.value)
            }
    }

    /** Neuer Temp-Name im Space-Verzeichnis. Die Datei liegt noch nicht vor. */
    fun newTempPath(): Path = resolveName("$TEMP_PREFIX${OpaqueId.generate()}$TEMP_SUFFIX")

    /** Pfad eines inhaltsadressierten Objekts. [sha256Hex] muss ein Hash in Kleinbuchstaben sein. */
    fun contentPath(sha256Hex: String): Path {
        require(SHA256_HEX.matches(sha256Hex)) { "Ungültiger Hash." }
        return resolveName(sha256Hex)
    }

    /** Bytes eines angefangenen Uploads in Stücken (ADR 0026). */
    fun partialPath(id: String): Path = resolveName("$PARTIAL_PREFIX$id$TEMP_SUFFIX")

    /** Angaben zu einem angefangenen Upload. */
    fun partialMetaPath(id: String): Path = resolveName("$PARTIAL_PREFIX$id$META_SUFFIX")

    /** IDs aller Dateien angefangener Uploads, auch unvollständiger Paare. */
    fun partialIds(): Set<String> {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return emptySet()
        return namesIn(directory)
            .filter { it.startsWith(PARTIAL_PREFIX) }
            .map { it.removePrefix(PARTIAL_PREFIX).substringBeforeLast('.') }
            .toSet()
    }

    /**
     * Prüft einen einfachen Namen und liefert seinen Pfad. Namen mit Trennzeichen, `..` oder führendem Punkt sind
     * ungültig. Symlinks auf dem Weg oder als Ziel werden abgewiesen.
     */
    fun resolveName(name: String): Path {
        if (!SIMPLE_NAME.matches(name)) throw UnsafeStoragePathException("Ungültiger Dateiname im Space-Speicher.")
        val candidate = directory.resolve(name).normalize()
        rejectSymlinks(candidate)
        requireInside(candidate, realRoot)
        return candidate
    }

    /**
     * Ein vorhandenes Ziel muss nach dem Auflösen direkt in [realParent] liegen. Fehlt es, auch erst seit eben, gibt es
     * nichts zu prüfen. Ein Symlink ins Leere bleibt abgewiesen.
     */
    private fun requireInside(
        candidate: Path,
        realParent: Path,
    ) {
        if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) return
        beforeRealPath(candidate)
        val real =
            try {
                candidate.toRealPath()
            } catch (gone: NoSuchFileException) {
                if (Files.isSymbolicLink(candidate)) {
                    throw UnsafeStoragePathException("Symlink im Space-Speicher abgewiesen.")
                }
                return
            }
        if (real.parent != realParent) throw UnsafeStoragePathException("Ziel liegt außerhalb des Space-Speichers.")
    }

    /** Verschiebt atomar (ersetzt ein vorhandenes Ziel, das ohne Index-Eintrag liegt). */
    fun moveAtomically(
        from: Path,
        to: Path,
    ) {
        Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    /** Löscht eine Datei, falls vorhanden. Liefert `true`, wenn sie existierte. */
    fun deleteIfExists(path: Path): Boolean = Files.deleteIfExists(path)

    /**
     * Löscht Einträge des Space-Verzeichnisses, deren Name nicht in [keep] steht. Titelbilder ([COVER_PREFIX]) bleiben
     * unberührt, sie verwaltet [deleteCoversExcept]. Liefert die Anzahl der gelöschten Einträge.
     */
    fun deleteUnlisted(keep: Set<String>): Int =
        namesIn(directory)
            .filter { it !in keep && !it.startsWith(COVER_PREFIX) && it != PREVIEW_DIR }
            .count { name -> Files.deleteIfExists(directory.resolve(name)) }

    /**
     * Pfad einer Vorschau (`previews/<sha256>-<longEdge>.jpg`, ADR 0019). Legt den Unterordner bei Bedarf an. [sha256Hex]
     * ist der Hash des Originals, er muss in Kleinbuchstaben vorliegen.
     */
    fun previewPath(
        sha256Hex: String,
        longEdge: Int,
    ): Path {
        require(SHA256_HEX.matches(sha256Hex)) { "Ungültiger Hash." }
        return resolveIn(PREVIEW_DIR, previewFileName(sha256Hex, longEdge))
    }

    /** Pfad der Vorschau, sofern die Datei als reguläre Datei vorliegt. Sonst `null`. */
    fun existingPreview(
        sha256Hex: String,
        longEdge: Int,
    ): Path? {
        require(SHA256_HEX.matches(sha256Hex)) { "Ungültiger Hash." }
        if (!Files.isDirectory(directory.resolve(PREVIEW_DIR), LinkOption.NOFOLLOW_LINKS)) return null
        val path =
            try {
                resolveIn(PREVIEW_DIR, previewFileName(sha256Hex, longEdge), create = false)
            } catch (gone: NoSuchFileException) {
                // Der Vorschau-Ordner ging mit der letzten Vorschau.
                return null
            }
        return path.takeIf { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }
    }

    /**
     * Löscht die Vorschauen (320 px und 1600 px) eines Originals, falls vorhanden. Ist der Vorschau-Ordner danach leer,
     * verschwindet er auch. Lesen und Löschen legen keinen Ordner an.
     */
    fun deletePreviews(sha256Hex: String) {
        require(SHA256_HEX.matches(sha256Hex)) { "Ungültiger Hash." }
        val dir = directory.resolve(PREVIEW_DIR)
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return
        try {
            PREVIEW_EDGES.forEach { edge ->
                Files.deleteIfExists(resolveIn(PREVIEW_DIR, previewFileName(sha256Hex, edge), create = false))
            }
        } catch (gone: NoSuchFileException) {
            // Jemand anders hat den Ordner schon entfernt.
            return
        }
        if (namesIn(dir).isEmpty()) Files.deleteIfExists(dir)
    }

    /** Löscht Dateien im Vorschau-Ordner, die nicht in [keep] (Dateinamen) stehen. Liefert die Anzahl der gelöschten. */
    fun deletePreviewsExcept(keep: Set<String>): Int {
        val dir = directory.resolve(PREVIEW_DIR)
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return 0
        rejectSymlinks(dir)
        return namesIn(dir)
            .filter { it !in keep }
            .count { name -> Files.deleteIfExists(dir.resolve(name)) }
    }

    /**
     * Einfacher Name in einem Unterordner der Space-Wurzel. Dieselben Prüfungen wie in [resolveName]: keine
     * Trennzeichen, keine Symlinks auf dem Weg, das Ziel liegt im Unterordner.
     */
    private fun resolveIn(
        subdirectory: String,
        name: String,
        create: Boolean = true,
    ): Path {
        if (!SIMPLE_NAME.matches(name)) throw UnsafeStoragePathException("Ungültiger Dateiname im Space-Speicher.")
        val dir = directory.resolve(subdirectory)
        rejectSymlinks(dir)
        if (create) Files.createDirectories(dir)
        beforeRealPath(dir)
        val realDir = dir.toRealPath()
        val candidate = dir.resolve(name).normalize()
        rejectSymlinks(candidate)
        requireInside(candidate, realDir)
        return candidate
    }

    /** Pfad eines Titelbilds. [sha256Hex] muss ein Hash in Kleinbuchstaben sein. Titelbilder liegen getrennt von Medien. */
    fun coverPath(sha256Hex: String): Path {
        require(SHA256_HEX.matches(sha256Hex)) { "Ungültiger Hash." }
        return resolveName(COVER_PREFIX + sha256Hex)
    }

    /** Löscht alle Titelbilder außer den in [keepSha256] genannten. Liefert die Anzahl. */
    fun deleteCoversExcept(keepSha256: Set<String>): Int {
        val keepNames = keepSha256.map { COVER_PREFIX + it }.toSet()
        return namesIn(directory)
            .filter { it.startsWith(COVER_PREFIX) && it !in keepNames }
            .count { name -> Files.deleteIfExists(directory.resolve(name)) }
    }

    /**
     * Entfernt alles außer den Titelbildern: Medien, Vorschauen und Unterordner. Das Titelbild bleibt, weil der Eintrag
     * „Gelöscht“ es in der Liste zeigt (Paket 3.6c, ADR 0021). Idempotent.
     */
    fun deleteAllButCovers() {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return
        rejectSymlinks(directory)
        namesIn(directory)
            .filter { !it.startsWith(COVER_PREFIX) }
            .forEach { deleteTree(directory.resolve(it)) }
    }

    /** Entfernt den gesamten Speicher dieses Space, also alle Medien und Titelbilder samt Verzeichnis. */
    fun deleteEverything() {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return
        rejectSymlinks(directory)
        deleteTree(directory)
    }

    /** Namen in [dir]. Ist der Ordner inzwischen weg, ist er leer. */
    private fun namesIn(dir: Path): List<String> =
        try {
            Files.newDirectoryStream(dir).use { stream -> stream.map { it.fileName.toString() } }
        } catch (gone: NoSuchFileException) {
            emptyList()
        }

    /** Löscht [root] samt Inhalt, ohne Symlinks zu folgen. Was schon fehlt, gilt als gelöscht. */
    private fun deleteTree(root: Path) {
        Files.walkFileTree(
            root,
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(
                    file: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    Files.deleteIfExists(file)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(
                    file: Path,
                    exc: IOException,
                ): FileVisitResult {
                    if (exc !is NoSuchFileException) throw exc
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(
                    dir: Path,
                    exc: IOException?,
                ): FileVisitResult {
                    if (exc != null && exc !is NoSuchFileException) throw exc
                    Files.deleteIfExists(dir)
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }

    private fun rejectSymlinks(path: Path) {
        if (!path.startsWith(base)) throw UnsafeStoragePathException("Pfad liegt außerhalb des Speicher-Ordners.")
        var current: Path? = path
        while (current != null && current != base) {
            if (Files.isSymbolicLink(current)) throw UnsafeStoragePathException("Symlink im Space-Speicher abgewiesen.")
            current = current.parent
        }
    }

    companion object {
        const val TEMP_PREFIX = "tmp-"
        const val TEMP_SUFFIX = ".part"

        /** Präfix und Endung der Dateien angefangener Uploads (ADR 0026). */
        const val PARTIAL_PREFIX = "upload-"
        const val META_SUFFIX = ".meta"

        /** Präfix der Titelbilder (Paket 3.2). Medien tragen nur den Hash, Titelbilder dieses Präfix. */
        const val COVER_PREFIX = "cover-"

        /** Unterordner der Vorschauen (Paket 3.5a-2, ADR 0019). Liegt nur im App-internen Space-Speicher, nie in der Galerie und nie im Bild-Cache. */
        const val PREVIEW_DIR = "previews"

        /** Kantenlängen der Vorschau-Dateien: 320 px für Bilder und Videos, 1600 px für die HEIC-Ansicht. */
        val PREVIEW_EDGES = listOf(320, 1600)

        /** Dateiname einer Vorschau. Der Hash ist der des Originals, daher gehört jede Datei zu genau einem Medium. */
        fun previewFileName(
            sha256Hex: String,
            longEdge: Int,
        ): String = "$sha256Hex-$longEdge.jpg"

        private val SIMPLE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")
        private val SHA256_HEX = Regex("[0-9a-f]{64}")
    }
}
