package app.gooz.android.i18n

import org.json.JSONObject
import org.json.JSONArray

/** Localizes display fields only; IDs, coordinates and matching aliases stay unchanged. */
class MapTranslations(json: String, language: String) {
    private val words = JSONObject(json).optJSONObject(language)
    fun apply(json: String): String = translatedObject(json).toString()

    internal fun translatedObject(json: String): JSONObject {
        val root = JSONObject(json)
        if (words == null) return root
        fun visit(value: Any?) {
            when (value) {
                is JSONObject -> value.keys().asSequence().toList().forEach { key ->
                    val item = value.opt(key)
                    if (key == "booths" || key == "addressGroups" || key == "rules") return@forEach // Printed addresses also serve as search keys.
                    if (key in setOf("name", "note", "label", "level") && item is String && words.has(item))
                        value.put(key, words.getString(item))
                    else visit(item)
                }
                is JSONArray -> (0 until value.length()).forEach { visit(value.opt(it)) }
            }
        }
        visit(root)
        return root
    }
}
