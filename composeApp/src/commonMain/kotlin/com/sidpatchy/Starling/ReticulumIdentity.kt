package com.sidpatchy.Starling

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ReticulumIdentityInfo(val hash: String, val deliveryAddress: String)

sealed interface ReticulumIdentityState {
    data object Loading : ReticulumIdentityState
    data object Missing : ReticulumIdentityState
    data class Available(val identity: ReticulumIdentityInfo) : ReticulumIdentityState
    data class Failed(val message: String) : ReticulumIdentityState
}

/** Private-key operations stay out of chat persistence and UI state. */
interface ReticulumIdentityStore {
    suspend fun status(): ReticulumIdentityInfo?
    /** A null key requests explicit creation; an import must validate before replacing the old file. */
    suspend fun save(imported: ByteArray?): ReticulumIdentityInfo
    suspend fun export(): ByteArray
    suspend fun delete()
}

/** Platform document dialogs; cancellation returns null/false rather than an error. */
interface ReticulumIdentityFiles {
    suspend fun importFile(): ByteArray?
    suspend fun exportFile(bytes: ByteArray, suggestedName: String): Boolean
}

class ReticulumIdentityManager(
    private val store: ReticulumIdentityStore,
    private val files: ReticulumIdentityFiles,
    private val nodeController: ReticulumNodeController,
    private val onIdentityChanged: (ReticulumIdentityInfo?) -> Unit = {},
) {
    private val operations = Mutex()
    private val _state = MutableStateFlow<ReticulumIdentityState>(ReticulumIdentityState.Loading)
    val state: StateFlow<ReticulumIdentityState> = _state.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    suspend fun refresh() = operation {
        try {
            update(store.status())
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            _state.value = ReticulumIdentityState.Failed(error.message ?: "Could not load the identity.")
            onIdentityChanged(null)
            throw error
        }
        true
    }

    suspend fun create() = operation {
        requireStoppedNode()
        update(store.save(null))
        true
    }

    suspend fun importIdentity() = operation {
        requireStoppedNode()
        val bytes = files.importFile() ?: return@operation false
        try {
            require(bytes.size == PRIVATE_IDENTITY_BYTES) { "Choose a standard 64-byte Reticulum private identity file." }
            requireStoppedNode()
            update(store.save(bytes))
            true
        } finally {
            bytes.fill(0)
        }
    }

    suspend fun exportIdentity() = operation {
        val identity = (_state.value as? ReticulumIdentityState.Available)?.identity
            ?: error("There is no valid identity to export.")
        val bytes = store.export()
        try {
            check(bytes.size == PRIVATE_IDENTITY_BYTES) { "The saved identity has an invalid size." }
            files.exportFile(bytes, "starling-${identity.hash}.rnsidentity")
        } finally {
            bytes.fill(0)
        }
    }

    suspend fun delete() = operation {
        requireStoppedNode()
        store.delete()
        update(null)
        true
    }

    private suspend fun requireStoppedNode() {
        nodeController.refreshState()
        check(nodeController.state.value == ReticulumNodeState.Stopped) {
            "Disconnect the Reticulum node before creating, importing, or deleting an identity."
        }
    }

    private fun update(identity: ReticulumIdentityInfo?) {
        _state.value = identity?.let(ReticulumIdentityState::Available) ?: ReticulumIdentityState.Missing
        onIdentityChanged(identity)
    }

    private suspend fun operation(action: suspend () -> Boolean): Boolean = operations.withLock {
        _busy.value = true
        _error.value = null
        try {
            action()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            _error.value = error.message ?: "Could not complete the identity operation."
            false
        } finally {
            _busy.value = false
        }
    }
}

internal const val PRIVATE_IDENTITY_BYTES = 64
