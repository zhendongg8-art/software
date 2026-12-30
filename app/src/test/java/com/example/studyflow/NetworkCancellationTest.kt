package com.example.studyflow

import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkCancellationTest {
    @Test(timeout = 5000)
    fun cancellingARequestDisconnectsItsBlockedConnection() = runBlocking {
        val started = CountDownLatch(1)
        val disconnected = CountDownLatch(1)
        val connection = object : HttpURLConnection(URL("https://example.test")) {
            override fun connect() = Unit
            override fun usingProxy() = false
            override fun disconnect() { disconnected.countDown() }
        }
        val request = launch(Dispatchers.IO) {
            val watcher = connection.disconnectOnCancellation()
            try {
                started.countDown()
                disconnected.await()
            } finally {
                watcher.cancel()
            }
        }
        try {
            assertTrue("request did not start", started.await(2, TimeUnit.SECONDS))
            request.cancelAndJoin()
            assertTrue("cancel did not disconnect the connection", disconnected.count == 0L)
        } finally {
            connection.disconnect()
            request.cancelAndJoin()
        }
    }
}
