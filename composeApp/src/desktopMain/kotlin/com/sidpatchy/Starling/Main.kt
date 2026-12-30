package com.sidpatchy.Starling

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.runtime.remember
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.painterResource
import com.sidpatchy.Starling.generated.resources.Res
import com.sidpatchy.Starling.generated.resources.starling_app_icon

fun main() = application {
    val storage = remember { DesktopChatStateStore() }
    val nodeController = remember { SdkReticulumNode(storage.identityDirectory()) }
    val chatRepository = remember {
        ReticulumChatRepository(LocalPreviewChatRepository(), nodeController.transport, storage)
    }
    val identityManager = remember {
        ReticulumIdentityManager(
            store = nodeController.identityStore,
            files = DesktopIdentityFiles(),
            nodeController = nodeController,
            onIdentityChanged = { chatRepository.updateManagedIdentity(it?.hash) },
        )
    }
    Window(
        onCloseRequest = {
            runBlocking {
                nodeController.close()
                chatRepository.close()
            }
            exitApplication()
        },
        title = "Starling",
        icon = painterResource(Res.drawable.starling_app_icon),
    ) {
        StarlingApp(
            repository = chatRepository,
            nodeController = nodeController,
            liveChatRepository = chatRepository,
            identityManager = identityManager,
            forceGreeterOnLaunch = System.getProperty("starling.forceGreeter").toBoolean(),
        )
    }
}
