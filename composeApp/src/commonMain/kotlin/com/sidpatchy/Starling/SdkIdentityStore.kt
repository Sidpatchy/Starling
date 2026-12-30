package com.sidpatchy.Starling

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath
import org.freetakteam.lxmf.easy.LxmfEasyClient
import kotlin.uuid.Uuid

/** The same raw 64 bytes and app-private location as previous Starling releases. */
internal class SdkIdentityStore(
    directory: String,
    private val lifecycle: Mutex,
    private val stopped: () -> Boolean,
) : ReticulumIdentityStore {
    private val fs = FileSystem.SYSTEM
    private val path = directory.toPath() / "starling_identity"

    // Caller holds the lifecycle mutex. Never replace a missing or corrupt key on startup.
    fun readKey(): ByteArray {
        check(fs.exists(path)) { "Create or import an identity before starting the node." }
        return fs.read(path) {
            check(requireKeySize()) { "Invalid Reticulum private identity." }
            readByteArray(PRIVATE_IDENTITY_BYTES.toLong())
        }
    }

    private fun okio.BufferedSource.requireKeySize() =
        request(PRIVATE_IDENTITY_BYTES.toLong()) && !request(PRIVATE_IDENTITY_BYTES + 1L)

    private suspend fun info(key: ByteArray): ReticulumIdentityInfo {
        val address = LxmfEasyClient.deliveryAddressFor(key)
        // An offline client exposes the public identity hash without opening any interfaces.
        val hash = LxmfEasyClient.embedded(key).use { client ->
            client.start()
            client.identities().single().hash
        }
        return ReticulumIdentityInfo(hash, address)
    }

    override suspend fun status() = withContext(Dispatchers.IO) {
        lifecycle.withLock {
            if (!fs.exists(path)) return@withLock null
            val key = readKey()
            try { info(key) } finally { key.fill(0) }
        }
    }

    override suspend fun save(imported: ByteArray?) = withContext(Dispatchers.IO) {
        lifecycle.withLock {
            check(stopped()) { "Disconnect the node before replacing its identity." }
            check(imported != null || !fs.exists(path)) { "An identity already exists. Export or delete it first." }
            val key = imported ?: LxmfEasyClient.createIdentity()
            try {
                val identity = info(key)
                val parent = checkNotNull(path.parent)
                fs.createDirectories(parent)
                val temp = parent / ".starling_identity-${Uuid.random()}.tmp"
                try {
                    fs.write(temp, mustCreate = true) { write(key) }
                    fs.atomicMove(temp, path)
                } finally {
                    fs.delete(temp, mustExist = false)
                }
                identity
            } finally {
                if (imported == null) key.fill(0)
            }
        }
    }

    override suspend fun export(): ByteArray = withContext(Dispatchers.IO) {
        lifecycle.withLock { readKey() }
    }

    override suspend fun delete() = withContext(Dispatchers.IO) {
        lifecycle.withLock {
            check(stopped()) { "Disconnect the node before deleting its identity." }
            fs.delete(path, mustExist = false)
        }
    }
}
