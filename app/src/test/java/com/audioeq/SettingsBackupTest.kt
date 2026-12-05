package com.audioeq

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.audioeq.data.EqRepository
import com.audioeq.data.EqualizerDatabaseHelper
import com.audioeq.ui.components.compactBandGainLabel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsBackupTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(EqualizerDatabaseHelper.DATABASE_NAME)
        context.getSharedPreferences("audio_eq_preferences_v5", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `overwrite updates preset in place instead of adding one`() {
        val repo = EqRepository(context)
        val created = repo.saveNewCustomPreset("Mine", List(10) { 1f }, -3f, 0f)
        val countBefore = repo.presets.value.size

        assertTrue(repo.overwriteCustomPreset(created.id, null, List(10) { 4f }, -6f, 20f))

        val presets = repo.presets.value
        assertEquals(countBefore, presets.size)
        val updated = presets.first { it.id == created.id }
        assertEquals("Mine", updated.name)
        assertEquals(List(10) { 4f }, updated.gainsDb)
        assertEquals(created.id, repo.currentRouteProfile.value.presetId)
    }

    @Test
    fun `overwrite refuses built-in presets`() {
        val repo = EqRepository(context)
        assertFalse(repo.overwriteCustomPreset("flat", "Hacked", List(10) { 9f }, 0f, 0f))
    }

    @Test
    fun `export then import restores custom presets and preferences`() {
        val repo = EqRepository(context)
        repo.saveNewCustomPreset("Bass Night", listOf(6f, 4f, 2f, 0f, 0f, 0f, 0f, 1f, 2f, 3f), -4f, 0f)
        repo.setUseKnobs(true)
        val json = repo.exportSettingsJson("test")

        val root = JSONObject(json)
        assertEquals("audioeq-settings-backup", root.getString("format"))
        assertFalse(root.getJSONObject("preferences").has("root_warning_accepted"))

        // wipe everything, then restore
        context.deleteDatabase(EqualizerDatabaseHelper.DATABASE_NAME)
        context.getSharedPreferences("audio_eq_preferences_v5", Context.MODE_PRIVATE).edit().clear().commit()
        val fresh = EqRepository(context)
        assertTrue(fresh.presets.value.none { it.name == "Bass Night" })

        val result = fresh.importSettingsJson(json)
        assertEquals(1, result.customPresets)

        val reloaded = EqRepository(context)
        val restored = reloaded.presets.value.first { it.name == "Bass Night" }
        assertTrue(restored.isCustom)
        assertEquals(6f, restored.gainsDb[0])
        assertTrue(reloaded.useKnobs.value)
    }

    @Test
    fun `import cannot replace built-in presets`() {
        val repo = EqRepository(context)
        val json = """
            {"format":"audioeq-settings-backup","version":1,
             "tables":{"presets":[{"preset_id":"flat","name":"Evil","gains_json":"[9,9,9,9,9,9,9,9,9,9]","created_at":1}]}}
        """.trimIndent()
        repo.importSettingsJson(json)
        val flat = EqRepository(context).presets.value.first { it.id == "flat" }
        assertEquals("Flat", flat.name)
        assertFalse(flat.isCustom)
    }

    @Test
    fun `import rejects foreign files`() {
        val repo = EqRepository(context)
        try {
            repo.importSettingsJson("""{"hello":"world"}""")
            fail("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun `band labels fit narrow slider columns`() {
        assertEquals("+12", compactBandGainLabel(12f))
        assertEquals("-10", compactBandGainLabel(-9.96f))
        assertEquals("+5.2", compactBandGainLabel(5.24f))
        assertEquals("-0.4", compactBandGainLabel(-0.4f))
        assertEquals("0", compactBandGainLabel(-0.02f))
        listOf(-12f, -9.9f, -0.1f, 0f, 3.33f, 9.94f, 11.5f, 12f).forEach {
            assertTrue("label for $it too long", compactBandGainLabel(it).length <= 4)
        }
    }
}
