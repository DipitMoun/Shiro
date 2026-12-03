package eu.kanade.tachiyomi.ui.browse.telegram

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.telegram.TelegramChannelSelectionScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.telegram.index.TelegramMediaKind

/**
 * Écran plein écran de sélection des canaux (vidéo / document).
 */
class TelegramSelectChannelsScreen private constructor(
    /** Modèle de l'écran parent : transitoire, car il ne se sauvegarde pas avec l'écran. */
    @Transient private val sharedModel: TelegramScreenModel?,
    private val kind: TelegramMediaKind,
) : Screen() {

    constructor(model: TelegramScreenModel) : this(model, model.entryKind)

    @Composable
    override fun Content() {
        val model = sharedModel ?: rememberScreenModel { TelegramScreenModel(kind) }
        val navigator = LocalNavigator.currentOrThrow
        val state by model.state.collectAsState()

        TelegramChannelSelectionScreen(
            state = state,
            navigateUp = navigator::pop,
            onConfirm = { videoChats, docChats ->
                model.saveSelection(videoChats, docChats)
                navigator.pop()
            },
            onSendPhone = model::sendPhoneNumber,
            onSendCode = model::sendCode,
            onCheckPassword = model::checkPassword,
            onResendCode = model::resendCode,
            onRetry = model::retry,
            onLoadChats = model::loadChats,
        )
    }
}
