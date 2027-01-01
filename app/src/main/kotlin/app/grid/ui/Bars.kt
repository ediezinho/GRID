package app.grid.ui

import android.view.Window
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat.Type
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Tela cheia, com a barra de status de volta só enquanto se digita.
 * Com ela escondida, o Gboard pinta na janela dele uma faixa clara no lugar da barra, por cima do app inteiro.
 */
class Bars(w: Window, private val windowed: () -> Boolean = { false }) {
    private val root = w.decorView
    private val ctl = WindowCompat.getInsetsController(w, root)
    private var typing = false; private var leaving = false
    // O teclado ainda desce por uns instantes depois do aviso de que fechou.
    private val done = Runnable { leaving = false; typing = false; apply() }

    init {
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, i ->
            if (i.isVisible(Type.ime())) { if (leaving) { v.removeCallbacks(done); leaving = false }; if (!typing) { typing = true; apply() } }
            else if (typing && !leaving) { leaving = true; v.postDelayed(done, 600) }
            ViewCompat.onApplyWindowInsets(v, i)
        }
    }

    fun apply() = ctl.run {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (windowed()) show(Type.systemBars()) else { hide(if (typing) Type.navigationBars() else Type.systemBars()); if (typing) show(Type.statusBars()) }
    }
}
