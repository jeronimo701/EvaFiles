package app.evafiles.android

internal class ExitBackGate(private val windowMs: Long = 2_000) {
    private var armedAt: Long? = null

    fun press(nowMs: Long): Boolean {
        val previous = armedAt
        if (previous != null && nowMs - previous in 0..windowMs) {
            reset()
            return true
        }
        armedAt = nowMs
        return false
    }

    fun reset() { armedAt = null }
}
