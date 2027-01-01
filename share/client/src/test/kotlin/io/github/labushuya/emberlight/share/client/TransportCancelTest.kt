package io.github.labushuya.emberlight.share.client

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.URL
import java.security.cert.Certificate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/** Eine Verbindung, die auf die Antwort wartet, bis der Test oder [disconnect] sie freigibt. */
private class HangingConnection(
    url: URL,
    private val endsOnDisconnect: Boolean,
) : HttpsURLConnection(url) {
    val asked = CountDownLatch(1)
    val answer = CountDownLatch(1)

    @Volatile
    var disconnected = false

    override fun getResponseCode(): Int {
        asked.countDown()
        answer.await(HANG_SECONDS, TimeUnit.SECONDS)
        // So verhält sich das JDK, wenn ein anderer Thread mitten in der Anfrage trennt.
        throw NullPointerException("this.http is null")
    }

    override fun disconnect() {
        disconnected = true
        if (endsOnDisconnect) answer.countDown()
    }

    override fun connect() = Unit

    override fun usingProxy() = false

    override fun getCipherSuite() = ""

    override fun getLocalCertificates(): Array<Certificate> = emptyArray()

    override fun getServerCertificates(): Array<Certificate> = emptyArray()
}

private const val HANG_SECONDS = 60L

/** Ein Abbruch, etwa beim Verlust des Netzes, darf weder warten noch als fremder Fehler herauskommen. */
class TransportCancelTest {
    private var connection: HangingConnection? = null
    private val opened = CountDownLatch(1)

    private fun client(endsOnDisconnect: Boolean) =
        SpaceClient(
            { url ->
                HangingConnection(url, endsOnDisconnect).also {
                    connection = it
                    opened.countDown()
                }
            },
            "192.168.43.1",
            4443,
            "0".repeat(64),
            "token",
        )

    private fun cancelWhileHanging(
        endsOnDisconnect: Boolean,
        call: suspend SpaceClient.() -> Unit,
    ): Throwable? {
        var uncaught: Throwable? = null
        val handler = CoroutineExceptionHandler { _, failure -> uncaught = failure }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + handler)
        val client = client(endsOnDisconnect)
        val job: Job = scope.launch { client.call() }
        assertTrue(opened.await(5, TimeUnit.SECONDS))
        assertTrue(checkNotNull(connection).asked.await(5, TimeUnit.SECONDS))

        job.cancel()
        runBlocking { withTimeout(5_000) { job.join() } }
        return uncaught
    }

    @Test
    fun aRequestThatIgnoresDisconnectDoesNotDelayTheCancellation() {
        val uncaught = cancelWhileHanging(endsOnDisconnect = false) { me() }

        assertNull(uncaught)
        val hanging = checkNotNull(connection)
        // Getrennt wird trotzdem, die Anfrage selbst hängt noch.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!hanging.disconnected && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue(hanging.disconnected)
        hanging.answer.countDown()
    }

    @Test
    fun theErrorOfAnAbortedRequestStaysACancellation() {
        assertNull(cancelWhileHanging(endsOnDisconnect = true) { preview("a", ByteArrayOutputStream()) })
    }
}
