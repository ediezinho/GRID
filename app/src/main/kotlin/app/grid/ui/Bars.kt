package app.grid.ui

import android.os.Handler
import android.os.Looper
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat.Type
import androidx.core.view.WindowInsetsControllerCompat
import app.grid.R
import java.util.Collections
import java.util.WeakHashMap

/**
 * Tela cheia, com a barra de status de volta só enquanto há um campo de texto em foco.
 * Com ela escondida, o Gboard sobe até o topo da tela e pinta uma faixa clara no lugar da barra, por cima do app inteiro.
 * A barra volta no foco, antes de o teclado abrir: mudar com ele já subindo deixa o teclado fora do lugar.
 */
class Bars(w: Window, private val windowed: () -> Boolean = { false }) {
    private val root = w.decorView
    private val ctl = WindowCompat.getInsetsController(w, root)

    // A lista guarda só referência fraca: quem mantém este objeto vivo é a própria janela.
    init { root.setTag(R.id.bars, this); all += this }

    fun apply() = ctl.run {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (windowed()) show(Type.systemBars()) else if (typing) { hide(Type.navigationBars()); show(Type.statusBars()) } else hide(Type.systemBars())
    }

    private fun keyboard() = root.isAttachedToWindow && ViewCompat.getRootWindowInsets(root)?.isVisible(Type.ime()) == true

    /** Vale para todas as janelas: fechar uma com o teclado aberto devolve a tela à de trás enquanto ele ainda desce. */
    companion object {
        private val all: MutableSet<Bars> = Collections.newSetFromMap(WeakHashMap())
        private val main = Handler(Looper.getMainLooper())
        private var fields = 0; private var tries = 0
        internal var typing = false; private set

        private val leave = object : Runnable {
            override fun run() { if (tries++ < 5 && all.any { it.keyboard() }) { main.postDelayed(this, 400); return }; turn(false) }
        }

        private fun turn(on: Boolean) { if (typing != on) { typing = on; all.toList().forEach { it.apply() } } }

        internal fun field(focused: Boolean) {
            fields = (fields + if (focused) 1 else -1).coerceAtLeast(0); main.removeCallbacks(leave); tries = 0
            if (fields > 0) turn(true) else main.postDelayed(leave, 600)
        }
    }
}

/** Todo campo de texto avisa quando ganha e perde o foco. */
@Composable
internal fun Modifier.typing(): Modifier {
    val on = remember { booleanArrayOf(false) }
    fun set(v: Boolean) { if (on[0] != v) { on[0] = v; Bars.field(v) } }
    DisposableEffect(Unit) { onDispose { set(false) } }
    return onFocusChanged { set(it.hasFocus) }
}
