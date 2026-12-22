package eu.kanade.tachiyomi.ui.browse.source.genresearch

import eu.kanade.tachiyomi.source.model.Filter
import java.text.Normalizer

/**
 * Every source names its genres in its own way, so they're compared without case, accents, punctuation,
 * plurals and the romanization of long vowels ("Shōnen", "Shounen" and "Shonen" are the same).
 */
internal fun normalizeGenre(name: String): String {
    val normalized = Normalizer.normalize(name, Normalizer.Form.NFD)
        .lowercase()
        .filter(Char::isLetterOrDigit)
        .replace("ou", "o")
        .removeSuffix("s")
    return if (normalized == "sciencefiction") "scifi" else normalized
}

private val blockedGenres = listOf("loli", "shota", "toddlercon", "underage", "preteen")

/** Whether a genre sexualizes minors. These are never searched for, and are kept out of adult results. */
internal fun isBlockedGenre(name: String): Boolean {
    val genre = normalizeGenre(name)
    return blockedGenres.any { it in genre }
}

/**
 * Sets whichever filter of a source stands for [genre].
 *
 * @return false if the source has no such filter.
 */
internal fun selectGenre(filters: List<Filter<*>>, genre: String): Boolean {
    val wanted = normalizeGenre(genre)
    if (wanted.isEmpty()) return false

    val candidates = filters
        .filterNot { it.isExclusion() }
        .flatMap { filter ->
            if (filter is Filter.Group<*>) filter.state.filterIsInstance<Filter<*>>() else listOf(filter)
        }

    candidates.filterIsInstance<Filter.TriState>()
        .filter { isBlockedGenre(it.name) }
        .forEach { it.state = Filter.TriState.STATE_EXCLUDE }

    return candidates.any { it.toggle(wanted) } ||
        candidates.any { it.pick(wanted) } ||
        candidates.any { it.type(genre) }
}

private fun Filter<*>.isExclusion() = name.contains("exclu", ignoreCase = true)

private fun Filter<*>.toggle(wanted: String): Boolean {
    if (normalizeGenre(name) != wanted) return false
    when (this) {
        is Filter.TriState -> state = Filter.TriState.STATE_INCLUDE
        is Filter.CheckBox -> state = true
        else -> return false
    }
    return true
}

private fun Filter<*>.pick(wanted: String): Boolean {
    if (this !is Filter.Select<*>) return false
    val index = values.indexOfFirst { normalizeGenre(it.toString()) == wanted }
    if (index == -1) return false
    state = index
    return true
}

/** Sources with too many tags to list take them as text instead. */
private fun Filter<*>.type(genre: String): Boolean {
    if (this !is Filter.Text || isExclusion()) return false
    val takesGenres = name.contains("genre", ignoreCase = true) || name.contains("tag", ignoreCase = true)
    if (takesGenres) state = genre.trim()
    return takesGenres
}
