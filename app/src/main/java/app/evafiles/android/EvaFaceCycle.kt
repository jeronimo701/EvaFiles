package app.evafiles.android

import android.content.Context
import kotlin.random.Random

internal object EvaFaceCycle {
    private const val DEFAULT_FACE = 3
    private val alternates = intArrayOf(1, 2, 4, 5, 6)

    internal data class Step(val face: Int, val launchesUntilNext: Int)

    internal fun advance(remaining: Int, interval: () -> Int, pick: (Int) -> Int): Step {
        val valid = if (remaining in 1..20) remaining else interval()
        return if (valid > 1) Step(DEFAULT_FACE, valid - 1)
        else Step(alternates[pick(alternates.size)], interval())
    }

    // One decision per app process, not per Activity, composition, fold, or foreground event.
    private var chosen: Int? = null

    @Synchronized
    fun drawable(context: Context): Int {
        val face = chosen ?: run {
            val prefs = context.applicationContext.getSharedPreferences("eva_about_face", Context.MODE_PRIVATE)
            val step = advance(
                prefs.getInt("launches_until_next", 0),
                { Random.nextInt(10, 21) },
                { Random.nextInt(it) }
            )
            prefs.edit().putInt("launches_until_next", step.launchesUntilNext).apply()
            chosen = step.face
            step.face
        }
        return when(face) {
            1 -> R.drawable.eva_about_face_1
            2 -> R.drawable.eva_about_face_2
            4 -> R.drawable.eva_about_face_4
            5 -> R.drawable.eva_about_face_5
            6 -> R.drawable.eva_about_face_6
            else -> R.drawable.eva_about_face_3
        }
    }
}

