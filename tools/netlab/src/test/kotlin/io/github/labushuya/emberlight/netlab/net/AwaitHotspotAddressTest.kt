package io.github.labushuya.emberlight.netlab.net

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AwaitHotspotAddressTest {
    private val address = AddressCandidate("wlan2", "192.168.50.7")

    @Test
    fun lateAddressIsFound() =
        runTest {
            val found = awaitHotspotAddress { address.takeIf { currentTime >= 1_000 } }
            assertEquals(address, found)
            assertEquals(1_000, currentTime)
        }

    @Test
    fun missingAddressEndsAfterTimeout() =
        runTest {
            assertNull(awaitHotspotAddress { null })
            assertEquals(ADDRESS_TIMEOUT_MS, currentTime)
        }

    @Test
    fun cancellationStopsPolling() =
        runTest {
            var reads = 0
            val job =
                async {
                    awaitHotspotAddress {
                        reads++
                        null
                    }
                }
            advanceTimeBy(600)
            runCurrent()
            job.cancel()
            val before = reads
            advanceTimeBy(5_000)
            assertEquals(before, reads)
            assertTrue(job.isCancelled)
        }
}
