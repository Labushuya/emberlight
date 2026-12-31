package io.github.labushuya.emberlight.feature.space.setup

import org.junit.Assert.assertEquals
import org.junit.Test

/** Punkte der Einrichtung für den eigenen Hotspot je Android-Stand (Paket 4.2). */
class HotspotSetupChecksTest {
    private class Device(
        override val sdkInt: Int,
        override val hotspotPermissionGranted: Boolean = false,
        override val locationEnabled: Boolean = false,
        private val denied: Boolean = false,
        private val askAgain: Boolean = true,
    ) : SetupEnvironment {
        override val targetSdk = 37
        override val notificationsGranted = true
        override val localNetworkGranted = true
        override val batteryIgnored = true
        override val backgroundRestricted = false
        override val standbyRestricted = false
        override val oemConfirmed = true

        override fun wasDenied(permission: String) = denied

        override fun canAskAgain(permission: String) = askAgain
    }

    private fun status(
        device: Device,
        kind: CheckKind,
    ) = SetupChecks.items(device).firstOrNull { it.kind == kind }?.status

    @Test
    fun upToApi32TheLocationIsNeededAndSwitchedOn() {
        assertEquals(
            listOf(SetupPermissions.FINE_LOCATION, SetupPermissions.COARSE_LOCATION),
            SetupPermissions.hotspot(32),
        )
        assertEquals(CheckStatus.OPEN, status(Device(sdkInt = 29), CheckKind.HOTSPOT_PERMISSION))
        assertEquals(CheckStatus.OPEN, status(Device(sdkInt = 29), CheckKind.LOCATION_SERVICE))
    }

    @Test
    fun fromApi33OnlyNearbyDevicesIsNeeded() {
        assertEquals(listOf(SetupPermissions.NEARBY_WIFI), SetupPermissions.hotspot(33))
        assertEquals(null, status(Device(sdkInt = 33), CheckKind.LOCATION_SERVICE))
    }

    @Test
    fun denialAndNotAllowedAreToldApart() {
        val once = Device(sdkInt = 34, denied = true)
        val permanently = Device(sdkInt = 34, denied = true, askAgain = false)

        assertEquals(CheckStatus.DENIED, status(once, CheckKind.HOTSPOT_PERMISSION))
        assertEquals(CheckStatus.NOT_ALLOWED, status(permanently, CheckKind.HOTSPOT_PERMISSION))
    }

    @Test
    fun aPermissionWithoutAnAnswerIsOpenEvenIfTheSystemGivesNoRationale() {
        // „Keine Begründung“ heißt bei Android auch: noch nie gefragt. Ohne Antwort des Systems ist das offen, nicht dauerhaft.
        val neverAnswered = Device(sdkInt = 34, denied = false, askAgain = false)

        assertEquals(CheckStatus.OPEN, status(neverAnswered, CheckKind.HOTSPOT_PERMISSION))
    }

    @Test
    fun onlyTheMissingPartsAreNamed() {
        fun missing(device: Device) = SetupChecks.missingForHotspot(device)

        assertEquals(setOf(CheckKind.HOTSPOT_PERMISSION), missing(Device(sdkInt = 31, locationEnabled = true)))
        assertEquals(setOf(CheckKind.LOCATION_SERVICE), missing(Device(sdkInt = 31, hotspotPermissionGranted = true)))
        assertEquals(setOf(CheckKind.HOTSPOT_PERMISSION, CheckKind.LOCATION_SERVICE), missing(Device(sdkInt = 31)))
        // Ab API 33 spielt der Standort keine Rolle.
        assertEquals(setOf(CheckKind.HOTSPOT_PERMISSION), missing(Device(sdkInt = 34)))
        assertEquals(emptySet<CheckKind>(), missing(Device(sdkInt = 34, hotspotPermissionGranted = true)))
    }
}
