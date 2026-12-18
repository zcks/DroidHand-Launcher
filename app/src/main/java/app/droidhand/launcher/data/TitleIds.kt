package app.droidhand.launcher.data

import android.content.res.AssetManager
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

/**
 * Bundled name -> Title-ID index from the cover library manifest.
 * Used only when a manually imported file/folder does not expose a Title ID, so the
 * automatic NAS cover lookup can still find the same cover by its display name.
 */
object TitleIds {
    @Volatile
    private var index: Map<String, String>? = null

    fun resolve(assets: AssetManager?, name: String): String? {
        val key = normalize(name)
        if (key.isEmpty() || assets == null) return null
        val map = index ?: synchronized(this) {
            index ?: runCatching {
                val obj = JSONObject(assets.open("title-names.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
                buildMap {
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        obj.optString(k).takeIf { it.isNotBlank() }?.let { put(k, it) }
                    }
                }
            }.getOrNull() ?: emptyMap()
        }
        return map[key]
    }

    private fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
}
