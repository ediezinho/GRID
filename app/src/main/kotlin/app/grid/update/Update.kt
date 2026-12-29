package app.grid.update

data class UpdateInfo(val version: String, val notes: String, val apkUrl: String)

sealed interface UpdateState {
    data object None : UpdateState
    data object Checking : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val progress: Float) : UpdateState
    data class Message(val text: String) : UpdateState
}

/** Compara "1.10.0" com "1.9.3" número a número. */
fun isNewer(remote: String, local: String): Boolean {
    fun p(s: String) = s.trim().trimStart('v', 'V').substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = p(remote); val b = p(local)
    for (i in 0 until maxOf(a.size, b.size)) { val d = (a.getOrElse(i) { 0 }).compareTo(b.getOrElse(i) { 0 }); if (d != 0) return d > 0 }
    return false
}
