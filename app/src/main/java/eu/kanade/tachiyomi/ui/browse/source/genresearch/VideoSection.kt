package eu.kanade.tachiyomi.ui.browse.source.genresearch

import org.jsoup.nodes.Document
import java.net.URI

/** Whether the genre asked for is videos, which sources can't list. Their websites are searched instead. */
internal fun isVideoGenre(genre: String) = normalizeGenre(genre) == "video"

private val videoWord = Regex("""(^|[^a-z])videos?($|[^a-z])""")
private val embeddingHosts = listOf("youtube.", "youtu.be", "tiktok.", "vimeo.", "dailymotion.", "facebook.")

/**
 * Finds the part of a website that has videos.
 *
 * @return its url, or null if the page neither links to videos nor has any itself.
 */
internal fun findVideoSection(page: Document): String? {
    val link = page.select("a[href]").firstOrNull { link ->
        val uri = runCatching { URI(link.absUrl("href")) }.getOrNull() ?: return@firstOrNull false
        val host = uri.host.orEmpty()
        val path = uri.path.orEmpty().lowercase()
        val text = link.text().lowercase()

        uri.scheme.orEmpty().startsWith("http") &&
            embeddingHosts.none { it in host } &&
            // "Video games" is a common genre
            "game" !in path && "game" !in text &&
            (videoWord.containsMatchIn(path) || videoWord.containsMatchIn(text))
    }
    if (link != null) return link.absUrl("href")

    val hasPlayer = page.selectFirst("video, meta[property^=og:video]") != null
    return page.location().takeIf { hasPlayer }
}
