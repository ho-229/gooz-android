package app.gooz.android.map.rules

import com.google.re2j.Pattern
import java.text.Normalizer
import java.util.Locale
import kotlinx.serialization.Serializable

@Serializable
internal data class BoothSyntaxSpec(
    val forms: List<BoothFormSpec>,
    val combinedDetails: Set<String> = emptySet(),
    val lineEnd: String? = null,
    val excludeBefore: String? = null,
    val excludeAfter: String? = null,
)

@Serializable
internal data class BoothFormSpec(
    val pattern: String, val label: String, val detail: Int = 0, val qualified: Boolean = false,
    val excludeBefore: String? = null, val excludeAfter: String? = null,
)

/** A package describes how a printed label is written in prose. Captures never encode a booth ID. */
class BoothSyntax private constructor(private val forms: List<Form>, val combinedDetails: Set<String>,
    private val lineEnd: Pattern?) {
    data class Hit(val start: Int, val end: Int, val label: String, val detail: String, val qualified: Boolean) {
        val address get() = label + detail
    }
    private data class Form(val pattern: Pattern, val format: String, val detail: Int, val qualified: Boolean,
        val before: Pattern?, val after: Pattern?)

    internal fun endsInPrefix(text: String) = lineEnd?.matcher(text)?.find() == true

    internal fun find(text: String): List<Hit> {
        val hits = mutableListOf<Hit>()
        for (form in forms) {
            val matcher = form.pattern.matcher(text)
            while (matcher.find()) {
                val start = matcher.start()
                val end = matcher.end()
                if (end <= start || (start > 0 && form.before?.matches(text[start - 1].toString()) == true) ||
                    (end < text.length && form.after?.matches(text[end].toString()) == true)) continue
                val label = capture.replace(form.format) { slot ->
                    val index = slot.groupValues[1].toInt()
                    val value = matcher.group(index) ?: return@replace ""
                    when (val transform = slot.groupValues[2]) {
                        "upper" -> value.uppercase(Locale.ROOT)
                        "lower" -> value.lowercase(Locale.ROOT)
                        "" -> value
                        else -> value.padStart(transform.last().digitToInt(), '0')
                    }
                }
                if (label.isNotBlank()) hits += Hit(start, end, label,
                    if (form.detail == 0) "" else matcher.group(form.detail).orEmpty(), form.qualified)
            }
        }
        // A full address wins over its own shorter alias in the same text.
        return buildList<Hit> {
            for (hit in hits.sortedWith(compareBy<Hit> { it.start }.thenByDescending { it.end })) {
                if (isEmpty() || last().end <= hit.start) add(hit)
            }
        }
    }

    internal fun whole(address: String): Hit? {
        val text = normalize(address.trim())
        return find(text).singleOrNull()?.takeIf { it.start == 0 && it.end == text.length }
    }

    companion object {
        private val capture = Regex("""\{([1-9][0-9]?)(?::(upper|lower|0[1-9]))?\}""")
        private const val DASHES = "−‐‑‒–—﹣"
        internal fun normalize(text: String): String {
            val normalized = Normalizer.normalize(text, Normalizer.Form.NFKC)
            if (normalized.none { it in DASHES }) return normalized
            return buildString { normalized.forEach { append(if (it in DASHES) '-' else it) } }
        }

        internal fun compile(spec: BoothSyntaxSpec): BoothSyntax {
            fun pattern(value: String): Pattern {
                require(value.length in 1..512)
                return Pattern.compile(value)
            }
            fun boundary(value: String?) = value?.takeIf { it.isNotEmpty() }?.let(::pattern)
            require(spec.forms.size in 1..16)
            val forms = spec.forms.map { form ->
                val regex = pattern(form.pattern)
                val count = regex.matcher("").groupCount()
                require(count <= 32 && !regex.matches(""))
                val format = form.label
                require(format.length in 1..128 && capture.replace(format, "").none { it == '{' || it == '}' })
                require(capture.findAll(format).all { it.groupValues[1].toInt() <= count })
                val detail = form.detail
                require(detail in 0..count)
                Form(regex, format, detail, form.qualified, boundary(form.excludeBefore ?: spec.excludeBefore), boundary(form.excludeAfter ?: spec.excludeAfter))
            }
            return BoothSyntax(forms, spec.combinedDetails, spec.lineEnd?.takeIf { it.isNotBlank() }?.let(::pattern))
        }
    }
}
