package com.tabletaide.ide.agent

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Runs the real transport against a local server. */
class SseTransportTest {
    private val release = CountDownLatch(1)
    private val executor = Executors.newCachedThreadPool()
    private var server: HttpServer? = null

    private fun serve(handler: (HttpExchange) -> Unit): Request {
        val started = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        started.executor = executor
        started.createContext("/") { handler(it) }
        started.start()
        server = started
        return Request.Builder().url("http://127.0.0.1:${started.address.port}/").build()
    }

    @After
    fun tearDown() {
        release.countDown()
        server?.stop(0)
        executor.shutdownNow()
    }

    private val chunk = "data: {\"choices\":[{\"delta\":{\"content\":\"hi\"}}]}\n\n"

    @Test
    fun retriesAnOverloadedServer_thenStreams() = runBlocking {
        val calls = AtomicInteger()
        val request = serve { http ->
            if (calls.incrementAndGet() == 1) {
                http.responseHeaders.add("retry-after", "0")
                http.sendResponseHeaders(529, -1)
            } else {
                val body = (chunk + "data: [DONE]\n\n").toByteArray()
                http.sendResponseHeaders(200, body.size.toLong())
                http.responseBody.write(body)
            }
            http.close()
        }
        val events = SseTransport.stream(OkHttpClient(), request, OpenAiStreamParser()).toList()
        assertEquals(listOf(StreamEvent.TextDelta("hi"), StreamEvent.Finished), events)
        assertEquals(2, calls.get())
    }

    @Test
    fun cancelling_unblocksAStalledStream() = runBlocking {
        val request = serve { http ->
            http.sendResponseHeaders(200, 0)
            http.responseBody.write(chunk.toByteArray())
            http.responseBody.flush()
            release.await(30, TimeUnit.SECONDS)
        }
        val first = CompletableDeferred<Unit>()
        val job = launch {
            SseTransport.stream(OkHttpClient(), request, OpenAiStreamParser()).collect { first.complete(Unit) }
        }
        withTimeout(5_000) { first.await() }
        withTimeout(3_000) { job.cancelAndJoin() }
    }
}
