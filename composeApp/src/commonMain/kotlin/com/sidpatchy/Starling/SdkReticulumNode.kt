package com.sidpatchy.Starling

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.freetakteam.lxmf.easy.LxmfEasyClient
import org.freetakteam.lxmf.easy.LxmfEvent
import org.freetakteam.lxmf.easy.SendRequest
import org.freetakteam.lxmf.easy.SubscriptionStart
import org.freetakteam.lxmf.easy.TcpPeer
import kotlin.time.Clock
import kotlin.uuid.Uuid

/** Owns one native runtime. Leaving a hub must not disconnect the LXMF inbox. */
class SdkReticulumNode(identityDirectory: String) : ReticulumNodeController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycle = Mutex()
    private val nodeState = MutableStateFlow<ReticulumNodeState>(ReticulumNodeState.Stopped)
    private val ready = MutableStateFlow(false)
    private val address = MutableStateFlow<String?>(null)
    private val incoming = MutableSharedFlow<ReticulumEvent>(extraBufferCapacity = 128)
    private val rrc = RrcSession(scope, incoming::emit)
    private val keys = SdkIdentityStore(identityDirectory, lifecycle) { nodeState.value == ReticulumNodeState.Stopped }
    private var client: LxmfEasyClient? = null
    private var collector: Job? = null
    private var announcements: Job? = null
    override val state = nodeState.asStateFlow()
    override val isSupported = true
    val identityStore: ReticulumIdentityStore get() = keys

    override suspend fun start(config: ReticulumNodeConfig) = withContext(Dispatchers.IO) {
        lifecycle.withLock {
            check(scope.isActive) { "The Reticulum node has been closed." }
            if (client != null) return@withLock
            nodeState.value = ReticulumNodeState.Starting(config.mode)
            try {
                require(config.mode == ReticulumRuntimeMode.EMBEDDED) { "The SDK requires an embedded TCP node." }
                require(config.rnodeInterfaces.isEmpty() && !config.blePeeringEnabled) {
                    "This SDK supports TCP peers only."
                }
                config.validationError()?.let { error(it) }
                val peers = config.tcpPeers.map { peer ->
                    val host = if (':' in peer.host) "[${peer.host}]" else peer.host
                    TcpPeer("$host:${peer.port}", peer.ifacNetworkName?.ifBlank { null }, peer.ifacPassphrase?.ifBlank { null })
                }
                val key = keys.readKey()
                val local: String
                val sdk: LxmfEasyClient
                try {
                    local = LxmfEasyClient.deliveryAddressFor(key)
                    sdk = LxmfEasyClient.embedded(key, peers)
                } finally {
                    key.fill(0)
                }
                client = sdk
                sdk.start()
                val identity = sdk.identities().single()
                incoming.emit(ReticulumEvent.LocalIdentityChanged(identity.hash))
                address.value = local
                ready.value = true
                nodeState.value = ReticulumNodeState.Running(
                    config.mode, config.tcpPeers, emptySet(), tcpStatusKnown = false,
                )
                collector = scope.launch { collect(sdk, local) }
                announcements = scope.launch {
                    // Startup creates asynchronous interfaces. Announce after they have had time to connect.
                    delay(1_000)
                    while (true) {
                        try {
                            sdk.announce()
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            incoming.emit(ReticulumEvent.LxmfError(e.message ?: "LXMF announce failed."))
                        }
                        delay(300_000)
                    }
                }
            } catch (e: Exception) {
                shutdown()
                if (e is CancellationException) throw e
                nodeState.value = ReticulumNodeState.Failed(e.message ?: "Could not start LXMF.")
            }
        }
    }

    private suspend fun collect(sdk: LxmfEasyClient, local: String) {
        try {
            sdk.events(SubscriptionStart.Replay).collect { event ->
                when (event) {
                    is LxmfEvent.InboundMessage -> {
                        val sender = event.source?.let(::normalizeLxmfAddress)
                        val id = event.messageId
                        val text = event.content
                        if (event.signatureValid == true && event.destination == local && sender != null &&
                            id != null && text != null
                        ) {
                            incoming.emit(ReticulumEvent.DirectMessage(LxmfDirectMessage(
                                id, sender, sender.take(12), text, Clock.System.now().toEpochMilliseconds(), false,
                            )))
                        }
                    }
                    is LxmfEvent.StreamGapDetected -> incoming.emit(ReticulumEvent.LxmfError(
                        "Missed ${event.droppedCount} network events. Reconnect to refresh room state.",
                    ))
                    is LxmfEvent.LinkClosed, is LxmfEvent.LinkData -> try {
                        rrc.receive(event)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        incoming.emit(ReticulumEvent.Error(e.message ?: "Could not process RRC event."))
                    }
                    else -> Unit
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            lifecycle.withLock {
                if (client === sdk) {
                    collector = null
                    shutdown()
                    nodeState.value = ReticulumNodeState.Failed(e.message ?: "Lost the LXMF event stream.")
                }
            }
        }
    }

    override suspend fun disconnect() = lifecycle.withLock { shutdown() }

    private suspend fun shutdown() = withContext(NonCancellable + Dispatchers.IO) {
        ready.value = false
        address.value = null
        announcements?.cancelAndJoin()
        collector?.cancelAndJoin()
        announcements = null
        collector = null
        try {
            rrc.disconnect()
        } finally {
            client?.close()
            client = null
            nodeState.value = ReticulumNodeState.Stopped
        }
    }

    suspend fun close() = lifecycle.withLock {
        scope.cancel()
        shutdown()
    }

    private fun active() = checkNotNull(client) { "Start the Reticulum node first." }

    val transport: ReticulumTransport = object : ReticulumTransport {
        override val state = rrc.state.asStateFlow()
        override val nodeReady = ready.asStateFlow()
        override val localDeliveryAddress = address.asStateFlow()
        override val events = incoming.asSharedFlow()

        override suspend fun connect(config: ReticulumConnectionConfig) = lifecycle.withLock {
            rrc.connect(active(), config)
        }
        override suspend fun disconnect() = rrc.disconnect()
        override suspend fun joinRoom(roomId: String) = rrc.join(roomId)
        override suspend fun leaveRoom(roomId: String) = rrc.leave(roomId)
        override suspend fun sendRoomMessage(roomId: String, body: String, isAction: Boolean) =
            rrc.send(roomId, body, isAction)

        override suspend fun sendDirectMessage(address: String, body: String) = lifecycle.withLock {
            val destination = requireNotNull(normalizeLxmfAddress(address)) { "Invalid LXMF destination." }
            val sdk = active()
            val receipt = sdk.send(SendRequest(
                source = checkNotNull(localDeliveryAddress.value), destination = destination,
                payload = mapOf("content" to body), correlationId = Uuid.random().toString(),
                ttlMs = 30_000, deliveryMethod = "opportunistic",
            ))
            incoming.emit(ReticulumEvent.DirectMessage(LxmfDirectMessage(
                receipt.messageId, destination, "you", body, Clock.System.now().toEpochMilliseconds(),
                isMine = true, deliveryState = "sent",
            )))
        }

        // The SDK has no display-name field on embedded announces. RRC sends the configured nickname.
        override suspend fun setLocalDisplayName(displayName: String) = Unit
        override suspend fun announce() = lifecycle.withLock { active().announce() }
    }
}
