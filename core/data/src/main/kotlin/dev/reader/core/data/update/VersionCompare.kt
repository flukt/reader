package dev.reader.core.data.update

/**
 * Сравнение версий вида "x.y.z": тег релиза ("v0.0.2") против versionName
 * ("0.1.0-skeleton"). Сегменты сравниваются числами; нечисловой хвост сегмента
 * отбрасывается, недостающие сегменты считаются нулём.
 */
internal object VersionCompare {

    fun isNewer(candidate: String, current: String): Boolean = compare(candidate, current) > 0

    /** < 0 если left старее right, > 0 если новее, 0 если равны. */
    fun compare(left: String, right: String): Int {
        val l = segments(left)
        val r = segments(right)
        for (i in 0 until maxOf(l.size, r.size)) {
            val diff = l.getOrElse(i) { 0 } - r.getOrElse(i) { 0 }
            if (diff != 0) return diff
        }
        return 0
    }

    private fun segments(version: String): List<Int> = version.split('.')
        .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
}
