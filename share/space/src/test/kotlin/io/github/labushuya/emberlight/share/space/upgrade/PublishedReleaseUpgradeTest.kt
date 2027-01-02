package io.github.labushuya.emberlight.share.space.upgrade

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.MediaId
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceVaults
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.participants.FakeInviteSecretCipher
import io.github.labushuya.emberlight.share.space.preview.FakePreviewRenderer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.security.MessageDigest

/**
 * Update-Installation über jede veröffentlichte Version mit Space-Daten: Die Datenbank wird mit dem Schema des Tags
 * angelegt und mit Beispieldaten in jeder Tabelle gefüllt, die Dateien liegen am damaligen Ort unter
 * `noBackupFilesDir/spaces`. Nach dem Öffnen mit dem heutigen Code muss jede alte Zeile in jeder alten Spalte
 * unverändert sein, und die Dateien müssen über die Vault erreichbar bleiben.
 *
 * `v0.1.0` und `v0.2.0` hatten keine Datenbank und keine Space-Dateien. Ihre gespeicherten Einstellungen prüft
 * `StoredGallerySettingsUpgradeTest` in `feature:gallery`.
 *
 * Das Schema je Tag ist aus den Entitäten des Tags abgeschrieben. Es ändert sich nie. Kommt ein neuer Tag mit neuem
 * Schema dazu, kommt hier ein Eintrag dazu.
 */
@RunWith(RobolectricTestRunner::class)
class PublishedReleaseUpgradeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private var database: SpacesDatabase? = null

    @After
    fun close() {
        database?.close()
    }

    @Test
    fun updateFromVersion030Alpha1KeepsEverything() = assertUpdateKeepsEverything(schemaVersion = 7)

    @Test
    fun updateFromVersion030Alpha2KeepsEverything() = assertUpdateKeepsEverything(schemaVersion = 10)

    @Test
    fun updateFromVersion030Rc1KeepsEverything() = assertUpdateKeepsEverything(schemaVersion = 11)

    /** rc.2 hat dasselbe Schema wie rc.1. Der eigene Fall hält fest, dass auch dieser Tag abgedeckt ist. */
    @Test
    fun updateFromVersion030Rc2KeepsEverything() = assertUpdateKeepsEverything(schemaVersion = 11)

    /**
     * rc.2 mit einem noch laufenden Space: Die neue Version hat dessen Einladung nicht mehr lesbar, weil der Schlüssel
     * `emberlight.space.host.v1` fehlt. Die Einladung wird neu ausgestellt (ein gültiger QR-Code), die Medien bleiben.
     *
     * Der Name ist kürzer als zuvor. Ein Lauf mit dem alten, langen Namen brach einmal mit `SQLiteCantOpenDatabaseException`
     * ab, danach liefen fünf Läufe mit dem kürzeren Namen grün. Die Ursache ist nicht belegt. Vermutet wird die Pfadlänge
     * unter Windows (Robolectric-Testordner mit Methodenname und Zufallszahl), das ist nicht geprüft. Auf dem Gerät gilt
     * diese Grenze nicht.
     */
    @Test
    fun rc2SpaceResumesWithNewInviteAndKeepsMedia() {
        val spacesDir = File(context.noBackupFilesDir, "spaces").apply { mkdirs() }
        val databaseFile = File(spacesDir, "spaces.db")
        val spaceDir = File(spacesDir, SPACE).apply { mkdirs() }
        val content = "Foto eines laufenden Space aus rc.2".toByteArray()
        val sha = sha256(content)
        File(spaceDir, sha).writeBytes(content)
        SQLiteDatabase.openOrCreateDatabase(databaseFile, null).use { db ->
            createSchema(db, RC2_SCHEMA)
            insertSamples(db, RC2_SCHEMA, sha, content.size)
            // Ein laufender Space: aktiv, Ende in der Zukunft. Sonst würde der Start ihn als abgelaufen beenden.
            db.execSQL("UPDATE space SET status = 'ACTIVE', ended_at = NULL, expires_at = $FAR_FUTURE_MS")
            db.version = RC2_SCHEMA
        }

        val opened = SpacesDatabase.open(context, spacesDir).also { database = it }
        val cipher = FakeInviteSecretCipher().apply { keyLost = true }
        val vaults = SpaceVaults.create(opened, spacesDir, FakePreviewRenderer())
        try {
            runBlocking {
                val vault = vaults.vaultOf(SpaceId(SPACE), cipher)
                assertNotNull(vault)
                val invite = vault!!.ensureInvite()
                assertTrue(invite.renewed)
                assertTrue(vault.inviteMatches(invite.secret))
                assertNotNull("Medium ist nach dem Update nicht lesbar", vault.contentOf(MediaId(MEDIUM)))
            }
        } finally {
            vaults.close()
        }
        assertArrayEquals(content, File(spaceDir, sha).readBytes())
    }

    private fun assertUpdateKeepsEverything(schemaVersion: Int) {
        // Der Ort ist Teil des Vertrags mit bestehenden Installationen, deshalb steht er hier ausgeschrieben.
        val spacesDir = File(context.noBackupFilesDir, "spaces").apply { mkdirs() }
        assertEquals(spacesDir, SpacesDatabase.spacesDirectory(context))
        val databaseFile = File(spacesDir, "spaces.db")
        val spaceDir = File(spacesDir, SPACE).apply { mkdirs() }
        val content = "Inhalt eines Fotos aus Version $schemaVersion".toByteArray()
        val sha = sha256(content)
        val contentFile = File(spaceDir, sha).apply { writeBytes(content) }
        val coverFile = File(spaceDir, "cover-$sha").apply { writeBytes(content) }
        val previewFile =
            File(spaceDir, "previews/$sha-320.jpg").apply {
                parentFile?.mkdirs()
                writeBytes(content)
            }

        val before =
            SQLiteDatabase.openOrCreateDatabase(databaseFile, null).use { db ->
                createSchema(db, schemaVersion)
                insertSamples(db, schemaVersion, sha, content.size)
                db.version = schemaVersion
                tablesOf(db).associateWith { table ->
                    db.rawQuery("SELECT * FROM `$table` ORDER BY 1", null).use { rowsOf(it) }
                }
            }

        val opened = SpacesDatabase.open(context, spacesDir).also { database = it }
        val sqlite = opened.openHelper.writableDatabase

        before.forEach { (table, rows) ->
            val columns = rows.first().keys.joinToString { "`$it`" }
            val after = sqlite.query("SELECT $columns FROM `$table` ORDER BY 1").use { rowsOf(it) }
            assertEquals("Tabelle $table", rows, after)
        }

        // Der erste Zugriff räumt Dateien ohne Eintrag weg (Bereinigung beim Start). Das müssen die Dateien überstehen.
        val vaults = SpaceVaults.create(opened, spacesDir, FakePreviewRenderer())
        try {
            val found =
                runBlocking {
                    val vault = vaults.vaultOf(SpaceId(SPACE), FakeInviteSecretCipher())
                    assertNotNull(vault)
                    vault?.contentOf(MediaId(MEDIUM))
                }
            assertNotNull("Medium ist nach dem Update nicht lesbar", found)
        } finally {
            vaults.close()
        }
        assertArrayEquals(content, contentFile.readBytes())
        assertArrayEquals(content, coverFile.readBytes())
        assertArrayEquals(content, previewFile.readBytes())
    }

    private fun tablesOf(db: SQLiteDatabase): List<String> =
        db
            .rawQuery(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' " +
                    "AND name NOT LIKE 'android_%'",
                null,
            ).use { cursor ->
                generateSequence { if (cursor.moveToNext()) cursor.getString(0) else null }.toList()
            }

    private fun rowsOf(cursor: Cursor): List<Map<String, String?>> =
        generateSequence {
            if (!cursor.moveToNext()) return@generateSequence null
            (0 until cursor.columnCount).associate { index ->
                cursor.getColumnName(index) to
                    when (cursor.getType(index)) {
                        Cursor.FIELD_TYPE_NULL -> null
                        Cursor.FIELD_TYPE_BLOB -> cursor.getBlob(index).contentToString()
                        else -> cursor.getString(index)
                    }
            }
        }.toList()

    private fun createSchema(
        db: SQLiteDatabase,
        version: Int,
    ) {
        val reasons = if (version >= 8) "`preview_reason` TEXT, `view_reason` TEXT, " else ""
        val retention =
            if (version >= 10) {
                "`retention_until` INTEGER, `retention_reminded_for` INTEGER, " +
                    "`purging` INTEGER NOT NULL DEFAULT 0, `deleted_at` INTEGER, "
            } else {
                ""
            }
        db.execSQL(
            "CREATE TABLE `participant` (`id` TEXT NOT NULL, `space_id` TEXT NOT NULL DEFAULT '', " +
                "`display_name` TEXT NOT NULL, `name_key` TEXT NOT NULL DEFAULT '', `role` TEXT NOT NULL, " +
                "`token_hash` TEXT NOT NULL, `created_at` INTEGER NOT NULL DEFAULT 0, `revoked_at` INTEGER, " +
                "PRIMARY KEY(`id`))",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX `index_participant_space_id_name_key` ON `participant` (`space_id`, `name_key`)",
        )
        db.execSQL(
            "CREATE TABLE `media` (`id` TEXT NOT NULL, `space_id` TEXT NOT NULL, `sha256` TEXT NOT NULL, " +
                "`mime` TEXT NOT NULL, `size_bytes` INTEGER NOT NULL, `original_name` TEXT NOT NULL, " +
                "`uploader_id` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `state` TEXT NOT NULL, " +
                "`location_kept` INTEGER NOT NULL DEFAULT 0, `processing_version` INTEGER NOT NULL DEFAULT 0, " +
                "`preview_state` TEXT, `view_state` TEXT, `video_codec` TEXT, $reasons" +
                "`preview_bytes` INTEGER NOT NULL DEFAULT 0, `view_bytes` INTEGER NOT NULL DEFAULT 0, " +
                "PRIMARY KEY(`id`))",
        )
        db.execSQL("CREATE UNIQUE INDEX `index_media_space_id_sha256` ON `media` (`space_id`, `sha256`)")
        db.execSQL(
            "CREATE INDEX `index_media_space_id_created_at_id` ON `media` (`space_id`, `created_at`, `id`)",
        )
        db.execSQL(
            "CREATE TABLE `space` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `color_index` INTEGER NOT NULL, " +
                "`cover_sha256` TEXT, `lifetime_preset` TEXT, `lifetime_until` INTEGER, " +
                "`retention_days` INTEGER NOT NULL, `storage_limit_bytes` INTEGER NOT NULL, " +
                "`status` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "`started_at` INTEGER, `expires_at` INTEGER, `ended_at` INTEGER, `invite_hash` TEXT, " +
                "`invite_created_at` INTEGER, `invite_rotated_at` INTEGER, `port` INTEGER, " +
                "`invite_ciphertext` BLOB, `invite_iv` BLOB, $retention PRIMARY KEY(`id`))",
        )
        db.execSQL(
            "CREATE TABLE `pause_event` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `space_id` TEXT NOT NULL, " +
                "`started_at` INTEGER NOT NULL, `duration_ms` INTEGER NOT NULL, `deep_sleep_ms` INTEGER NOT NULL, " +
                "`acknowledged` INTEGER NOT NULL DEFAULT 0)",
        )
        db.execSQL(
            "CREATE INDEX `index_pause_event_space_id_started_at` ON `pause_event` (`space_id`, `started_at`)",
        )
        if (version >= 11) {
            db.execSQL(
                "CREATE TABLE `space_export` (`space_id` TEXT NOT NULL, `folder_name` TEXT NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, PRIMARY KEY(`space_id`))",
            )
            db.execSQL(
                "CREATE TABLE `export_media` (`media_id` TEXT NOT NULL, `space_id` TEXT NOT NULL, " +
                    "`target_name` TEXT NOT NULL, `target_uri` TEXT NOT NULL, `exported_at` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`media_id`))",
            )
        }
    }

    private fun insertSamples(
        db: SQLiteDatabase,
        version: Int,
        sha: String,
        size: Int,
    ) {
        db.execSQL(
            "INSERT INTO space (id, name, color_index, cover_sha256, lifetime_preset, lifetime_until, " +
                "retention_days, storage_limit_bytes, status, created_at, updated_at, started_at, expires_at, " +
                "ended_at, invite_hash, invite_created_at, invite_rotated_at, port, invite_ciphertext, invite_iv) " +
                "VALUES ('$SPACE', 'Sommerfest', 3, '$sha', 'ONE_DAY', NULL, 7, 5368709120, 'ENDED', 1000, 2000, " +
                "1100, 1900, 1900, 'hash', 1100, 1200, 41234, X'0102', X'0304')",
        )
        db.execSQL(
            "INSERT INTO participant (id, space_id, display_name, name_key, role, token_hash, created_at, " +
                "revoked_at) VALUES ('$HOST', '$SPACE', 'Gastgeber', 'gastgeber', 'HOST', 'h', 1100, NULL), " +
                "('$GUEST', '$SPACE', 'Alex', '#revoked:$GUEST', 'GUEST', 'g', 1200, 1500)",
        )
        db.execSQL(
            "INSERT INTO media (id, space_id, sha256, mime, size_bytes, original_name, uploader_id, created_at, " +
                "state, location_kept, processing_version, preview_state, preview_bytes) VALUES ('$MEDIUM', " +
                "'$SPACE', '$sha', 'image/jpeg', $size, 'strand.jpg', '$GUEST', 1300, 'READY', 1, 2, 'READY', $size)",
        )
        db.execSQL(
            "INSERT INTO pause_event (space_id, started_at, duration_ms, deep_sleep_ms, acknowledged) " +
                "VALUES ('$SPACE', 1400, 60000, 1000, 1)",
        )
        if (version >= 10) {
            db.execSQL("UPDATE space SET retention_until = 9000, retention_reminded_for = 8000, purging = 0")
        }
        if (version >= 11) {
            db.execSQL("INSERT INTO space_export VALUES ('$SPACE', 'Sommerfest', 1800)")
            db.execSQL(
                "INSERT INTO export_media VALUES ('$MEDIUM', '$SPACE', 'strand.jpg', " +
                    "'content://media/external/images/media/5', 1800)",
            )
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val SPACE = "AAAAAAAAAAAAAAAAAAAAAA"
        const val MEDIUM = "BAAAAAAAAAAAAAAAAAAAAA"
        const val RC2_SCHEMA = 11
        const val FAR_FUTURE_MS = 4_102_444_800_000L
        const val HOST = "CAAAAAAAAAAAAAAAAAAAAA"
        const val GUEST = "DAAAAAAAAAAAAAAAAAAAAA"
    }
}
