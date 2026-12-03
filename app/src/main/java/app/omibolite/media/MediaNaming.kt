package app.omibolite.media

import kotlin.random.Random

/** File names in the pattern the pin firmware expects: `<prefix>_<5 letters><unix-ms>.<ext>`. */
object MediaNaming {
    fun imageName(now: Long = System.currentTimeMillis(), random: Random = Random.Default) =
        name("image", "jpg", now, random)

    fun videoName(now: Long = System.currentTimeMillis(), random: Random = Random.Default) =
        name("video", "avi", now, random)

    private fun name(prefix: String, ext: String, now: Long, random: Random): String {
        val letters = (1..5).map { 'a' + random.nextInt(26) }.joinToString("")
        return "${prefix}_$letters$now.$ext"
    }
}
