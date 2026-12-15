package com.sidpatchy.Starling

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.freetakteam.lxmf.easy.*

class RrcSessionTest {
    @Test
    fun unresponsiveHubIsTornDownOnWelcomeAndPongTimeouts() = runTest {
        val session = RrcSession(backgroundScope) {}
        val config = ReticulumConnectionConfig("a".repeat(32), "Avery", "network")
        val silent = RecordingLink()
        session.connect(LxmfEasyClient(silent), config)
        delay(30_001)
        assertIs<ReticulumConnectionState.Failed>(session.state.value)
        assertEquals("active", silent.closed)

        val link = RecordingLink()
        session.connect(LxmfEasyClient(link), config)
        session.receive(LxmfEvent.LinkData(1, "active", RrcPacket(RrcType.WELCOME, config.hubDestination).encode()))
        delay(45_001)
        assertEquals(RrcType.PING, link.sent.last().type)
        val wrongPong = RrcPacket(RrcType.PONG, config.hubDestination, body = byteArrayOf(0))
        session.receive(LxmfEvent.LinkData(2, "active", wrongPong.encode()))
        delay(15_000)
        assertIs<ReticulumConnectionState.Failed>(session.state.value)
        assertEquals("active", link.closed)
    }

    @Test
    fun v1WireVectorAndMalformedFrames() {
        // {0:1, 1:20, 2:h'0102030405060708', 3:1000, 4:h'00…0f', 5:"room", 6:"hi", 7:"A"}
        val bytes = ("a80001011402480102030405060708031903e80450000102030405060708090a0b0c0d0e0f" +
            "0564726f6f6d06626869076141").hexToByteArray()
        val message = RrcPacket(RrcType.MSG, "000102030405060708090a0b0c0d0e0f", "room", "hi", "A", "0102030405060708", 1000)
        assertContentEquals(bytes, message.encode())
        assertEquals(message, RrcPacket.decode(bytes))
        assertFails { RrcPacket.decode(bytes + 0.toByte()) }
        assertFails { RrcPacket.decode("a1009affffffff".hexToByteArray()) }
        assertFails { RrcPacket.decode("a200010002".hexToByteArray()) }
    }

    @Test
    fun waitsForWelcomeAndJoinAndIgnoresStaleLinkEvents() = runTest {
        val events = mutableListOf<ReticulumEvent>()
        val session = RrcSession(backgroundScope) { events += it }
        val link = RecordingLink()
        val remote = "a".repeat(32)
        suspend fun receive(packet: RrcPacket, id: String = "active") =
            session.receive(LxmfEvent.LinkData(1, id, packet.encode()))
        session.connect(LxmfEasyClient(link), ReticulumConnectionConfig(remote, "Avery", "network"))
        assertEquals(RrcType.HELLO, link.sent.single().type)
        assertEquals("Avery", link.sent.single().nickname)
        val welcome = RrcPacket(RrcType.WELCOME, remote, body = mapOf(0 to "Hub"))
        receive(welcome, "stale")
        assertEquals(ReticulumConnectionState.Connecting, session.state.value)
        receive(welcome)
        assertEquals(ReticulumConnectionState.Connected("Hub"), session.state.value)
        session.join("chat")
        session.send("chat", "waves", true)
        assertEquals(listOf(RrcType.HELLO, RrcType.JOIN), link.sent.map { it.type })
        receive(RrcPacket(RrcType.JOINED, remote, "chat", listOf(remote.hexToByteArray())))
        assertTrue(events.contains(ReticulumEvent.RoomJoined("chat")))
        assertEquals(RrcType.ACTION, link.sent.last().type)
        assertEquals("waves", link.sent.last().body)
        val ping = byteArrayOf(1, 0, -1)
        receive(RrcPacket(RrcType.PING, remote, body = ping))
        assertEquals(RrcType.PONG, link.sent.last().type)
        assertContentEquals(ping, link.sent.last().body as ByteArray)
        receive(RrcPacket(RrcType.MSG, remote, "chat", "hello", "Mira"))
        val received = assertIs<ReticulumEvent.RoomMessageReceived>(events.last()).message
        assertEquals("Mira", received.senderName)
        assertEquals("hello", received.body)
        session.receive(LxmfEvent.LinkClosed(2, "stale"))
        assertIs<ReticulumConnectionState.Connected>(session.state.value)
        session.disconnect()
        assertEquals("active", link.closed)
        assertEquals(ReticulumConnectionState.Disconnected, session.state.value)
    }

    private class RecordingLink : LxmfEasyBackend {
        val sent = mutableListOf<RrcPacket>()
        var closed: String? = null
        private var identified = false
        override suspend fun identities() = listOf(Identity("b".repeat(32), "", null))
        override suspend fun openLink(destination: String, appName: String, aspects: String, timeoutMs: Int): String {
            assertEquals("rrc.hub", "$appName.$aspects")
            return "active"
        }
        override suspend fun identifyLink(linkId: String) { identified = true }
        override suspend fun sendLink(linkId: String, data: ByteArray) {
            assertTrue(identified)
            sent += checkNotNull(RrcPacket.decode(data))
        }
        override suspend fun closeLink(linkId: String) { closed = linkId }
        override suspend fun start(config: Config) = error("Not used")
        override suspend fun stop(mode: ShutdownMode) = Unit
        override suspend fun send(request: SendRequest) = error("Not used")
        override fun events(start: SubscriptionStart) = emptyFlow<LxmfEvent>()
    }
}
