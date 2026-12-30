package com.sidpatchy.Starling

import androidx.compose.ui.window.ComposeUIViewController
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIViewController

/** iOS host for the shared preview and live RNS/RRC/LXMF repository. */
fun MainViewController(dataDirectory: String, documents: IosIdentityDocuments): UIViewController = ComposeUIViewController {
    val foregroundEvents = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    DisposableEffect(Unit) {
        val observer = NSNotificationCenter.defaultCenter.addObserverForName(
            UIApplicationDidBecomeActiveNotification,
            null,
            NSOperationQueue.mainQueue,
        ) {
            foregroundEvents.tryEmit(Unit)
        }
        onDispose { NSNotificationCenter.defaultCenter.removeObserver(observer) }
    }
    val nodeController = remember(dataDirectory) { SdkReticulumNode("$dataDirectory/reticulum") }
    val repository = remember(nodeController) {
        ReticulumChatRepository(
            preview = LocalPreviewChatRepository(),
            transport = nodeController.transport,
            stateStore = IosChatStateStore(dataDirectory),
        )
    }
    DisposableEffect(repository) {
        onDispose {
            CoroutineScope(Dispatchers.Default).launch {
                nodeController.close()
                repository.close()
            }
        }
    }
    val identityManager = remember(nodeController, documents) {
        ReticulumIdentityManager(
            store = nodeController.identityStore,
            files = IosIdentityFiles(documents),
            nodeController = nodeController,
            onIdentityChanged = { repository.updateManagedIdentity(it?.hash) },
        )
    }
    CompositionLocalProvider(LocalStarlingUiStyle provides StarlingUiStyle.IOS) {
        StarlingApp(
            repository = repository,
            nodeController = nodeController,
            liveChatRepository = repository,
            identityManager = identityManager,
            foregroundEvents = foregroundEvents,
        )
    }
}
