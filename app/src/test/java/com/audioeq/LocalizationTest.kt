package com.audioeq

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.audioeq.ui.l10n.L10n
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalizationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun de(s: String) = L10n.translate(context, s, "de")

    @Test
    fun `exact, pattern, composite and fallback lookups`() {
        assertEquals("Preset speichern", de("Save preset"))
        assertEquals("Preset „SpaceOne“ aktualisiert", de("Updated preset \"SpaceOne\""))
        // pattern capture gets translated too
        assertEquals("Equalizer läuft · Linear", de("Equalizer Running · Flat"))
        // " · " composites are translated part by part
        assertEquals("Hauptschalter aus · alle Effekte deaktiviert", de("Master is off · all effects disabled"))
        assertEquals("Linear · Legacy", de("Flat · Legacy"))
        // unknown text and English stay untouched
        assertEquals("Moondrop Blessing 3", de("Moondrop Blessing 3"))
        assertEquals("Save preset", L10n.translate(context, "Save preset", "en"))
    }

    @Test
    fun `translation table is well formed`() {
        val lines = context.assets.open("l10n/de.tsv").bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue(lines.size > 400)
        val seen = HashSet<String>()
        for (line in lines) {
            val parts = line.split('\t')
            assertEquals("needs exactly one tab: $line", 2, parts.size)
            val (src, dst) = parts
            assertTrue("duplicate key: $src", seen.add(src))
            assertTrue("empty translation: $src", dst.isNotEmpty())
            val holes = if (src.startsWith("~")) src.split("{}").size - 1 else 0
            val used = Regex("""\{(\d+)\}""").findAll(dst).map { it.groupValues[1].toInt() }.toList()
            used.forEach { assertTrue("placeholder {$it} out of range in: $line", it in 1..holes) }
            if (src.startsWith("~")) assertTrue("pattern without {}: $line", holes > 0)
        }
    }
}
