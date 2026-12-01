package org.visadahyu.datapavan.network.dns

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * C1 (W9, the threat model's fixes; its audit's K2): the Kotlin side's SOCKS5 client, which carries ODoH and the chained
 * apps' other questions through the tool, writes nothing to the tool's port until Android names the tool as its owner.
 * The port is played by a listener on this computer's loopback that counts what it reads and answers as a proxy with a
 * password would; Android's lookup by a function that names an owner only for the port's own end, asked as `local`.
 */
class ToolSocketTest {
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val received = AtomicInteger()

    init {
        thread(isDaemon = true) {
            while (true) {
                val client = try {
                    server.accept()
                } catch (e: SocketException) {
                    break
                }
                thread(isDaemon = true) {
                    client.use {
                        val input = it.getInputStream()
                        val output = it.getOutputStream()
                        val buffer = ByteArray(512)
                        var step = 0
                        while (true) {
                            val n = try {
                                input.read(buffer)
                            } catch (e: SocketException) {
                                -1
                            }
                            if (n < 0) break
                            received.addAndGet(n)
                            // The greeting, the password, the request: method 2, the password taken, the request granted.
                            val reply = when (step++) {
                                0 -> byteArrayOf(5, 2)
                                1 -> byteArrayOf(1, 0)
                                else -> byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 53)
                            }
                            output.write(reply)
                            output.flush()
                        }
                    }
                }
            }
        }
    }

    @After
    fun close() = server.close()

    private val proxy = InetSocketAddress(InetAddress.getLoopbackAddress(), server.localPort)
    private val destination = InetSocketAddress(InetAddress.getByAddress(byteArrayOf(9, 9, 9, 9)), 853)

    /** Android's answer [owner] for the port's end asked the right way round, none otherwise. */
    private fun socket(vararg owners: Int?): Pair<ToolSocket, AtomicInteger> {
        val asked = AtomicInteger()
        return ToolSocket(proxy, USER, PASSWORD, TOOL, { local, remote ->
            val i = asked.getAndIncrement()
            if (local.port == server.localPort && remote.port != server.localPort) owners[minOf(i, owners.size - 1)] else null
        }, pause = {}) to asked
    }

    private fun settle() = Thread.sleep(100)

    @Test
    fun aStrangerOnThePortGetsNoByte() {
        for (owners in listOf(arrayOf<Int?>(STRANGER), arrayOf<Int?>(null), arrayOf<Int?>(0))) {
            received.set(0)
            val (socket, _) = socket(*owners)
            try {
                socket.connect(destination, 1_000)
                fail("${owners.toList()}: connected")
            } catch (e: SocketException) {
                // Refused before the first byte.
            }
            assertTrue("${owners.toList()}: closed", socket.isClosed)
            settle()
            assertEquals("${owners.toList()}: no greeting, no password", 0, received.get())
        }
    }

    @Test
    fun theToolNamedGetsTheHandshake() {
        val (socket, asked) = socket(0, TOOL)
        socket.use {
            it.connect(destination, 1_000)
            assertEquals("root's 0 asked again once", 2, asked.get())
            assertEquals("the destination's address, not the proxy's", destination.address, it.inetAddress)
        }
        settle()
        assertTrue("the handshake and the password went", received.get() > 3 + 2 + USER.size + PASSWORD.size)
    }

    private companion object {
        const val TOOL = 10_200
        const val STRANGER = 10_666
        val USER = "datapavan".toByteArray()
        val PASSWORD = "a-password".toByteArray()
    }
}
