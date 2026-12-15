package com.sidpatchy.Starling

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.freetakteam.lxmf.easy.LxmfEasyClient
import org.freetakteam.lxmf.easy.LxmfEasyError
import org.freetakteam.lxmf.easy.LxmfEvent

/** One RRC hub per node. Link activation and hub WELCOME are separate handshakes. */
internal class RrcSession(
    private val scope: CoroutineScope,
    private val emit: suspend (ReticulumEvent) -> Unit,
) {
    val state = MutableStateFlow<ReticulumConnectionState>(ReticulumConnectionState.Disconnected)
    private val operations = Mutex()
    private var current: Hub? = null

    private inner class Hub(
        val client: LxmfEasyClient,
        val link: String,
        val identity: String,
        val name: String,
    ) {
        val joining = mutableSetOf<String>()
        val joined = mutableSetOf<String>()
        val leaving = mutableSetOf<String>()
        val pending = mutableListOf<RrcPacket>()
        var watchdog: Job? = null
        var presence: Job? = null
        var ping: ByteArray? = null

        suspend fun send(type: RrcType, room: String? = null, body: Any? = null, nick: String? = name) =
            client.sendLink(link, RrcPacket(type, identity, room, body, nick).encode())

        fun timer(block: suspend () -> Unit) = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                operations.withLock {
                    if (current === this@Hub) end(ReticulumConnectionState.Failed(e.message ?: "RRC Link failed"))
                }
            }
        }

        fun welcome(hubName: String?) {
            watchdog?.cancel()
            state.value = ReticulumConnectionState.Connected(hubName)
            watchdog = timer {
                while (true) {
                    delay(45_000)
                    operations.withLock {
                        ping = rrcNonce()
                        send(RrcType.PING, body = ping, nick = null)
                    }
                    delay(15_000)
                    operations.withLock { check(ping == null) { "The RRC hub did not respond to PING." } }
                }
            }
            presence = timer {
                while (true) {
                    delay(300_000)
                    operations.withLock {
                        for (room in joined) send(RrcType.NOTICE, room, RRC_PRESENCE_NOTICE_BODY)
                    }
                }
            }
        }

        suspend fun receive(packet: RrcPacket) {
            val room = packet.room.orEmpty()
            val key = room.lowercase()
            val body = packet.body
            when (packet.type) {
                RrcType.WELCOME -> if (state.value == ReticulumConnectionState.Connecting) {
                    welcome((body as? Map<*, *>)?.get(0L) as? String)
                }
                RrcType.PING -> send(RrcType.PONG, packet.room, body, null)
                RrcType.PONG -> if (body is ByteArray && body.contentEquals(ping)) ping = null
                RrcType.ERROR -> {
                    if (joining.remove(key)) pending.removeAll { it.room.equals(room, true) }
                    leaving.remove(key)
                    emit(ReticulumEvent.Error(body as? String ?: "RRC hub error", packet.room, packet.timestamp))
                }
                RrcType.JOINED, RrcType.PARTED -> {
                    if (room.isBlank()) return
                    val members = (body as? List<*>).orEmpty().mapNotNull { item ->
                        val id = when (item) {
                            is ByteArray -> item.toHexString()
                            is String -> item
                            else -> return@mapNotNull null
                        }
                        ChatMember(id, id.take(12), id == identity, memberAddress(id))
                    }
                    if (packet.type == RrcType.JOINED) {
                        if (joining.remove(key)) {
                            joined.add(key)
                            emit(ReticulumEvent.RoomJoined(room))
                            if (members.isNotEmpty()) emit(ReticulumEvent.MembersChanged(room, members))
                            try {
                                send(RrcType.NOTICE, room, RRC_PRESENCE_NOTICE_BODY)
                            } catch (e: LxmfEasyError) {
                                emit(ReticulumEvent.Error(e.reason, room))
                            }
                            for (msg in pending.filter { it.room.equals(room, true) }) {
                                pending.remove(msg)
                                try {
                                    client.sendLink(link, msg.encode())
                                } catch (e: LxmfEasyError) {
                                    emit(ReticulumEvent.Error(e.reason, room))
                                }
                            }
                        } else for (member in members) {
                            val named = packet.nickname?.takeIf { it.isNotBlank() }?.let { member.copy(displayName = it) }
                            emit(ReticulumEvent.MemberJoined(room, named ?: member, packet.timestamp))
                        }
                    } else if (leaving.remove(key)) {
                        joined.remove(key)
                        emit(ReticulumEvent.RoomLeft(room))
                    } else for (member in members) {
                        emit(ReticulumEvent.MemberLeft(room, member.id, packet.timestamp))
                    }
                }
                RrcType.MSG, RrcType.NOTICE, RrcType.ACTION -> {
                    if (room.isBlank() && packet.type != RrcType.NOTICE) return
                    val text = if (body is ByteArray) body.decodeToString() else body as? String ?: return
                    emit(ReticulumEvent.RoomMessageReceived(RrcRoomMessage(
                        packet.id, room, packet.sender, packet.nickname.orEmpty().ifBlank { packet.sender.take(12) },
                        text, packet.timestamp, isAction = packet.type == RrcType.ACTION,
                        isNotice = packet.type == RrcType.NOTICE, isMine = packet.sender == identity,
                        senderLxmfAddress = memberAddress(packet.sender),
                    )))
                }
                else -> Unit
            }
        }
    }

    suspend fun connect(client: LxmfEasyClient, config: ReticulumConnectionConfig) = operations.withLock {
        end(ReticulumConnectionState.Connecting)
        try {
            val identity = client.identities().single().hash
            val name = config.displayName.trim().ifBlank { "Starling" }.takeWhileUtf8(32)
            val link = client.openLink(config.hubDestination.trim(), "rrc", "hub", 45_000)
            val hub = Hub(client, link, identity, name)
            current = hub
            emit(ReticulumEvent.LocalMemberChanged(ChatMember(identity, name, isSelf = true)))
            client.identifyLink(link)
            hub.send(RrcType.HELLO, body = mapOf(0 to "Starling", 1 to "0.1.0", 2 to emptyMap<Int, Int>()))
            hub.watchdog = hub.timer {
                delay(30_000)
                error("The RRC hub did not send WELCOME within 30 seconds.")
            }
        } catch (e: Exception) {
            end(ReticulumConnectionState.Failed(e.message ?: "Could not open the RRC Link."))
            if (e is CancellationException) throw e
        }
    }

    suspend fun receive(event: LxmfEvent) = operations.withLock {
        val hub = current ?: return@withLock
        when (event) {
            is LxmfEvent.LinkClosed -> if (event.linkId == hub.link) {
                end(ReticulumConnectionState.Failed("RRC Link closed."), close = false)
            }
            is LxmfEvent.LinkData -> if (event.linkId == hub.link) {
                val packet = try {
                    RrcPacket.decode(event.data)
                } catch (_: Exception) {
                    emit(ReticulumEvent.Error("Invalid RRC packet."))
                    return@withLock
                }
                if (packet != null) hub.receive(packet)
            }
            else -> Unit
        }
    }

    suspend fun disconnect() = operations.withLock { end(ReticulumConnectionState.Disconnected) }

    private suspend fun end(next: ReticulumConnectionState, close: Boolean = true) = withContext(NonCancellable) {
        val hub = current
        current = null
        state.value = next
        if (hub != null) {
            hub.watchdog?.cancel()
            hub.presence?.cancel()
            if (close) try {
                hub.client.closeLink(hub.link)
            } catch (e: LxmfEasyError) {
                emit(ReticulumEvent.Error(e.reason))
            }
        }
    }

    private fun connected(): Hub {
        check(state.value is ReticulumConnectionState.Connected) { "Connect to the RRC hub first." }
        return checkNotNull(current)
    }

    suspend fun join(room: String) = operations.withLock { join(connected(), room) }

    private suspend fun join(hub: Hub, room: String) {
        require(room.isNotBlank() && room.encodeToByteArray().size <= 64) { "Invalid RRC room name." }
        val key = room.lowercase()
        if (key !in hub.joining && key !in hub.joined) {
            hub.send(RrcType.JOIN, room)
            hub.joining.add(key)
            hub.leaving.remove(key)
        }
    }

    suspend fun leave(room: String) = operations.withLock {
        val hub = connected()
        require(room.isNotBlank() && room.encodeToByteArray().size <= 64) { "Invalid RRC room name." }
        hub.send(RrcType.PART, room)
        hub.leaving.add(room.lowercase())
        hub.joining.remove(room.lowercase())
        hub.pending.removeAll { it.room.equals(room, true) }
        Unit
    }

    suspend fun send(room: String, body: String, action: Boolean) = operations.withLock {
        val hub = connected()
        val type = if (action) RrcType.ACTION else RrcType.MSG
        if (room.lowercase() in hub.joined) hub.send(type, room, body)
        else {
            check(hub.pending.size < 32) { "Too many messages awaiting JOIN." }
            join(hub, room)
            hub.pending += RrcPacket(type, hub.identity, room, body, hub.name)
        }
    }
}

private fun String.takeWhileUtf8(limit: Int): String {
    var result = take(limit)
    while (result.encodeToByteArray().size > limit || result.last().isHighSurrogate()) result = result.dropLast(1)
    return result
}
