package io.github.labushuya.emberlight.debugserver

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.labushuya.emberlight.share.client.GuestTraceSwitch

/** Schaltet die Aufzeichnung der WLAN-Anfragen ein (`DEBUG_GUEST_DIAG`). Liegt nur in Debug und Benchmark. */
@Module
@InstallIn(SingletonComponent::class)
object DebugTraceModule {
    @Provides
    fun traceSwitch(): GuestTraceSwitch = GuestTraceSwitch()
}
