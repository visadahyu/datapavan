package org.visadahyu.datapavan.network.dns

import android.net.Network
import java.io.DataInputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Protocol
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The encrypted resolver's transport (W8, part 1) against local servers of the DNS lab's test certificates: DoT
 * answers, what goes over HTTP carries no User-Agent and no Accept-Encoding, a pin that matches none of the chain and a
 * certificate for another name are refused as tampering, a root the user added (an `AndroidCAStore` alias that is not
 * `system:`) is not trusted, and the tool's SOCKS5 proxy is asked for the destination by its address, with its
 * password. DoH and ODoH over OkHttp, against OkHttp's own test server with the lab's certificate, over HTTP/2 (W8's
 * fix round, review R-M4; the unit tests run OkHttp's JVM build of the same version, network/build.gradle.kts): the
 * request as it reaches the server, the answer, a 401, a body longer than a DNS message, the pins. Each exchange
 * carries its own pins, and nothing of it runs on the caller's thread.
 */
class ExchangerTest {
    private val certs = File("../../scripts/dnslab/certs")
    private val replies = ArrayBlockingQueue<Triple<Long, Int, ByteArray?>>(16)
    private val servers = mutableListOf<ServerSocket>()

    private val webServers = mutableListOf<MockWebServer>()

    @After
    fun closeServers() {
        servers.forEach { it.close() }
        webServers.forEach { it.close() }
    }

    private fun certificate(name: String): X509Certificate =
        File(certs, "$name.pem").inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate }

    /** A server's TLS context with the lab's certificate and key of [name]. */
    private fun tlsContext(name: String): SSLContext {
        val pem = File(certs, "$name.key").readText().lines().filter { !it.startsWith("-----") }.joinToString("")
        val key = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)))
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null) }
        store.setKeyEntry(name, key, CharArray(0), arrayOf(certificate(name), certificate("ca")))
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, CharArray(0)) }
        return SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
    }

    /** A TLS server socket on the loopback with the lab's certificate and key of [name]. */
    private fun tlsServer(name: String): SSLServerSocket =
        (tlsContext(name).serverSocketFactory.createServerSocket(0, 8, InetAddress.getLoopbackAddress()) as SSLServerSocket).also { servers += it }

    /** OkHttp's test server on the loopback, over TLS with the lab's DoH certificate, HTTP/2 first. */
    private fun webServer(): MockWebServer = MockWebServer().also { server ->
        webServers += server
        server.useHttps(tlsContext("doh").socketFactory)
        server.protocols = listOf(Protocol.HTTP_2, Protocol.HTTP_1_1)
        server.start(InetAddress.getLoopbackAddress(), 0)
    }

    private fun http(
        exchanger: Exchanger,
        ticket: Long,
        carry: Int,
        server: MockWebServer,
        pins: String = "",
        known: String = "127.0.0.1",
        name: String = "doh.dnslab.test",
    ) = exchanger.exchange(
        ticket, carry, "https://$name:${server.port}/dns-query", name, known, pins, "",
        ByteArray(0), ByteArray(0), query,
    )

    private fun reply() = replies.poll(10, TimeUnit.SECONDS) ?: error("no reply")

    private fun exchanger(trust: List<X509Certificate>) = Exchanger(
        object : Exchanger.Host {
            override fun protect(socket: Socket) = true
            override val network: Network? = null
            override val generation = 0
            override val extraRoots = emptyList<X509Certificate>()
        },
        replies = { ticket, outcome, body -> replies.put(Triple(ticket, outcome, body)) },
        android = { trust },
    )

    /** An exchanger whose network beneath has [route] as its proxy, for generation 0; [opened] counts the ways opened. */
    private fun exchanger(trust: List<X509Certificate>, route: ResolverProxy?, opened: () -> Unit = {}) = Exchanger(
        object : Exchanger.Host {
            override fun protect(socket: Socket) = true
            override val network: Network? = null
            override val generation = 0
            override val extraRoots = emptyList<X509Certificate>()
            override val resolverProxy = route
            override fun proxyWayOpened() = opened()
        },
        replies = { ticket, outcome, body -> replies.put(Triple(ticket, outcome, body)) },
        android = { trust },
    )

    /**
     * A proxy on the loopback that records each request's head in [seen]: [status] 200 opens a tunnel to the address
     * the `CONNECT` asked for and pipes it both ways; any other is answered and closed.
     */
    private fun connectProxy(seen: ArrayBlockingQueue<String>, status: Int, stall: Boolean = false, remap: (String) -> String = { it }): ServerSocket {
        val proxy = ServerSocket(0, 8, InetAddress.getLoopbackAddress()).also { servers += it }
        Thread {
            while (!proxy.isClosed) {
                val client = try {
                    proxy.accept()
                } catch (_: Exception) {
                    break
                }
                Thread {
                    try {
                        val head = ProxySocket.head(client.getInputStream())
                        seen.offer(head)
                        if (status != 200) {
                            client.getOutputStream().write("HTTP/1.1 $status No\r\n\r\n".toByteArray())
                            client.close()
                            return@Thread
                        }
                        val authority = head.substringAfter("CONNECT ").substringBefore(' ')
                        if (stall) {
                            // The tunnel is opened, and then nothing ever comes through it.
                            client.getOutputStream().write("HTTP/1.1 200 Connection established\r\n\r\n".toByteArray())
                            Thread.sleep(10_000)
                            client.close()
                            return@Thread
                        }
                        val target = Socket(remap(authority.substringBeforeLast(':')), authority.substringAfterLast(':').toInt())
                        client.getOutputStream().write("HTTP/1.1 200 Connection established\r\n\r\n".toByteArray())
                        Thread { runCatching { target.getInputStream().copyTo(client.getOutputStream()) }; runCatching { client.close() } }
                            .apply { isDaemon = true; start() }
                        runCatching { client.getInputStream().copyTo(target.getOutputStream()) }
                        runCatching { target.close() }
                    } catch (_: Exception) {
                        runCatching { client.close() }
                    }
                }.apply { isDaemon = true; start() }
            }
        }.apply { isDaemon = true; start() }
        return proxy
    }

    private fun route(proxy: ServerSocket, global: Boolean = false) = ResolverProxy(
        0,
        NetworkProxy.Setting("127.0.0.1", proxy.localPort, pac = false, exclusions = emptyList()),
        listOf(InetSocketAddress(InetAddress.getLoopbackAddress(), proxy.localPort)),
        global,
    )

    private val query = byteArrayOf(0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0) + "\u0005probe\u0006dnslab\u0004test\u0000".toByteArray() + byteArrayOf(0, 1, 0, 1)

    /** Answers each DoT query on [server] with the ID asked and one byte more, [count] times. */
    private fun serveDot(server: SSLServerSocket, count: Int) = Thread {
        try {
            server.accept().use { socket ->
                val input = DataInputStream(socket.getInputStream())
                val out = socket.getOutputStream()
                repeat(count) {
                    val length = input.readUnsignedShort()
                    val asked = ByteArray(length).also(input::readFully)
                    val answer = asked + byteArrayOf(7)
                    out.write(byteArrayOf((answer.size shr 8).toByte(), answer.size.toByte()) + answer)
                    out.flush()
                }
            }
        } catch (_: Exception) {
        }
    }.apply { isDaemon = true; start() }

    private fun dot(exchanger: Exchanger, ticket: Long, server: SSLServerSocket, pins: String = "") = exchanger.exchange(
        ticket, Exchanger.CARRY_DOT, "dot.dnslab.test:${server.localPort}", "dot.dnslab.test", "127.0.0.1", pins, "",
        ByteArray(0), ByteArray(0), query,
    )

    @Test
    fun whatGoesOverHttpCarriesNoUserAgentNorAcceptEncoding() {
        val asked = okhttp3.Request.Builder().url("https://doh.dnslab.test/dns-query")
            .header("User-Agent", "okhttp/5.5.1").header("Accept-Encoding", "gzip").header("Accept", Exchanger.DOH_TYPE).build()
        val bare = Exchanger.bare(asked)
        assertNull(bare.header("User-Agent"))
        assertNull(bare.header("Accept-Encoding"))
        assertEquals(Exchanger.DOH_TYPE, bare.header("Accept"))
    }

    @Test
    fun aPinThatMatchesNothingIsTampering() {
        val server = tlsServer("dot")
        serveDot(server, 1)
        val wrong = "sha256/" + Base64.getEncoder().encodeToString(ByteArray(32))
        dot(exchanger(listOf(certificate("ca"))), 2, server, wrong)
        val (_, outcome, body) = replies.poll(10, TimeUnit.SECONDS) ?: error("no reply")
        assertEquals(Exchanger.TAMPERED, outcome)
        assertNull(body)
        // The right pin, the CA's, passes.
        val again = tlsServer("dot")
        serveDot(again, 1)
        dot(exchanger(listOf(certificate("ca"))), 3, again, SystemTrust.pin(certificate("ca")))
        assertEquals(Exchanger.ANSWER, (replies.poll(10, TimeUnit.SECONDS) ?: error("no reply")).second)
    }

    @Test
    fun aRootTheUserAddedIsNotTrusted() {
        // AndroidCAStore as Android lays it out: the user's roots under `user:`, Android's under `system:`.
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null) }
        store.setCertificateEntry("user:lab", certificate("ca"))
        store.setCertificateEntry("system:other", certificate("relay"))
        val roots = SystemTrust.systemRoots(store)
        assertEquals(listOf(certificate("relay")), roots)
        assertFalse(SystemTrust.isSystem("user:lab"))
        assertTrue(SystemTrust.isSystem("system:other"))
        val server = tlsServer("dot")
        serveDot(server, 1)
        dot(exchanger(roots), 4, server)
        assertEquals(Exchanger.TAMPERED, (replies.poll(10, TimeUnit.SECONDS) ?: error("no reply")).second)
        // The same server, the lab's root trusted: it answers.
        val again = tlsServer("dot")
        serveDot(again, 1)
        dot(exchanger(listOf(certificate("ca"))), 5, again)
        assertEquals(Exchanger.ANSWER, (replies.poll(10, TimeUnit.SECONDS) ?: error("no reply")).second)
    }

    @Test
    fun aCertificateForAnotherNameIsRefused() {
        // The DoH server's certificate, offered where the DoT server's name is asked.
        val server = tlsServer("doh")
        serveDot(server, 1)
        dot(exchanger(listOf(certificate("ca"))), 8, server)
        assertEquals(Exchanger.TAMPERED, (replies.poll(10, TimeUnit.SECONDS) ?: error("no reply")).second)
    }

    @Test
    fun aNameIsNeverLookedUp() {
        assertNull(Exchanger.numeric("doh.dnslab.test"))
        assertEquals(InetAddress.getByName("192.0.2.1"), Exchanger.numeric("192.0.2.1"))
        assertEquals(InetSocketAddress(InetAddress.getByName("::1"), 1080), Exchanger.parseAddress("[::1]:1080"))
        // No address in the data pack: refused, nothing asked.
        exchanger(listOf(certificate("ca"))).exchange(5, Exchanger.CARRY_DOT, "nowhere.test:853", "nowhere.test", "", "", "", ByteArray(0), ByteArray(0), query)
        assertEquals(Exchanger.REFUSED, (replies.poll(10, TimeUnit.SECONDS) ?: error("no reply")).second)
    }

    @Test
    fun dotAnswersEachQueryByItsIdAndGivesItBackWithIdZero() {
        val server = tlsServer("dot")
        Thread {
            try {
                server.accept().use { socket ->
                    val input = DataInputStream(socket.getInputStream())
                    val out = socket.getOutputStream()
                    repeat(2) {
                        val length = input.readUnsignedShort()
                        val asked = ByteArray(length).also(input::readFully)
                        // Answer with the ID asked, and one byte more to tell it apart.
                        val answer = asked + byteArrayOf(7)
                        out.write(byteArrayOf((answer.size shr 8).toByte(), answer.size.toByte()) + answer)
                        out.flush()
                    }
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }
        val exchanger = exchanger(listOf(certificate("ca")))
        exchanger.exchange(6, Exchanger.CARRY_DOT, "dot.dnslab.test:${server.localPort}", "dot.dnslab.test", "127.0.0.1", "", "", ByteArray(0), ByteArray(0), query)
        val first = replies.poll(10, TimeUnit.SECONDS) ?: error("no reply")
        assertEquals(6L, first.first)
        assertEquals(Exchanger.ANSWER, first.second)
        val body = first.third ?: error("no body")
        assertEquals(0, body[0].toInt())
        assertEquals(0, body[1].toInt())
        assertEquals(query.size + 1, body.size)
        // The second query on the same connection.
        exchanger.exchange(7, Exchanger.CARRY_DOT, "dot.dnslab.test:${server.localPort}", "dot.dnslab.test", "127.0.0.1", "", "", ByteArray(0), ByteArray(0), query)
        assertEquals(7L, (replies.poll(10, TimeUnit.SECONDS) ?: error("no reply")).first)
    }

    @Test
    fun theToolIsAskedForTheAddressWithItsPassword() {
        val proxy = ServerSocket(0, 8, InetAddress.getLoopbackAddress()).also { servers += it }
        val seen = ArrayBlockingQueue<ByteArray>(4)
        Thread {
            try {
                proxy.accept().use { socket ->
                    val input = DataInputStream(socket.getInputStream())
                    val out = socket.getOutputStream()
                    val greeting = ByteArray(4).also(input::readFully)
                    seen.put(greeting)
                    out.write(byteArrayOf(5, 2))
                    val auth = ByteArray(2).also(input::readFully)
                    val user = ByteArray(auth[1].toInt()).also(input::readFully)
                    val passwordLength = input.read()
                    val password = ByteArray(passwordLength).also(input::readFully)
                    seen.put(user + byteArrayOf(0) + password)
                    out.write(byteArrayOf(1, 0))
                    val request = ByteArray(10).also(input::readFully)
                    seen.put(request)
                    out.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
                    out.write("hello".toByteArray())
                    out.flush()
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }
        val socket = ToolSocket(InetSocketAddress(InetAddress.getLoopbackAddress(), proxy.localPort), "u".toByteArray(), "pw".toByteArray(), 10_200, { local, _ -> if (local.port == proxy.localPort) 10_200 else null })
        socket.connect(InetSocketAddress(InetAddress.getByName("192.0.2.9"), 443), 5_000)
        assertArrayEquals(byteArrayOf(5, 2, 0, 2), seen.poll(5, TimeUnit.SECONDS))
        assertArrayEquals("u".toByteArray() + byteArrayOf(0) + "pw".toByteArray(), seen.poll(5, TimeUnit.SECONDS))
        assertArrayEquals(byteArrayOf(5, 1, 0, 1, 192.toByte(), 0, 2, 9, 1, 187.toByte()), seen.poll(5, TimeUnit.SECONDS))
        assertEquals(InetAddress.getByName("192.0.2.9"), socket.inetAddress)
        assertEquals("hello", String(DataInputStream(socket.getInputStream()).let { ByteArray(5).also(it::readFully) }))
        socket.close()
    }

    /**
     * Review R-M4: DoH and ODoH as they reach the server: a POST over HTTP/2 with the DNS message as it was, its type
     * asked and given, no User-Agent, no Accept-Encoding; the answer back whole.
     */
    @Test
    fun dohAndOdohGoOverHttp2WithNothingOkHttpAdds() {
        val server = webServer()
        val answer = ByteArray(96) { it.toByte() }
        val exchanger = exchanger(listOf(certificate("ca")))
        for ((ticket, carry) in listOf(20L to Exchanger.CARRY_DOH, 21L to Exchanger.CARRY_ODOH)) {
            server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(answer)).build())
            http(exchanger, ticket, carry, server)
            val (got, outcome, body) = reply()
            assertEquals(ticket, got)
            assertEquals(Exchanger.OK, outcome)
            assertArrayEquals(answer, body)
            val request = server.takeRequest(5, TimeUnit.SECONDS) ?: error("no request")
            val type = if (carry == Exchanger.CARRY_DOH) Exchanger.DOH_TYPE else Exchanger.ODOH_TYPE
            assertEquals("POST", request.method)
            assertTrue(request.version, request.version.startsWith("HTTP/2"))
            assertEquals("/dns-query", request.target)
            assertEquals(type, request.headers["Accept"])
            assertEquals(type, request.headers["Content-Type"])
            assertNull(request.headers["User-Agent"])
            assertNull(request.headers["Accept-Encoding"])
            assertNull(request.headers["Cookie"])
            assertArrayEquals(query, request.body?.toByteArray())
        }
    }

    /**
     * What came of a flood of exchanges: each one's outcome and how long it took in ms; and how many requests reached
     * the server before its first answer left.
     */
    private class Flooded(val replies: List<Pair<Int, Long>>, val atFirst: Int)

    /** [count] exchanges at once of [exchanger] with [server], which answers each after [delay] ms. */
    private fun flood(exchanger: Exchanger, heard: LinkedBlockingQueue<Triple<Long, Int, Long>>, server: MockWebServer, count: Int, delay: Long): Flooded {
        val requests = ConcurrentLinkedQueue<Long>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += System.nanoTime()
                return MockResponse.Builder().code(200).headersDelay(delay, TimeUnit.MILLISECONDS).body("x").build()
            }
        }
        val began = LongArray(count)
        for (i in 0 until count) {
            began[i] = System.nanoTime()
            http(exchanger, i.toLong(), Exchanger.CARRY_DOH, server)
        }
        val got = List(count) {
            val (ticket, outcome, at) = heard.poll(60, TimeUnit.SECONDS) ?: error("an exchange with no reply")
            outcome to (at - began[ticket.toInt()]) / 1_000_000
        }
        val first = requests.minOrNull() ?: 0
        return Flooded(got, requests.count { it - first < delay * 1_000_000 })
    }

    /** An exchanger whose replies go to [heard], each with its time; [opened] counts the connections it opens. */
    private fun flooded(
        heard: LinkedBlockingQueue<Triple<Long, Int, Long>>,
        opened: AtomicInteger = AtomicInteger(),
        liveMs: Long = Exchanger.LIVE_MS,
    ) = Exchanger(
        object : Exchanger.Host {
            override fun protect(socket: Socket) = opened.incrementAndGet() > 0
            override val network: Network? = null
            override val generation = 0
            override val extraRoots = emptyList<X509Certificate>()
        },
        replies = { ticket, outcome, _ -> heard += Triple(ticket, outcome, System.nanoTime()) },
        android = { listOf(certificate("ca")) },
        liveMs = liveMs,
    )

    /**
     * A phone just booted, or back from a day offline, asks for hundreds of names at once (docs/ci-flakes.md, run
     * 50905375817): a resolver that answers each in 200 ms answers them all within an exchange's time, on the few
     * connections it opened before the first answer, and none waits behind others until the engine holds the way as one
     * that does not answer. With OkHttp's own five exchanges for each host at once, 239 of these 300 came late.
     */
    @Test
    fun aFloodOfLookupsIsAnsweredInTimeOnAFewConnections() {
        val heard = LinkedBlockingQueue<Triple<Long, Int, Long>>()
        val opened = AtomicInteger()
        val flooded = flood(flooded(heard, opened), heard, webServer(), 300, 200)
        val times = flooded.replies.map { it.second }.sorted()
        val late = flooded.replies.count { (outcome, took) -> outcome != Exchanger.OK || took > Exchanger.CALL_MS }
        assertEquals("late or failed of 300; the median ${times[150]} ms, the longest ${times.last()} ms", 0, late)
        assertTrue("$opened connections", opened.get() <= Exchanger.FEW)
    }

    /**
     * A server's exchanges at once: few until it answers over HTTP/2, since each would open a connection of its own;
     * many while its connection stands; and few again once it gave no answer for a while, its connection perhaps gone.
     */
    @Test
    fun aServerHasFewExchangesAtOnceUntilItAnswers() {
        val heard = LinkedBlockingQueue<Triple<Long, Int, Long>>()
        val exchanger = flooded(heard, liveMs = 1_000)
        val server = webServer()
        val asked = List(3) { round ->
            if (round == 2) Thread.sleep(1_500)
            flood(exchanger, heard, server, 40, 800).atFirst
        }
        assertTrue("few, many, few: $asked", asked[0] <= Exchanger.FEW && asked[1] > Exchanger.FEW && asked[2] <= Exchanger.FEW)
    }

    /**
     * A resolver that answers nothing in a flood: each exchange is given up at its own time, also one that never had its
     * turn, as the engine gives it up, and none is asked after that, so that the next lookup finds no queue.
     */
    @Test
    fun aFloodASilentResolverLeavesHoldsUpNothingAfterIt() {
        val heard = LinkedBlockingQueue<Triple<Long, Int, Long>>()
        val exchanger = flooded(heard)
        val server = webServer()
        val silent = flood(exchanger, heard, server, 100, 30_000).replies
        assertEquals("every one timed out", setOf(Exchanger.TIMEOUT), silent.map { it.first }.toSet())
        assertTrue("the longest ${silent.maxOf { it.second }} ms", silent.all { it.second < Exchanger.CALL_MS + 1_500 })
        val (outcome, took) = flood(exchanger, heard, server, 1, 0).replies.single()
        assertEquals(Exchanger.OK, outcome)
        assertTrue("$took ms", took < Exchanger.CALL_MS)
    }

    /**
     * Names that nobody answers keep a server's few turns for their whole time, and a name that has an answer waits behind
     * them (2.6 s on 2026-12-25, before the engine asked a question of its own). That question waits for no turn, opens no
     * connection beside the ones that stand, and its answer lets the name behind go on.
     */
    @Test
    fun theEnginesOwnQuestionWaitsForNoTurnAndItsAnswerLetsTheNamesGoOn() {
        for (carry in listOf(Exchanger.CARRY_ODOH, Exchanger.CARRY_DOH)) {
            val heard = LinkedBlockingQueue<Triple<Long, Int, Long>>()
            val opened = AtomicInteger()
            val exchanger = flooded(heard, opened)
            val server = webServer()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val silent = request.body?.utf8().orEmpty().contains("silent")
                    return MockResponse.Builder().code(200).headersDelay(if (silent) 30_000 else 0, TimeUnit.MILLISECONDS).body("x").build()
                }
            }
            fun ask(ticket: Long, by: Int, body: String) = exchanger.exchange(
                ticket, by, "https://doh.dnslab.test:${server.port}/dns-query", "doh.dnslab.test", "127.0.0.1", "", "",
                ByteArray(0), ByteArray(0), body.toByteArray(),
            )
            // The connections stand before the question is asked, each with one of the names that nobody answers.
            repeat(Exchanger.FEW) { ask(it.toLong(), carry, "silent") }
            repeat(Exchanger.FEW) { server.takeRequest(5, TimeUnit.SECONDS) ?: error("a name was not asked") }
            val before = opened.get()
            ask(10, carry, "a name")
            assertNull("the name waits for its turn", heard.poll(300, TimeUnit.MILLISECONDS))
            assertTrue(ask(11, Exchanger.OWN + carry, "the engine's own"))
            val answered = List(2) { heard.poll(1_000, TimeUnit.MILLISECONDS) ?: error("no answer within a second, after $it") }
            assertEquals(setOf(10L to Exchanger.OK, 11L to Exchanger.OK), answered.map { it.first to it.second }.toSet())
            assertEquals("connections", before, opened.get())
            for (none in listOf(Exchanger.OWN, Exchanger.OWN + 6)) assertFalse(ask(12, none, "no carry"))
        }
    }

    /** Review R-M4: a 401 reaches the engine as 401 (a target's new key), a body longer than any DNS message is refused unread. */
    @Test
    fun a401AndAnOverlongBodyReadAsTheEngineNeeds() {
        val server = webServer()
        val exchanger = exchanger(listOf(certificate("ca")))
        server.enqueue(MockResponse.Builder().code(401).body("key").build())
        http(exchanger, 22, Exchanger.CARRY_ODOH, server)
        val (_, outcome, body) = reply()
        assertEquals(401, outcome)
        assertNull(body)
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(ByteArray(Exchanger.MAX_BODY.toInt() + 1))).build())
        http(exchanger, 23, Exchanger.CARRY_DOH, server)
        assertEquals(Exchanger.REFUSED, reply().second)
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(ByteArray(Exchanger.MAX_BODY.toInt()))).build())
        http(exchanger, 24, Exchanger.CARRY_DOH, server)
        assertEquals(Exchanger.OK, reply().second)
    }

    /** Review R-M4: a DoH server whose chain matches none of its pins is tampering; the right pin passes. */
    @Test
    fun dohWithAPinThatMatchesNothingIsTampering() {
        val server = webServer()
        server.enqueue(MockResponse.Builder().code(200).body("x").build())
        val wrong = "sha256/" + Base64.getEncoder().encodeToString(ByteArray(32))
        http(exchanger(listOf(certificate("ca"))), 25, Exchanger.CARRY_DOH, server, wrong)
        assertEquals(Exchanger.TAMPERED, reply().second)
        http(exchanger(listOf(certificate("ca"))), 26, Exchanger.CARRY_DOH, server, SystemTrust.pin(certificate("ca")))
        assertEquals(Exchanger.OK, reply().second)
    }

    /**
     * The security review's nit: each exchange carries its own pins. One without pins (a resolver of the user's on a
     * preset's host) leaves its connection open; a pinned one after it never rides that connection unchecked.
     */
    @Test
    fun aPinnedExchangeNeverRidesAnUnpinnedConnection() {
        val server = tlsServer("dot")
        Thread {
            try {
                repeat(2) {
                    val socket = server.accept()
                    Thread {
                        try {
                            val input = DataInputStream(socket.getInputStream())
                            val out = socket.getOutputStream()
                            while (true) {
                                val asked = ByteArray(input.readUnsignedShort()).also(input::readFully)
                                out.write(byteArrayOf((asked.size shr 8).toByte(), asked.size.toByte()) + asked)
                                out.flush()
                            }
                        } catch (_: Exception) {
                        }
                    }.apply { isDaemon = true; start() }
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }
        val exchanger = exchanger(listOf(certificate("ca")))
        dot(exchanger, 27, server)
        assertEquals(Exchanger.ANSWER, reply().second)
        dot(exchanger, 28, server, "sha256/" + Base64.getEncoder().encodeToString(ByteArray(32)))
        assertEquals(Exchanger.TAMPERED, reply().second)
    }

    /** Review S-m5: an exchange returns at once, while what it needs is built on the exchanger's own threads. */
    @Test
    fun anExchangeReturnsAtOnceWhileItsClientIsBuilt() {
        val slow = Exchanger(
            object : Exchanger.Host {
                override fun protect(socket: Socket) = true
                override val network: Network? = null
                override val generation: Int
                    get() {
                        Thread.sleep(1_500)
                        return 0
                    }
                override val extraRoots = emptyList<X509Certificate>()
            },
            replies = { ticket, outcome, body -> replies.put(Triple(ticket, outcome, body)) },
            android = { listOf(certificate("ca")) },
        )
        val started = System.nanoTime()
        slow.exchange(29, Exchanger.CARRY_DOH, "https://doh.dnslab.test:9/dns-query", "doh.dnslab.test", "127.0.0.1", "", "", ByteArray(0), ByteArray(0), query)
        assertTrue("returned at once", System.nanoTime() - started < 500_000_000L)
        assertEquals(29L, reply().first)
    }

    /**
     * CI runs 51849376754 and 51850032905: on a slow phone Android's roots take over two seconds to read, and the first
     * connection waited for all of it. They are read once, ahead of the first exchange and with nothing asked of the
     * network, and an exchange that comes meanwhile returns at once, waits for that reading and starts no second.
     */
    @Test
    fun theRootsAreReadAheadOnceAndAnExchangeMeanwhileWaitsForThem() {
        val server = webServer().also { it.enqueue(MockResponse.Builder().code(200).body(Buffer().write(ByteArray(3))).build()) }
        val readings = AtomicInteger()
        val asked = AtomicInteger()
        val begun = CountDownLatch(1)
        val read = CountDownLatch(1)
        val exchanger = Exchanger(
            object : Exchanger.Host {
                override fun protect(socket: Socket) = true
                override val network: Network? = null
                override val generation: Int get() = 0.also { asked.incrementAndGet() }
                override val extraRoots: List<X509Certificate> get() = emptyList<X509Certificate>().also { asked.incrementAndGet() }
            },
            replies = { ticket, outcome, body -> replies.put(Triple(ticket, outcome, body)) },
            android = {
                readings.incrementAndGet()
                begun.countDown()
                assertTrue(read.await(10, TimeUnit.SECONDS))
                listOf(certificate("ca"))
            },
        )
        val started = System.nanoTime()
        exchanger.readAhead()
        assertTrue("begun with no exchange", begun.await(5, TimeUnit.SECONDS))
        assertEquals("nothing asked of the service or its files", 0, asked.get())
        exchanger.warm()
        http(exchanger, 31, Exchanger.CARRY_DOH, server)
        assertTrue("both return at once", System.nanoTime() - started < 5_000_000_000L)
        assertNull("it waits for the roots", replies.poll(300, TimeUnit.MILLISECONDS))
        read.countDown()
        val (ticket, outcome, _) = reply()
        assertEquals(31L to Exchanger.OK, ticket to outcome)
        assertEquals("read once", 1, readings.get())
    }

    /**
     * An exchange that waited for the roots until the engine had given it up: the engine is told once they are there, once, or
     * names would wait 15 s for the next fetch of a key. Not where none waited so long, nor for one of the network's resolver,
     * which needs no roots.
     */
    @Test
    fun theEngineIsToldOfRootsThatCameLate() {
        fun told(lateMs: Long, carry: Int?): Int {
            val told = AtomicInteger()
            val done = CountDownLatch(1)
            val begun = CountDownLatch(1)
            val exchanger = Exchanger(
                object : Exchanger.Host {
                    override fun protect(socket: Socket) = true
                    override val network: Network? = null
                    override val generation = 0
                    override val extraRoots = emptyList<X509Certificate>()
                    override fun rootsCameLate() {
                        told.incrementAndGet()
                    }
                },
                replies = { ticket, outcome, body -> replies.put(Triple(ticket, outcome, body)) },
                android = {
                    begun.countDown()
                    assertTrue(done.await(10, TimeUnit.SECONDS))
                    listOf(certificate("ca"))
                },
                lateMs = lateMs,
            )
            exchanger.readAhead()
            assertTrue(begun.await(5, TimeUnit.SECONDS))
            for (ticket in 41L..42L) {
                if (carry != null) exchanger.exchange(ticket, carry, "https://doh.dnslab.test:9/dns-query", "doh.dnslab.test", "127.0.0.1", "", "", ByteArray(0), ByteArray(0), query)
            }
            Thread.sleep(100)
            done.countDown()
            // The replies come once the roots are there, and so after the word.
            if (carry == null || carry == Exchanger.CARRY_NETWORK) Thread.sleep(200) else repeat(2) { reply() }
            replies.clear()
            return told.get()
        }
        assertEquals(1, told(50, Exchanger.CARRY_FETCH))
        assertEquals(1, told(50, Exchanger.CARRY_ODOH + Exchanger.OWN))
        assertEquals("in time", 0, told(5_000, Exchanger.CARRY_FETCH))
        assertEquals("none waited", 0, told(0, null))
        assertEquals("it needs no roots", 0, told(50, Exchanger.CARRY_NETWORK))
    }

    /** A reading that failed is made again by the first exchange, and ends no process. */
    @Test
    fun rootsThatCouldNotBeReadAheadAreReadAgain() {
        val server = webServer().also { it.enqueue(MockResponse.Builder().code(200).body(Buffer().write(ByteArray(3))).build()) }
        val failures = ArrayBlockingQueue<Throwable>(4)
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> failures.offer(e) }
        try {
            for (failure in listOf(java.security.KeyStoreException("no store"), java.io.IOException("no file"), IllegalStateException("no reading"))) {
                val first = CountDownLatch(1)
                val exchanger = Exchanger(
                    object : Exchanger.Host {
                        override fun protect(socket: Socket) = true
                        override val network: Network? = null
                        override val generation = 0
                        override val extraRoots = emptyList<X509Certificate>()
                    },
                    replies = { ticket, outcome, body -> replies.put(Triple(ticket, outcome, body)) },
                    android = {
                        if (first.count > 0) {
                            first.countDown()
                            throw failure
                        }
                        listOf(certificate("ca"))
                    },
                )
                exchanger.readAhead()
                assertTrue(first.await(5, TimeUnit.SECONDS))
                assertNull("$failure", failures.poll(200, TimeUnit.MILLISECONDS))
                if (failure is java.security.KeyStoreException) {
                    http(exchanger, 32, Exchanger.CARRY_DOH, server)
                    assertEquals(Exchanger.OK, reply().second)
                }
            }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }

    /**
     * The reading begins with the service, before its work on the stores that the tunnel's start waits for; only the kernel is asked
     * for small pages before it, one system call, since the reading takes memory at once (docs/network-memory.md, "Huge pages").
     */
    @Test
    fun theServiceReadsTheRootsFirst() {
        val service = File("src/main/java/org/visadahyu/datapavan/network/NetworkVpnService.kt").readText()
        val created = service.substringAfter("override fun onCreate() {").substringBefore("\n    }\n")
        val calls = created.lines().map(String::trim).filter { it.isNotEmpty() && !it.startsWith("//") }
        assertEquals(listOf("super.onCreate()", "SmallPages.ask()", "exchanger.readAhead()", "NetworkProcess.ensure(this)"), calls.take(4))
    }

    /**
     * Review S-m2: a socket to a tool off the loopback (on the LAN) is protected from the network part's own tunnel;
     * one on the loopback needs not.
     */
    @Test
    fun aToolOffTheLoopbackIsProtected() {
        val protectedSockets = mutableListOf<Socket>()
        val exchanger = Exchanger(
            object : Exchanger.Host {
                override fun protect(socket: Socket) = protectedSockets.add(socket)
                override val network: Network? = null
                override val generation = 0
                override val extraRoots = emptyList<X509Certificate>()
            },
            replies = { _, _, _ -> },
            android = { listOf(certificate("ca")) },
        )
        val lan = exchanger.socketFor(Exchanger.Through(InetSocketAddress(InetAddress.getByName("192.0.2.1"), 1080), ByteArray(0), ByteArray(0), 10_200))
        assertTrue(lan is ToolSocket)
        assertEquals(listOf(lan), protectedSockets)
        exchanger.socketFor(Exchanger.Through(InetSocketAddress(InetAddress.getLoopbackAddress(), 1080), ByteArray(0), ByteArray(0), 10_200))
        assertEquals(1, protectedSockets.size)
        exchanger.socketFor(null)
        assertEquals(2, protectedSockets.size)
    }

    /** The security review's nit: of an answer and a timeout, only the first reaches the engine. */
    @Test
    fun onlyTheFirstOutcomeIsReplied() {
        val seen = mutableListOf<Int>()
        val once = Exchanger.firstOnly { outcome, _ -> seen += outcome }
        once(Exchanger.ANSWER, ByteArray(1))
        once(Exchanger.TIMEOUT, null)
        assertEquals(listOf(Exchanger.ANSWER), seen)
    }

    /** Review R-M1: the screen's check of a resolver: an answer to its question, with the time it took; none, refused. */
    @Test
    fun theProbeAsksOnceAndReadsTheAnswer() {
        val server = tlsServer("dot")
        Thread {
            try {
                server.accept().use { socket ->
                    val input = DataInputStream(socket.getInputStream())
                    val asked = ByteArray(input.readUnsignedShort()).also(input::readFully)
                    val answer = asked.copyOf().also {
                        it[2] = 0x81.toByte()
                        it[3] = 0x80.toByte()
                    }
                    socket.getOutputStream().apply {
                        write(byteArrayOf((answer.size shr 8).toByte(), answer.size.toByte()) + answer)
                        flush()
                    }
                    input.read()
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }
        val results = ArrayBlockingQueue<Pair<Long?, Int>>(2)
        val exchanger = exchanger(listOf(certificate("ca")))
        exchanger.probe(DnsSettings.Choice.Custom(true, "dot.dnslab.test:${server.localPort}", listOf("127.0.0.1"))) { ms, outcome -> results.put(ms to outcome) }
        val (ms, outcome) = results.poll(10, TimeUnit.SECONDS) ?: error("no result")
        assertTrue("answered", ms != null && ms >= 0)
        assertEquals(Exchanger.ANSWER, outcome)
        assertTrue("no reply to the engine", replies.isEmpty())
        // Nothing listens there.
        val closed = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).let { val port = it.localPort; it.close(); port }
        exchanger.probe(DnsSettings.Choice.Custom(true, "dot.dnslab.test:$closed", listOf("127.0.0.1"))) { got, why -> results.put(got to why) }
        val (none, why) = results.poll(10, TimeUnit.SECONDS) ?: error("no result")
        assertNull(none)
        assertEquals(Exchanger.REFUSED, why)
        assertFalse(Exchanger.answers(query))
        // A server that answers something else than an answer to the question: not an answer.
        val echo = tlsServer("dot")
        serveDot(echo, 1)
        exchanger.probe(DnsSettings.Choice.Custom(true, "dot.dnslab.test:${echo.localPort}", listOf("127.0.0.1"))) { got, why2 -> results.put(got to why2) }
        assertNull("an echo is no answer", (results.poll(10, TimeUnit.SECONDS) ?: error("no result")).first)
    }

    @Test
    fun failuresReadAsTheEngineCountsThem() {
        assertEquals(Exchanger.TIMEOUT, Exchanger.outcomeOf(java.net.SocketTimeoutException()))
        assertEquals(Exchanger.TAMPERED, Exchanger.outcomeOf(javax.net.ssl.SSLHandshakeException("bad certificate")))
        assertEquals(Exchanger.TAMPERED, Exchanger.outcomeOf(java.net.SocketException("Connection reset")))
        assertEquals(Exchanger.REFUSED, Exchanger.outcomeOf(java.net.ConnectException("Connection refused")))
        assertEquals(Exchanger.REFUSED, Exchanger.outcomeOf(java.io.IOException("closed")))
    }

    /**
     * The resolver unit: on a network that lets it go directly, the resolver does, and the network's proxy learns
     * nothing of it.
     */
    @Test
    fun whileTheNetworkLetsItGoDirectlyNoProxyIsAsked() {
        val server = webServer()
        val seen = ArrayBlockingQueue<String>(4)
        val route = route(connectProxy(seen, 200))
        val exchanger = exchanger(listOf(certificate("ca")), route)
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(byteArrayOf(1))).build())
        http(exchanger, 60, Exchanger.CARRY_DOH, server)
        assertEquals(Exchanger.OK, reply().second)
        assertNull(seen.poll(500, TimeUnit.MILLISECONDS))
        assertFalse(route.proxyFirst())
    }

    /**
     * On a network that requires its proxy, the exchange that finds no way directly goes through the proxy, by a
     * `CONNECT` to the data pack's address with `Host` alone (no `User-Agent` names the library), within the same
     * deadline; and the proxy comes first on that network from then on.
     */
    @Test
    fun aNetworkThatRequiresItsProxyIsReachedThroughIt() {
        val server = webServer()
        val seen = ArrayBlockingQueue<String>(4)
        // Nothing listens at 127.0.0.2 directly; the proxy carries the tunnel to the server.
        val route = route(connectProxy(seen, 200) { "127.0.0.1" })
        val exchanger = exchanger(listOf(certificate("ca")), route)
        val answer = ByteArray(40) { it.toByte() }
        repeat(2) { server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(answer)).build()) }
        http(exchanger, 61, Exchanger.CARRY_DOH, server, known = "127.0.0.2")
        val (ticket, outcome, body) = reply()
        assertEquals(61L, ticket)
        assertEquals(Exchanger.OK, outcome)
        assertArrayEquals(answer, body)
        assertEquals("CONNECT 127.0.0.2:${server.port} HTTP/1.1\r\nHost: 127.0.0.2:${server.port}\r\n\r\n", seen.poll(5, TimeUnit.SECONDS))
        assertTrue(route.proxyFirst())
        http(exchanger, 62, Exchanger.CARRY_DOH, server, known = "127.0.0.2")
        assertEquals(Exchanger.OK, reply().second)
    }

    /**
     * A proxy that comes first and refuses, or opens its tunnel and then stalls (a filter that peeks and holds), costs the
     * exchange no more than its first way's share: it goes directly with what is left, and directly comes first again.
     */
    @Test
    fun aProxyThatRefusesOrStallsGivesWayToADirectConnection() {
        for (stall in listOf(false, true)) {
            val server = webServer()
            val seen = ArrayBlockingQueue<String>(4)
            val route = route(connectProxy(seen, if (stall) 200 else 403, stall = stall))
            route.answeredBy(route.addresses.first())
            assertTrue(route.proxyFirst())
            val exchanger = exchanger(listOf(certificate("ca")), route)
            server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(byteArrayOf(1))).build())
            val started = System.nanoTime()
            http(exchanger, 63, Exchanger.CARRY_DOH, server)
            assertEquals("stall $stall", Exchanger.OK, reply().second)
            assertTrue("stall $stall", (System.nanoTime() - started) / 1_000_000 < Exchanger.CALL_MS + 500)
            assertTrue(seen.poll(1, TimeUnit.SECONDS) != null)
            assertFalse("stall $stall", route.proxyFirst())
        }
    }

    /**
     * A server the proxy's exclusion list names, such as a device owner's global proxy's, goes directly only, even on a
     * network that lets nothing through directly: the proxy learns nothing of it. A server the list does not name goes
     * through the same proxy.
     */
    @Test
    fun aServerTheProxysExclusionListNamesNeverGoesThroughIt() {
        val server = webServer()
        val seen = ArrayBlockingQueue<String>(4)
        // Nothing listens at 127.0.0.2 directly; the proxy carries the tunnel to the server.
        val proxy = connectProxy(seen, 200) { "127.0.0.1" }
        val address = listOf(InetSocketAddress(InetAddress.getLoopbackAddress(), proxy.localPort))
        val excluding = ResolverProxy(0, NetworkProxy.Setting("127.0.0.1", proxy.localPort, false, listOf("*.dnslab.test")), address)
        http(exchanger(listOf(certificate("ca")), excluding), 65, Exchanger.CARRY_DOH, server, known = "127.0.0.2")
        assertTrue(reply().second != Exchanger.OK)
        assertNull(seen.poll(500, TimeUnit.MILLISECONDS))
        val other = ResolverProxy(0, NetworkProxy.Setting("127.0.0.1", proxy.localPort, false, listOf("*.corp.example")), address)
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(byteArrayOf(1))).build())
        http(exchanger(listOf(certificate("ca")), other), 66, Exchanger.CARRY_DOH, server, known = "127.0.0.2")
        assertEquals(Exchanger.OK, reply().second)
        assertTrue(seen.poll(5, TimeUnit.SECONDS)!!.startsWith("CONNECT 127.0.0.2:${server.port} "))
    }

    /**
     * The global proxy's review, M1: one server's outage, its direct connections refused again and again, never reaches
     * the global proxy, whose operator learns nothing; the network's own proxy, with the same failure, is the second way
     * at once.
     */
    @Test
    fun oneServersOutageNeverReachesTheGlobalProxy() {
        val server = webServer()
        val seen = ArrayBlockingQueue<String>(8)
        val proxy = connectProxy(seen, 200) { "127.0.0.1" }
        val global = exchanger(listOf(certificate("ca")), route(proxy, global = true))
        // Nothing listens at 127.0.0.2 or 127.0.0.3: both of the server's addresses refuse.
        repeat(3) {
            http(global, 70L + it, Exchanger.CARRY_DOH, server, known = "127.0.0.2,127.0.0.3")
            assertTrue(reply().second != Exchanger.OK)
        }
        assertNull(seen.poll(500, TimeUnit.MILLISECONDS))
        val network = exchanger(listOf(certificate("ca")), route(proxy))
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(byteArrayOf(1))).build())
        http(network, 73, Exchanger.CARRY_DOH, server, known = "127.0.0.2")
        assertEquals(Exchanger.OK, reply().second)
        assertTrue(seen.poll(5, TimeUnit.SECONDS) != null)
    }

    /**
     * A first try that fails at the connection, and a later one that connects, or that connects and then meets a
     * server's own error, never closes the network: another server's failure after them does not reach the global proxy.
     */
    @Test
    fun aFailedFirstTryThatLaterConnectsNeverReachesTheGlobalProxy() {
        val server = webServer()
        val seen = ArrayBlockingQueue<String>(8)
        val exchanger = exchanger(listOf(certificate("ca")), route(connectProxy(seen, 200) { "127.0.0.1" }, global = true))
        http(exchanger, 80, Exchanger.CARRY_DOH, server, known = "127.0.0.2")
        assertTrue(reply().second != Exchanger.OK)
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(byteArrayOf(1))).build())
        http(exchanger, 81, Exchanger.CARRY_DOH, server)
        assertEquals(Exchanger.OK, reply().second)
        http(exchanger, 82, Exchanger.CARRY_DOH, server, known = "127.0.0.3", name = "relay-b.dnslab.test")
        assertTrue(reply().second != Exchanger.OK)
        // A server's own error after a connection: the network is open, whatever the answer.
        server.enqueue(MockResponse.Builder().code(503).build())
        http(exchanger, 83, Exchanger.CARRY_DOH, server)
        assertEquals(503, reply().second)
        http(exchanger, 84, Exchanger.CARRY_DOH, server, known = "127.0.0.4", name = "relay-c.dnslab.test")
        assertTrue(reply().second != Exchanger.OK)
        assertNull(seen.poll(500, TimeUnit.MILLISECONDS))
        assertNull(exchanger.closure(0))
    }

    /**
     * An address refused beside another of the same server that connects, as IPv6 on a network without it, never
     * counts: two servers so, whose exchanges then fail at TLS, leave the network open and the global proxy unasked.
     */
    @Test
    fun anAddressRefusedBesideOneThatConnectsNeverReachesTheGlobalProxy() {
        val server = webServer()
        val seen = ArrayBlockingQueue<String>(8)
        val opened = java.util.concurrent.atomic.AtomicInteger()
        val exchanger = exchanger(listOf(certificate("ca")), route(connectProxy(seen, 200) { "127.0.0.1" }, global = true)) {
            opened.incrementAndGet()
        }
        // Nothing listens at 127.0.0.2 or 127.0.0.3; 127.0.0.1 connects, and its certificate names neither server.
        http(exchanger, 85, Exchanger.CARRY_DOH, server, known = "127.0.0.2,127.0.0.1", name = "relay-a.dnslab.test")
        assertTrue(reply().second != Exchanger.OK)
        http(exchanger, 86, Exchanger.CARRY_DOH, server, known = "127.0.0.3,127.0.0.1", name = "relay-b.dnslab.test")
        assertTrue(reply().second != Exchanger.OK)
        assertNull(seen.poll(500, TimeUnit.MILLISECONDS))
        assertNull(exchanger.closure(0))
        assertEquals(0, opened.get())
    }

    /**
     * Two servers whose direct connections are refused close the network: the exchange that closed it goes through the
     * global proxy with what is left of its time, the engine is told a way opened, and the next exchanges have the
     * proxy as their second way, then first once it answered where directly gave nothing.
     */
    @Test
    fun twoServersRefusedOpenTheGlobalProxy() {
        val server = webServer()
        val seen = ArrayBlockingQueue<String>(8)
        val route = route(connectProxy(seen, 200) { "127.0.0.1" }, global = true)
        val opened = java.util.concurrent.atomic.AtomicInteger()
        val exchanger = exchanger(listOf(certificate("ca")), route) { opened.incrementAndGet() }
        http(exchanger, 90, Exchanger.CARRY_DOH, server, known = "127.0.0.2", name = "relay-a.dnslab.test")
        assertTrue(reply().second != Exchanger.OK)
        assertNull(seen.poll(300, TimeUnit.MILLISECONDS))
        assertEquals(0, opened.get())
        // The second server: closed. Its own exchange goes through the proxy; the lab's certificate names only
        // doh.dnslab.test, so its TLS there fails, which teaches nothing.
        http(exchanger, 91, Exchanger.CARRY_DOH, server, known = "127.0.0.3", name = "relay-b.dnslab.test")
        reply()
        assertTrue(seen.poll(5, TimeUnit.SECONDS)!!.startsWith("CONNECT 127.0.0.3:${server.port} "))
        assertTrue(exchanger.closure(0) != null)
        assertEquals(1, opened.get())
        assertFalse(route.proxyFirst(closure = exchanger.closure(0)))
        // The next: directly refused again, then the proxy answers; it comes first in this closing.
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(byteArrayOf(1))).build())
        http(exchanger, 92, Exchanger.CARRY_DOH, server, known = "127.0.0.4")
        assertEquals(Exchanger.OK, reply().second)
        assertTrue(seen.poll(5, TimeUnit.SECONDS)!!.startsWith("CONNECT 127.0.0.4:${server.port} "))
        assertTrue(route.proxyFirst(closure = exchanger.closure(0)))
    }

    /**
     * Any direct connection made opens the network again, a DoT one too: the global proxy is no way until two servers
     * fail again, and what it learned in the closing before is forgotten.
     */
    @Test
    fun aDirectConnectionOpensTheNetworkAgain() {
        val server = webServer()
        val seen = ArrayBlockingQueue<String>(8)
        val route = route(connectProxy(seen, 200) { "127.0.0.1" }, global = true)
        val exchanger = exchanger(listOf(certificate("ca")), route)
        http(exchanger, 100, Exchanger.CARRY_DOH, server, known = "127.0.0.2", name = "relay-a.dnslab.test")
        reply()
        http(exchanger, 101, Exchanger.CARRY_DOH, server, known = "127.0.0.3", name = "relay-b.dnslab.test")
        reply()
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(byteArrayOf(1))).build())
        http(exchanger, 102, Exchanger.CARRY_DOH, server, known = "127.0.0.4")
        assertEquals(Exchanger.OK, reply().second)
        val closing = exchanger.closure(0)
        assertTrue(closing != null && route.proxyFirst(closure = closing))
        while (seen.poll(200, TimeUnit.MILLISECONDS) != null) Unit
        // A DoT connection made directly: open.
        val dotServer = tlsServer("dot")
        serveDot(dotServer, 1)
        dot(exchanger, 103, dotServer)
        assertEquals(Exchanger.ANSWER, reply().second)
        assertNull(exchanger.closure(0))
        http(exchanger, 104, Exchanger.CARRY_DOH, server, known = "127.0.0.5", name = "relay-c.dnslab.test")
        assertTrue(reply().second != Exchanger.OK)
        assertNull(seen.poll(500, TimeUnit.MILLISECONDS))
        // Closed again by two servers: directly first again, what was learned before forgotten.
        http(exchanger, 105, Exchanger.CARRY_DOH, server, known = "127.0.0.6", name = "relay-d.dnslab.test")
        reply()
        val again = exchanger.closure(0)
        assertTrue(again != null && again != closing)
        assertFalse(route.proxyFirst(closure = again))
    }

    /** A failure that is the server's, on both ways, teaches nothing: the order stays. */
    @Test
    fun aServersOwnFailureTeachesNoWay() {
        val server = webServer()
        val seen = ArrayBlockingQueue<String>(4)
        val route = route(connectProxy(seen, 200))
        val exchanger = exchanger(listOf(certificate("ca")), route)
        // A pin that matches nothing of the chain: tampering, whichever way.
        http(exchanger, 64, Exchanger.CARRY_DOH, server, pins = "sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
        assertEquals(Exchanger.TAMPERED, reply().second)
        assertFalse(route.proxyFirst())
    }

    /**
     * The process's own `ProxySelector`, which Android sets by the start order (measurements 7.1, point 3), never
     * decides: with one naming a proxy and none from the network beneath, the exchange goes directly.
     */
    @Test
    fun theProcesssOwnProxySelectorNeverDecides() {
        val before = java.net.ProxySelector.getDefault()
        val seen = ArrayBlockingQueue<String>(4)
        val proxy = connectProxy(seen, 200)
        try {
            java.net.ProxySelector.setDefault(object : java.net.ProxySelector() {
                override fun select(uri: java.net.URI?) =
                    listOf(java.net.Proxy(java.net.Proxy.Type.HTTP, InetSocketAddress(InetAddress.getLoopbackAddress(), proxy.localPort)))

                override fun connectFailed(uri: java.net.URI?, sa: java.net.SocketAddress?, ioe: java.io.IOException?) = Unit
            })
            val server = webServer()
            server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(byteArrayOf(1))).build())
            http(exchanger(listOf(certificate("ca")), null), 63, Exchanger.CARRY_DOH, server)
            assertEquals(Exchanger.OK, reply().second)
            assertNull(seen.poll(500, TimeUnit.MILLISECONDS))
        } finally {
            java.net.ProxySelector.setDefault(before)
        }
    }
}
