package com.sidpatchy.Starling

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class SdkReticulumNodeTest {
    @Test
    fun readsExistingRawKeyWithoutRotationAndRejectsCorruption() = runBlocking {
        val directory = Files.createTempDirectory("starling-identity").toFile()
        val node = SdkReticulumNode(directory.path)
        val store = node.identityStore
        val file = directory.resolve("starling_identity")
        try {
            assertNull(store.status())
            assertFalse(file.exists())
            val key = ByteArray(64) { it.toByte() }
            file.writeBytes(key)
            // SHA-256 of the concatenated OpenSSL X25519 and Ed25519 public keys, then lxmf.delivery.
            val known = ReticulumIdentityInfo("aca31af0441d81dbec71e82da0b4b5f5", "fae321c442e3c9bdcd7a3e79d850e03c")
            assertEquals(known, store.status())
            assertEquals(known.deliveryAddress, memberAddress(known.hash))
            assertFailsWith<IllegalStateException> { store.save(null) }
            assertContentEquals(key, store.export())
            file.writeBytes(key.copyOf(63))
            assertFailsWith<IllegalStateException> { store.status() }
            assertEquals(63L, file.length())
            assertEquals(known, store.save(key))
            assertContentEquals(key, file.readBytes())
            store.delete()
            assertNull(store.status())
        } finally {
            node.close()
            directory.deleteRecursively()
        }
    }

    @Test
    fun signedDirectMessageCrossesIfacAndNodeRestartsWithSameAddress() = runBlocking {
        val directory = Files.createTempDirectory("starling-nodes").toFile()
        val alice = SdkReticulumNode(directory.resolve("alice").path)
        val bob = SdkReticulumNode(directory.resolve("bob").path)
        try {
            val sender = alice.identityStore.save(null)
            val recipient = bob.identityStore.save(null)
            ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { listener ->
                listener.soTimeout = 5_000
                val peer = ReticulumTcpPeer("127.0.0.1", listener.localPort, "starling", "test network")
                val config = ReticulumNodeConfig(tcpPeers = listOf(peer))
                alice.start(config)
                bob.start(config)
                assertIs<ReticulumNodeState.Running>(alice.state.value)
                assertIs<ReticulumNodeState.Running>(bob.state.value)
                assertFailsWith<IllegalStateException> { alice.identityStore.delete() }
                listener.accept().use { left ->
                    listener.accept().use { right ->
                        relay(left, right)
                        relay(right, left)
                        alice.transport.announce()
                        bob.transport.announce()
                        alice.transport.disconnect() // Leaving chat must keep the inbox running.
                        withTimeout(15_000) {
                            val received = async(start = CoroutineStart.UNDISPATCHED) {
                                bob.transport.events.filterIsInstance<ReticulumEvent.DirectMessage>().first().message
                            }
                            val sent = async(start = CoroutineStart.UNDISPATCHED) {
                                alice.transport.events.filterIsInstance<ReticulumEvent.DirectMessage>().first().message
                            }
                            alice.transport.sendDirectMessage(recipient.deliveryAddress, "Hello 🐦")
                            assertEquals("sent", sent.await().deliveryState)
                            assertTrue(sent.await().isMine)
                            assertEquals(recipient.deliveryAddress, sent.await().address)
                            assertEquals(sent.await().id, received.await().id)
                            assertEquals(sender.deliveryAddress, received.await().address)
                            assertEquals("Hello 🐦", received.await().body)
                            assertFalse(received.await().isMine)
                        }
                    }
                }
                alice.disconnect()
                assertFalse(alice.transport.nodeReady.value)
                assertNull(alice.transport.localDeliveryAddress.value)
                alice.start(config)
                assertEquals(sender.deliveryAddress, alice.transport.localDeliveryAddress.value)
            }
        } finally {
            alice.close()
            bob.close()
            directory.deleteRecursively()
        }
    }

    private fun relay(source: Socket, destination: Socket) = thread(isDaemon = true) {
        try {
            source.getInputStream().copyTo(destination.getOutputStream())
        } catch (error: SocketException) {
            if (!source.isClosed && !destination.isClosed) throw error
        }
    }
}
