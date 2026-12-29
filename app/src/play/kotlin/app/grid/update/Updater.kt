package app.grid.update

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow

/** Na versão da loja quem atualiza é o Google Play. */
object Updater {
    const val enabled = false
    val state = MutableStateFlow<UpdateState>(UpdateState.None)
    @Suppress("UNUSED_PARAMETER") fun check(ctx: Context, scope: CoroutineScope, silent: Boolean) {}
    @Suppress("UNUSED_PARAMETER") fun install(ctx: Context, scope: CoroutineScope, info: UpdateInfo) {}
}
