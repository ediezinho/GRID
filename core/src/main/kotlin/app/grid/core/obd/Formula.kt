package app.grid.core.obd

/** Avalia fórmulas de PID personalizado, ex.: "(A*256+B)/4". Letras A..Z são os bytes da resposta. */
class Formula private constructor(private val root: (IntArray) -> Double) {
    fun eval(bytes: IntArray): Double? = runCatching { root(bytes) }.getOrNull()?.takeIf { it.isFinite() }

    companion object {
        fun parse(text: String): Formula? = runCatching {
            val p = Parser(text.uppercase().filterNot { it.isWhitespace() }.replace(',', '.'))
            val e = p.expr()
            require(p.done)
            Formula(e)
        }.getOrNull()
    }

    private class Parser(private val s: String) {
        private var i = 0
        val done get() = i == s.length
        private fun eat(c: Char): Boolean = (i < s.length && s[i] == c).also { if (it) i++ }

        fun expr(): (IntArray) -> Double {
            var l = term()
            while (true) {
                val a = l
                l = when {
                    eat('+') -> { val b = term(); { v -> a(v) + b(v) } }
                    eat('-') -> { val b = term(); { v -> a(v) - b(v) } }
                    else -> return a
                }
            }
        }

        private fun term(): (IntArray) -> Double {
            var l = unary()
            while (true) {
                val a = l
                l = when {
                    eat('*') -> { val b = unary(); { v -> a(v) * b(v) } }
                    eat('/') -> { val b = unary(); { v -> a(v) / b(v) } }
                    else -> return a
                }
            }
        }

        private fun unary(): (IntArray) -> Double {
            if (eat('-')) { val a = unary(); return { v -> -a(v) } }
            if (eat('(')) { val e = expr(); require(eat(')')); return e }
            require(i < s.length)
            if (s[i] in 'A'..'Z') { val idx = s[i++] - 'A'; return { v -> v[idx].toDouble() } }
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            val n = s.substring(start, i).toDouble()
            return { n }
        }
    }
}
