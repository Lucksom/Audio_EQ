package com.audioeq.ui.l10n

import android.content.Context
import java.util.Locale

/**
 * gettext-style UI translation: the English source text is the key.
 *
 * Tables live in `assets/l10n/<lang>.tsv` (one `english<TAB>translation` per line, `#` comments,
 * `\n` for line breaks). Lines starting with `~` are patterns: `{}` in the English part matches any
 * text, `{1}`, `{2}` … in the translation insert those matches (translated themselves if possible).
 *
 * Lookup order: exact match → pattern → split at " · " and translate each part → unchanged.
 * Anything without a translation simply stays English, so untranslated text never breaks the UI.
 */
object L10n {

    private class Table(
        val exact: Map<String, String>,
        val patterns: List<Pair<Regex, String>>
    )

    private val tables = HashMap<String, Table?>()
    private val cache = HashMap<String, HashMap<String, String>>()
    private val placeholder = Regex("""\{(\d+)\}""")
    @Volatile
    private var languageOverride: String = "system"

    fun setLanguageOverride(language: String) {
        val normalized = language.lowercase(Locale.US)
        languageOverride = if (normalized == "en" || normalized == "de") normalized else "system"
    }

    fun getLanguageOverride(): String = languageOverride

    fun localizedContext(base: Context, language: String = languageOverride): Context {
        val normalized = language.lowercase(Locale.US)
        if (normalized != "en" && normalized != "de") return base
        val config = android.content.res.Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(normalized))
        return base.createConfigurationContext(config)
    }

    fun languageOf(context: Context): String {
        val override = languageOverride
        if (override == "en" || override == "de") return override
        return context.resources.configuration.locales.get(0)?.language ?: Locale.getDefault().language
    }

    fun tr(context: Context, text: String): String = translate(context, text, languageOf(context))

    @Synchronized
    fun translate(context: Context, text: String, language: String): String {
        if (language == "en" || text.isBlank()) return text
        val table = tables.getOrPut(language) { load(context, language) } ?: return text
        val langCache = cache.getOrPut(language) { HashMap() }
        langCache[text]?.let { return it }
        val result = lookup(table, text, depth = 0)
        if (langCache.size < 4000) langCache[text] = result
        return result
    }

    private fun lookup(table: Table, text: String, depth: Int): String {
        table.exact[text]?.let { return it }
        val trimmed = text.trim()
        if (trimmed != text && trimmed.isNotEmpty()) {
            table.exact[trimmed]?.let { return text.replace(trimmed, it) }
        }
        if (depth > 2) return text
        for ((regex, template) in table.patterns) {
            val m = regex.matchEntire(text) ?: continue
            return placeholder.replace(template) { ph ->
                val idx = ph.groupValues[1].toInt()
                val captured = m.groupValues.getOrNull(idx) ?: ""
                lookup(table, captured, depth + 1)
            }
        }
        if (text.contains(" · ")) {
            return text.split(" · ").joinToString(" · ") { lookup(table, it, depth + 1) }
        }
        return text
    }

    private fun load(context: Context, language: String): Table? = try {
        val exact = HashMap<String, String>()
        val patterns = ArrayList<Pair<Regex, String>>()
        context.assets.open("l10n/$language.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (raw in lines) {
                if (raw.isBlank() || raw.startsWith("#")) continue
                val tab = raw.indexOf('\t')
                if (tab <= 0) continue
                val src = unescape(raw.substring(0, tab))
                val dst = unescape(raw.substring(tab + 1))
                if (src.startsWith("~")) {
                    val body = src.substring(1)
                    val regex = body.split("{}").joinToString("(.+?)") { Regex.escape(it) }
                    patterns += Regex(regex, RegexOption.DOT_MATCHES_ALL) to dst
                } else {
                    exact[src] = dst
                }
            }
        }
        Table(exact, patterns)
    } catch (_: Exception) {
        null
    }

    private fun unescape(s: String) = s.replace("\\n", "\n").replace("\\t", "\t")
}
