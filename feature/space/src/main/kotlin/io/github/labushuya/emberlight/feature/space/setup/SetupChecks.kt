package io.github.labushuya.emberlight.feature.space.setup

/** Die Punkte der Einrichtung (Mockup Abschnitt 3, ADR 0012, ADR 0017). Die Reihenfolge ist die der Anzeige. */
enum class CheckKind {
    NOTIFICATIONS,
    LOCAL_NETWORK,
    HOTSPOT_PERMISSION,
    LOCATION_SERVICE,
    BATTERY,
    OEM_BACKGROUND,
    BACKGROUND_RESTRICTED,
    CHARGER,
}

/** Status eines Punktes. [CONFIRMED] und [NOT_CHECKABLE] gehören zur Hersteller-Freigabe, die sich nicht abfragen lässt. */
enum class CheckStatus {
    MET,
    OPEN,
    DENIED,

    /** Nicht erteilt, keine Begründung mehr: ob das System noch fragt, ist nicht zu unterscheiden. */
    NOT_ALLOWED,
    CONFIRMED,
    NOT_CHECKABLE,
    INFO,
}

/** Ein Punkt mit Status. [required] bedeutet: ohne diesen Punkt startet der Space nicht. */
data class SetupItem(
    val kind: CheckKind,
    val status: CheckStatus,
    val required: Boolean,
)

/** Schranke vor dem Start: Pflicht-Punkte blockieren, Empfohlene lassen sich mit „Trotzdem starten“ überspringen. */
data class StartGate(
    val blocked: Boolean,
    val recommendedOpen: List<CheckKind>,
)

/**
 * Was die Prüfung vom Gerät braucht. Die Android-Umsetzung steht in [AndroidSetupEnvironment]. Tests setzen die Werte
 * direkt.
 */
interface SetupEnvironment {
    /** `Build.VERSION.SDK_INT` des Geräts. */
    val sdkInt: Int

    /** `targetSdkVersion` der App. */
    val targetSdk: Int

    val notificationsGranted: Boolean
    val localNetworkGranted: Boolean
    val batteryIgnored: Boolean
    val backgroundRestricted: Boolean
    val standbyRestricted: Boolean
    val oemConfirmed: Boolean

    /**
     * `true`, wenn das System die Anfrage für diese Berechtigung schon mit „abgelehnt“ beantwortet hat.
     * Der Start des Dialogs zählt nicht: ohne Antwort ist es „offen“, egal was [canAskAgain] sagt.
     */
    fun wasDenied(permission: String): Boolean

    /** `false`, wenn das Gerät keinen eigenen Hotspot öffnen kann. */
    val hotspotSupported: Boolean get() = true

    /** Alle Berechtigungen aus [SetupPermissions.hotspot] sind erteilt. */
    val hotspotPermissionGranted: Boolean get() = true

    /** Der Standort ist im System eingeschaltet. Bis API 32 öffnet Android sonst keinen Hotspot. */
    val locationEnabled: Boolean get() = true

    /** `true`, wenn Android eine erneute Anfrage zeigt (Begründung nötig). `false` nach „Nicht mehr fragen“. */
    fun canAskAgain(permission: String): Boolean
}

/** Schlüssel der Berechtigungen, die die Einrichtung prüft. */
object SetupPermissions {
    const val NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"
    const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

    /** Ab dieser API braucht die Benachrichtigung eine Laufzeit-Erlaubnis. */
    const val NOTIFICATIONS_SDK = 33

    /** Ab dieser API (und mit targetSdk 37) gilt `ACCESS_LOCAL_NETWORK` zur Laufzeit. */
    const val LOCAL_NETWORK_SDK = 37

    const val FINE_LOCATION = "android.permission.ACCESS_FINE_LOCATION"
    const val COARSE_LOCATION = "android.permission.ACCESS_COARSE_LOCATION"
    const val NEARBY_WIFI = "android.permission.NEARBY_WIFI_DEVICES"

    /** Ab dieser API ersetzt `NEARBY_WIFI_DEVICES` den Standort für den Hotspot. */
    const val NEARBY_WIFI_SDK = 33

    /** Berechtigungen für den Hotspot je API-Stand. Ab API 31 lässt sich der genaue Standort nur mit dem ungefähren anfragen. */
    fun hotspot(sdkInt: Int): List<String> =
        if (sdkInt >= NEARBY_WIFI_SDK) listOf(NEARBY_WIFI) else listOf(FINE_LOCATION, COARSE_LOCATION)
}

/** Auswertung der Einrichtung. Ohne Android, reine Logik. */
object SetupChecks {
    fun items(env: SetupEnvironment): List<SetupItem> =
        buildList {
            add(SetupItem(CheckKind.NOTIFICATIONS, notifications(env), required = false))
            if (localNetworkApplies(env)) {
                add(SetupItem(CheckKind.LOCAL_NETWORK, localNetwork(env), required = true))
            }
            addAll(hotspotItems(env))
            add(
                SetupItem(
                    CheckKind.BATTERY,
                    if (env.batteryIgnored) CheckStatus.MET else CheckStatus.OPEN,
                    required = false,
                ),
            )
            add(
                SetupItem(
                    CheckKind.OEM_BACKGROUND,
                    if (env.oemConfirmed) CheckStatus.CONFIRMED else CheckStatus.OPEN,
                    required = false,
                ),
            )
            if (env.backgroundRestricted || env.standbyRestricted) {
                add(SetupItem(CheckKind.BACKGROUND_RESTRICTED, CheckStatus.OPEN, required = false))
            }
            add(SetupItem(CheckKind.CHARGER, CheckStatus.INFO, required = false))
        }

    /** Was für den Hotspot fehlt: Berechtigung, bis API 32 auch der eingeschaltete Standort. Leer, wenn alles da ist. */
    fun missingForHotspot(env: SetupEnvironment): Set<CheckKind> =
        hotspotItems(env).filter { it.status != CheckStatus.MET }.map { it.kind }.toSet()

    private fun hotspotItems(env: SetupEnvironment): List<SetupItem> =
        buildList {
            val permission = SetupPermissions.hotspot(env.sdkInt).first()
            add(
                SetupItem(
                    CheckKind.HOTSPOT_PERMISSION,
                    permission(env.hotspotPermissionGranted, permission, env),
                    required = true,
                ),
            )
            if (env.sdkInt < SetupPermissions.NEARBY_WIFI_SDK) {
                val status = if (env.locationEnabled) CheckStatus.MET else CheckStatus.OPEN
                add(SetupItem(CheckKind.LOCATION_SERVICE, status, required = true))
            }
        }

    /** Ob der Punkt „Lokales Netzwerk“ gilt. Vor API 37 oder mit älterem targetSdk ist er ausgeblendet (ADR 0012). */
    fun localNetworkApplies(env: SetupEnvironment): Boolean =
        env.sdkInt >= SetupPermissions.LOCAL_NETWORK_SDK && env.targetSdk >= SetupPermissions.LOCAL_NETWORK_SDK

    fun gate(items: List<SetupItem>): StartGate =
        StartGate(
            blocked = items.any { it.required && it.status != CheckStatus.MET },
            recommendedOpen =
                items
                    .filter { !it.required && it.status in OPEN_STATES }
                    .map { it.kind },
        )

    private fun notifications(env: SetupEnvironment): CheckStatus =
        if (env.sdkInt < SetupPermissions.NOTIFICATIONS_SDK) {
            CheckStatus.MET
        } else {
            permission(env.notificationsGranted, SetupPermissions.NOTIFICATIONS, env)
        }

    private fun localNetwork(env: SetupEnvironment): CheckStatus =
        permission(env.localNetworkGranted, SetupPermissions.LOCAL_NETWORK, env)

    /**
     * Erteilt, offen, abgelehnt oder nicht erlaubt. Abgelehnt nur mit Begründung (erneut fragbar),
     * sonst nicht erlaubt ohne Begründung ([canAskAgain] false, siehe ADR 0017).
     */
    private fun permission(
        granted: Boolean,
        permission: String,
        env: SetupEnvironment,
    ): CheckStatus =
        when {
            granted -> CheckStatus.MET
            !env.wasDenied(permission) -> CheckStatus.OPEN
            env.canAskAgain(permission) -> CheckStatus.DENIED
            else -> CheckStatus.NOT_ALLOWED
        }

    private val OPEN_STATES = setOf(CheckStatus.OPEN, CheckStatus.DENIED, CheckStatus.NOT_ALLOWED)
}
