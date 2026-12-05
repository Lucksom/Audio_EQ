package com.audioeq.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.audioeq.audio.AudioProfile
import com.audioeq.audio.EnhancerConfig
import com.audioeq.audio.EnhancerDsp
import com.audioeq.model.EqConstants
import com.audioeq.model.EqPreset
import com.audioeq.model.OutputRoute
import com.audioeq.model.PersonalHearingCurve
import com.audioeq.model.RouteMemoryProfile
import org.json.JSONArray

class EqualizerDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    companion object {
        const val DATABASE_NAME = "audio_eq_studio.db"
        const val DATABASE_VERSION = 11
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS presets (
                preset_id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                is_custom INTEGER NOT NULL DEFAULT 0,
                gains_json TEXT NOT NULL,
                recommended_preamp_db REAL NOT NULL DEFAULT 0.0,
                recommended_hp_hz REAL NOT NULL DEFAULT 0.0,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS route_profiles (
                device_key TEXT PRIMARY KEY,
                route_id TEXT NOT NULL,
                preset_id TEXT NOT NULL,
                gains_json TEXT NOT NULL,
                right_gains_json TEXT NOT NULL DEFAULT '[0,0,0,0,0,0,0,0,0,0]',
                split_lr_enabled INTEGER NOT NULL DEFAULT 0,
                balance_db REAL NOT NULL DEFAULT 0.0,
                preamp_db REAL NOT NULL,
                auto_gain_enabled INTEGER NOT NULL DEFAULT 0,
                limiter_enabled INTEGER NOT NULL DEFAULT 1,
                limiter_ceiling_db REAL NOT NULL DEFAULT -0.3,
                sub_bass_hp_hz REAL NOT NULL DEFAULT 0.0,
                iso226_enabled INTEGER NOT NULL DEFAULT 0,
                mid_side_width REAL NOT NULL DEFAULT 1.0,
                vocal_presence_boost REAL NOT NULL DEFAULT 0.0,
                headphone_profile_id TEXT NOT NULL DEFAULT 'none',
                headphone_strength REAL NOT NULL DEFAULT 0.8,
                headphone_full_range INTEGER NOT NULL DEFAULT 0,
                tilt_bass_db REAL NOT NULL DEFAULT 0.0,
                tilt_treble_db REAL NOT NULL DEFAULT 0.0,
                speaker_cal_enabled INTEGER NOT NULL DEFAULT 0,
                speaker_cal_strength REAL NOT NULL DEFAULT 0.7,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS speaker_calibration (
                route_id TEXT PRIMARY KEY,
                measured_31_json TEXT NOT NULL,
                correction_31_json TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS hearing_curve (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                enabled INTEGER NOT NULL DEFAULT 0,
                left_boost_6_json TEXT NOT NULL,
                right_boost_6_json TEXT NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS enhancer_settings (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                dialogue_enabled INTEGER NOT NULL DEFAULT 0,
                dialogue_amount INTEGER NOT NULL DEFAULT 0,
                bass_enabled INTEGER NOT NULL DEFAULT 0,
                bass_boost_db REAL NOT NULL DEFAULT 0.0,
                virtual_bass_enabled INTEGER NOT NULL DEFAULT 0,
                virtual_bass_strength REAL NOT NULL DEFAULT 0.0,
                deep_bass_enabled INTEGER NOT NULL DEFAULT 0,
                surround_enabled INTEGER NOT NULL DEFAULT 0,
                surround_width REAL NOT NULL DEFAULT 0.0,
                audio_profile_id TEXT NOT NULL DEFAULT 'profile_off'
            )
            """.trimIndent()
        )

        createDeviceEnhancerTable(db)

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS app_settings (
                setting_key TEXT PRIMARY KEY,
                setting_value TEXT NOT NULL
            )
            """.trimIndent()
        )

        createAndSeedSpecificationTables(db)
        seedDefaultData(db)
    }

    private fun createDeviceEnhancerTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS device_enhancer_settings (
                device_key TEXT PRIMARY KEY,
                dialogue_enabled INTEGER NOT NULL DEFAULT 0,
                dialogue_amount INTEGER NOT NULL DEFAULT 0,
                bass_enabled INTEGER NOT NULL DEFAULT 0,
                bass_boost_db REAL NOT NULL DEFAULT 0.0,
                virtual_bass_enabled INTEGER NOT NULL DEFAULT 0,
                virtual_bass_strength REAL NOT NULL DEFAULT 0.0,
                deep_bass_enabled INTEGER NOT NULL DEFAULT 0,
                surround_enabled INTEGER NOT NULL DEFAULT 0,
                surround_width REAL NOT NULL DEFAULT 0.0,
                subwoofer_enabled INTEGER NOT NULL DEFAULT 0,
                subwoofer_intensity REAL NOT NULL DEFAULT 0.0,
                subwoofer_sub_octave_mix REAL NOT NULL DEFAULT 0.0,
                subwoofer_auto_loudness INTEGER NOT NULL DEFAULT 1,
                subwoofer_crossover_hz REAL NOT NULL DEFAULT 80.0,
                audio_profile_id TEXT NOT NULL DEFAULT 'profile_off',
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) {
            db.execSQL("DROP TABLE IF EXISTS route_profiles")
            db.execSQL("DROP TABLE IF EXISTS presets")
            db.execSQL("DROP TABLE IF EXISTS app_settings")
            onCreate(db)
            return
        }
        if (oldVersion < 10) {
            db.execSQL("DROP TABLE IF EXISTS movie_profile")
            db.execSQL("DROP TABLE IF EXISTS music_profile")
            db.execSQL("DROP TABLE IF EXISTS stereo_widening")
            db.execSQL("DROP TABLE IF EXISTS reduce_reverb")
            db.execSQL("DROP TABLE IF EXISTS ieq_profiles")
            db.execSQL("DROP TABLE IF EXISTS enhancer_settings")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS enhancer_settings (
                    id INTEGER PRIMARY KEY CHECK (id = 1),
                    dialogue_enabled INTEGER NOT NULL DEFAULT 0,
                    dialogue_amount INTEGER NOT NULL DEFAULT 0,
                    bass_enabled INTEGER NOT NULL DEFAULT 0,
                    bass_boost_db REAL NOT NULL DEFAULT 0.0,
                    virtual_bass_enabled INTEGER NOT NULL DEFAULT 0,
                    virtual_bass_strength REAL NOT NULL DEFAULT 0.0,
                    deep_bass_enabled INTEGER NOT NULL DEFAULT 0,
                    surround_enabled INTEGER NOT NULL DEFAULT 0,
                    surround_width REAL NOT NULL DEFAULT 0.0,
                    audio_profile_id TEXT NOT NULL DEFAULT 'profile_off'
                )
                """.trimIndent()
            )
            seedDefaultEnhancerSettings(db)
            db.execSQL("DELETE FROM presets WHERE is_custom = 0")
            val now = System.currentTimeMillis()
            EqConstants.BUILT_IN_PRESETS.forEach { preset ->
                val values = ContentValues().apply {
                    put("preset_id", preset.id)
                    put("name", preset.name)
                    put("is_custom", 0)
                    put("gains_json", floatsToJson(preset.gainsDb))
                    put("recommended_preamp_db", preset.recommendedPreampDb)
                    put("recommended_hp_hz", preset.recommendedHighPassHz)
                    put("created_at", now)
                }
                db.insertWithOnConflict("presets", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            createAndSeedSpecificationTables(db)
        }
        if (oldVersion < 11) {
            createDeviceEnhancerTable(db)
        }
    }

    private fun createAndSeedSpecificationTables(db: SQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS ieq_profiles")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS dsp_mathematical_models (
                module_id TEXT PRIMARY KEY,
                module_name TEXT NOT NULL,
                domain TEXT NOT NULL,
                governing_equation TEXT NOT NULL,
                constants_json TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("DELETE FROM dsp_mathematical_models")
        val modelRows = listOf(
            arrayOf(
                "three_d_audio_hrtf",
                "3D Audio (Spatializer & Virtualizer Engine)",
                "Time / Z-Domain",
                "tau=(r/c)*(theta+sin(theta)); H_c(z): beta=1-exp(-2*pi*850/fs); y_L = G_dir*L + G_cross*H_c(R[n-D]) + G_refl*S",
                """{"r_m":0.0875,"c_mps":343,"shadow_fc_hz":850,"start_band":2,"min_freq_hz":234}"""
            ),
            arrayOf(
                "dynamic_profile_mi",
                "Dynamic Profile (Media Intelligence Real-Time Classifier & Steering)",
                "Time / Frequency Domain",
                "S_dyn=1.0*P_movie*I_virt+0.35*P_music*I_eq; Target=P_music*T_bal+P_speech*T_dlg",
                """{"dialog_amount":4,"peak_spk_q8":240,"peak_hp_q8":256,"volmax_spk":17,"volmax_hp":32}"""
            ),
            arrayOf(
                "deep_bass_dc_shelf",
                "Deep Bass Mode (3-Stage Sub-Bass Engine: 38 Hz DC Shelf + 47 Hz Peak + Dynamic Booster)",
                "Z-Domain Biquad Cascade & Envelope Booster",
                "Stage A: fc=38Hz, Q=0.90, G0=G[0]+4.5dB; Stage B: fc=47Hz, Q=1.15, G1=G[1]+3.5dB, AntiMud=210Hz(-2.5dB); Stage C: E[n]=0.995*E[n-1]+0.005*|x_sub|, tanh(1.6*x_sub)",
                """{"stage_a_fc_hz":38.0,"stage_a_q":0.90,"stage_b_fc_hz":47.0,"stage_b_q":1.15,"anti_mud_fc_hz":210.0,"stage_c_lpf_hz":120.0,"volmax_spk":24,"volmax_hp":36,"volmax_bt":32}"""
            ),
            arrayOf(
                "subwoofer_allpass_rotator",
                "Subwoofer Phase Alignment (1st-Order All-Pass Phase Rotator)",
                "Z-Domain All-Pass Filter",
                "H(z)=(a+z^-1)/(1+a*z^-1), a=(tan(pi*f_phase/fs)-1)/(tan(pi*f_phase/fs)+1)",
                """{"phase_range_deg":180,"port_range_hz":[28,55],"crossover_range_hz":[55,120],"subsonic_range_hz":[15,35]}"""
            )
        )
        for (row in modelRows) {
            val cv = ContentValues().apply {
                put("module_id", row[0])
                put("module_name", row[1])
                put("domain", row[2])
                put("governing_equation", row[3])
                put("constants_json", row[4])
            }
            db.insertWithOnConflict("dsp_mathematical_models", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    private fun seedDefaultEnhancerSettings(db: SQLiteDatabase) {
        val cv = ContentValues().apply {
            put("id", 1)
            put("dialogue_enabled", 0)
            put("dialogue_amount", 0)
            put("bass_enabled", 0)
            put("bass_boost_db", 0.0f)
            put("virtual_bass_enabled", 0)
            put("virtual_bass_strength", 0.0f)
            put("deep_bass_enabled", 0)
            put("surround_enabled", 0)
            put("surround_width", 0.0f)
            put("audio_profile_id", AudioProfile.OFF.id)
        }
        db.insertWithOnConflict("enhancer_settings", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
    }

    private fun seedDefaultData(db: SQLiteDatabase) {
        val now = System.currentTimeMillis()
        EqConstants.BUILT_IN_PRESETS.forEach { preset ->
            val values = ContentValues().apply {
                put("preset_id", preset.id)
                put("name", preset.name)
                put("is_custom", 0)
                put("gains_json", floatsToJson(preset.gainsDb))
                put("recommended_preamp_db", preset.recommendedPreampDb)
                put("recommended_hp_hz", preset.recommendedHighPassHz)
                put("created_at", now)
            }
            db.insertWithOnConflict("presets", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }

        OutputRoute.entries.forEach { route ->
            val defaultKey = when (route) {
                OutputRoute.SPEAKER -> "speaker:builtin"
                OutputRoute.HEADPHONES -> "wired:3.5mm"
                OutputRoute.BLUETOOTH -> "bt:default"
                OutputRoute.USB_DAC -> "usb:dac"
            }
            insertDefaultRouteRow(db, route, defaultKey, now)
        }

        val hearingCv = ContentValues().apply {
            put("id", 1)
            put("enabled", 0)
            put("left_boost_6_json", floatsToJson(List(6) { 0f }))
            put("right_boost_6_json", floatsToJson(List(6) { 0f }))
        }
        db.insertWithOnConflict("hearing_curve", null, hearingCv, SQLiteDatabase.CONFLICT_REPLACE)

        seedDefaultEnhancerSettings(db)
    }

    private fun insertDefaultRouteRow(
        db: SQLiteDatabase,
        route: OutputRoute,
        deviceKey: String,
        now: Long
    ) {
        val values = ContentValues().apply {
            put("device_key", deviceKey)
            put("route_id", route.id)
            put("preset_id", "flat")
            put("gains_json", floatsToJson(List(10) { 0f }))
            put("right_gains_json", floatsToJson(List(10) { 0f }))
            put("split_lr_enabled", 0)
            put("balance_db", 0.0f)
            put("preamp_db", route.defaultSafeCutDb)
            put("auto_gain_enabled", 0)
            put("limiter_enabled", 1)
            put("limiter_ceiling_db", route.defaultLimiterCeilingDb)
            put("sub_bass_hp_hz", route.defaultHighPassHz)
            put("iso226_enabled", 0)
            put("mid_side_width", 1.0f)
            put("vocal_presence_boost", 0.0f)
            put("headphone_profile_id", "none")
            put("headphone_strength", 0.8f)
            put("headphone_full_range", 0)
            put("tilt_bass_db", 0.0f)
            put("tilt_treble_db", 0.0f)
            put("speaker_cal_enabled", 0)
            put("speaker_cal_strength", 0.7f)
            put("updated_at", now)
        }
        db.insertWithOnConflict("route_profiles", null, values, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun loadEnhancerConfig(deviceKey: String = "speaker:builtin"): EnhancerConfig {
        val db = readableDatabase
        createDeviceEnhancerTable(db)
        val normalizedKey = deviceKey.trim().ifEmpty { "speaker:builtin" }
        db.rawQuery(
            """
            SELECT dialogue_enabled, dialogue_amount,
                   bass_enabled, bass_boost_db,
                   virtual_bass_enabled, virtual_bass_strength,
                   deep_bass_enabled, surround_enabled, surround_width,
                   subwoofer_enabled, subwoofer_intensity, subwoofer_sub_octave_mix,
                   subwoofer_auto_loudness, subwoofer_crossover_hz,
                   audio_profile_id
            FROM device_enhancer_settings WHERE device_key = ?
            """.trimIndent(),
            arrayOf(normalizedKey)
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                val dlgOn = cursor.getInt(0) == 1
                val dlgAmt = if (dlgOn) cursor.getInt(1).coerceIn(0, 16) else 0
                val bassOn = cursor.getInt(2) == 1
                val bassDb = if (bassOn) cursor.getFloat(3).coerceIn(0f, 6f) else 0.0f
                val vBassOn = cursor.getInt(4) == 1
                val vBassStr = if (vBassOn) cursor.getFloat(5).coerceIn(0f, 1f) else 0.0f
                val deepBassOn = cursor.getInt(6) == 1
                val surrOn = cursor.getInt(7) == 1
                val surrWidth = if (surrOn) cursor.getFloat(8).coerceIn(0f, 1f) else 0.0f
                val subOn = cursor.getInt(9) == 1
                val subInt = if (subOn) cursor.getFloat(10).coerceIn(0f, 1.5f) else 0.0f
                val subOct = if (subOn) cursor.getFloat(11).coerceIn(0f, 0.6f) else 0.0f
                val subLoud = cursor.getInt(12) == 1
                val subCross = cursor.getFloat(13).coerceIn(55f, 120f)
                val prof = AudioProfile.fromId(cursor.getString(14))
                return EnhancerConfig(
                    profile = prof,
                    bassEnabled = bassOn,
                    bassBoostDb = bassDb,
                    virtualBassEnabled = vBassOn,
                    virtualBassStrength = vBassStr,
                    deepBassEnabled = deepBassOn,
                    dialogueEnhancerEnabled = dlgOn,
                    dialogueAmount = dlgAmt,
                    surroundEnabled = surrOn,
                    surroundWidth = surrWidth,
                    subwooferEnabled = subOn,
                    subwooferIntensity = subInt,
                    subwooferSubOctaveMix = subOct,
                    subwooferAutoLoudness = subLoud,
                    subwooferCrossoverHz = subCross
                )
            }
        }
        return EnhancerConfig()
    }

    fun saveEnhancerConfig(config: EnhancerConfig, deviceKey: String = "speaker:builtin") {
        val db = writableDatabase
        createDeviceEnhancerTable(db)
        val normalizedKey = deviceKey.trim().ifEmpty { "speaker:builtin" }
        val deviceCv = ContentValues().apply {
            put("device_key", normalizedKey)
            put("dialogue_enabled", if (config.dialogueEnhancerEnabled) 1 else 0)
            put("dialogue_amount", config.dialogueAmount.coerceIn(0, 16))
            put("bass_enabled", if (config.bassEnabled) 1 else 0)
            put("bass_boost_db", config.bassBoostDb.coerceIn(0f, 6f))
            put("virtual_bass_enabled", if (config.virtualBassEnabled) 1 else 0)
            put("virtual_bass_strength", config.virtualBassStrength.coerceIn(0f, 1f))
            put("deep_bass_enabled", if (config.deepBassEnabled) 1 else 0)
            put("surround_enabled", if (config.surroundEnabled) 1 else 0)
            put("surround_width", config.surroundWidth.coerceIn(0f, 1f))
            put("subwoofer_enabled", if (config.subwooferEnabled) 1 else 0)
            put("subwoofer_intensity", config.subwooferIntensity.coerceIn(0f, 1.5f))
            put("subwoofer_sub_octave_mix", config.subwooferSubOctaveMix.coerceIn(0f, 0.6f))
            put("subwoofer_auto_loudness", if (config.subwooferAutoLoudness) 1 else 0)
            put("subwoofer_crossover_hz", config.subwooferCrossoverHz.coerceIn(55f, 120f))
            put("audio_profile_id", config.profile.id)
            put("updated_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict("device_enhancer_settings", null, deviceCv, SQLiteDatabase.CONFLICT_REPLACE)

        val cv = ContentValues().apply {
            put("id", 1)
            put("dialogue_enabled", if (config.dialogueEnhancerEnabled) 1 else 0)
            put("dialogue_amount", config.dialogueAmount.coerceIn(0, 16))
            put("bass_enabled", if (config.bassEnabled) 1 else 0)
            put("bass_boost_db", config.bassBoostDb.coerceIn(0f, 6f))
            put("virtual_bass_enabled", if (config.virtualBassEnabled) 1 else 0)
            put("virtual_bass_strength", config.virtualBassStrength.coerceIn(0f, 1f))
            put("deep_bass_enabled", if (config.deepBassEnabled) 1 else 0)
            put("surround_enabled", if (config.surroundEnabled) 1 else 0)
            put("surround_width", config.surroundWidth.coerceIn(0f, 1f))
            put("audio_profile_id", config.profile.id)
        }
        db.insertWithOnConflict("enhancer_settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadAllPresets(): List<EqPreset> {
        val list = mutableListOf<EqPreset>()
        val db = readableDatabase
        db.rawQuery(
            "SELECT preset_id, name, is_custom, gains_json, recommended_preamp_db, recommended_hp_hz FROM presets ORDER BY is_custom ASC, created_at ASC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val name = cursor.getString(1)
                val isCustom = cursor.getInt(2) == 1
                val gains = jsonToFloats(cursor.getString(3), 10)
                val preamp = cursor.getFloat(4)
                val hp = cursor.getFloat(5)
                list.add(
                    EqPreset(
                        id = id,
                        name = name,
                        gainsDb = gains,
                        isCustom = isCustom,
                        recommendedPreampDb = preamp,
                        recommendedHighPassHz = hp
                    )
                )
            }
        }
        return if (list.isEmpty()) EqConstants.BUILT_IN_PRESETS else list
    }

    fun saveCustomPreset(preset: EqPreset) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("preset_id", preset.id)
            put("name", preset.name)
            put("is_custom", 1)
            put("gains_json", floatsToJson(preset.gainsDb))
            put("recommended_preamp_db", preset.recommendedPreampDb)
            put("recommended_hp_hz", preset.recommendedHighPassHz)
            put("created_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict("presets", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Updates an existing custom preset in place (keeps its id and list position). */
    fun overwriteCustomPreset(preset: EqPreset): Boolean {
        val values = ContentValues().apply {
            put("name", preset.name)
            put("gains_json", floatsToJson(preset.gainsDb))
            put("recommended_preamp_db", preset.recommendedPreampDb)
            put("recommended_hp_hz", preset.recommendedHighPassHz)
        }
        return writableDatabase.update(
            "presets", values, "preset_id = ? AND is_custom = 1", arrayOf(preset.id)
        ) > 0
    }

    /** Raw database handle for settings backup / restore. */
    internal fun backupDatabase(): SQLiteDatabase = writableDatabase

    fun deleteCustomPreset(presetId: String) {
        writableDatabase.delete("presets", "preset_id = ? AND is_custom = 1", arrayOf(presetId))
    }

    fun loadRouteProfile(route: OutputRoute, deviceKey: String = route.id): RouteMemoryProfile {
        val db = readableDatabase
        val querySql = """
            SELECT preset_id, gains_json, right_gains_json, split_lr_enabled, balance_db,
                   preamp_db, auto_gain_enabled, limiter_enabled, limiter_ceiling_db,
                   sub_bass_hp_hz, iso226_enabled, mid_side_width, vocal_presence_boost,
                   headphone_profile_id, headphone_strength, headphone_full_range,
                   tilt_bass_db, tilt_treble_db, speaker_cal_enabled, speaker_cal_strength
            FROM route_profiles WHERE device_key = ?
        """.trimIndent()

        db.rawQuery(querySql, arrayOf(deviceKey)).use { cursor ->
            if (cursor.moveToFirst()) {
                return parseRouteCursor(route, deviceKey, cursor)
            }
        }
        val fallbackKey = when (route) {
            OutputRoute.SPEAKER -> "speaker:builtin"
            OutputRoute.HEADPHONES -> "wired:3.5mm"
            OutputRoute.BLUETOOTH -> "bt:default"
            OutputRoute.USB_DAC -> "usb:dac"
        }
        db.rawQuery(querySql, arrayOf(fallbackKey)).use { cursor ->
            if (cursor.moveToFirst()) {
                return parseRouteCursor(route, deviceKey, cursor)
            }
        }
        return RouteMemoryProfile(route = route, deviceKey = deviceKey)
    }

    private fun parseRouteCursor(
        route: OutputRoute,
        deviceKey: String,
        cursor: android.database.Cursor
    ): RouteMemoryProfile {
        return RouteMemoryProfile(
            route = route,
            deviceKey = deviceKey,
            presetId = cursor.getString(0),
            bandGainsDb = jsonToFloats(cursor.getString(1), 10),
            rightBandGainsDb = jsonToFloats(cursor.getString(2), 10),
            splitLREnabled = cursor.getInt(3) == 1,
            balanceDb = cursor.getFloat(4),
            preampDb = cursor.getFloat(5),
            autoGainEnabled = cursor.getInt(6) == 1,
            limiterEnabled = cursor.getInt(7) == 1,
            limiterCeilingDb = cursor.getFloat(8),
            subBassHighPassHz = cursor.getFloat(9),
            iso226ContourEnabled = cursor.getInt(10) == 1,
            midSideWidth = cursor.getFloat(11),
            vocalPresenceBoost = cursor.getFloat(12),
            headphoneProfileId = cursor.getString(13),
            headphoneCorrectionStrength = cursor.getFloat(14),
            headphoneFullRange = cursor.getInt(15) == 1,
            tiltBassDb = cursor.getFloat(16),
            tiltTrebleDb = cursor.getFloat(17),
            speakerCalibrationEnabled = cursor.getInt(18) == 1,
            speakerCalStrength = cursor.getFloat(19)
        )
    }

    fun saveRouteProfile(profile: RouteMemoryProfile) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("device_key", profile.deviceKey)
            put("route_id", profile.route.id)
            put("preset_id", profile.presetId)
            put("gains_json", floatsToJson(profile.bandGainsDb))
            put("right_gains_json", floatsToJson(profile.rightBandGainsDb))
            put("split_lr_enabled", if (profile.splitLREnabled) 1 else 0)
            put("balance_db", profile.balanceDb)
            put("preamp_db", profile.preampDb)
            put("auto_gain_enabled", if (profile.autoGainEnabled) 1 else 0)
            put("limiter_enabled", if (profile.limiterEnabled) 1 else 0)
            put("limiter_ceiling_db", profile.limiterCeilingDb)
            put("sub_bass_hp_hz", profile.subBassHighPassHz)
            put("iso226_enabled", if (profile.iso226ContourEnabled) 1 else 0)
            put("mid_side_width", profile.midSideWidth)
            put("vocal_presence_boost", profile.vocalPresenceBoost)
            put("headphone_profile_id", profile.headphoneProfileId)
            put("headphone_strength", profile.headphoneCorrectionStrength)
            put("headphone_full_range", if (profile.headphoneFullRange) 1 else 0)
            put("tilt_bass_db", profile.tiltBassDb)
            put("tilt_treble_db", profile.tiltTrebleDb)
            put("speaker_cal_enabled", if (profile.speakerCalibrationEnabled) 1 else 0)
            put("speaker_cal_strength", profile.speakerCalStrength)
            put("updated_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict("route_profiles", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun saveSpeakerCalibration(
        routeId: String,
        measured31Db: List<Float>,
        correction31Db: List<Float>
    ) {
        val cv = ContentValues().apply {
            put("route_id", routeId)
            put("measured_31_json", floatsToJson(measured31Db))
            put("correction_31_json", floatsToJson(correction31Db))
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("speaker_calibration", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadSpeakerCalibration(routeId: String): Pair<List<Float>, List<Float>>? {
        readableDatabase.rawQuery(
            "SELECT measured_31_json, correction_31_json FROM speaker_calibration WHERE route_id = ?",
            arrayOf(routeId)
        ).use { c ->
            if (c.moveToFirst()) {
                val m = jsonToFloats(c.getString(0), 31)
                val corr = jsonToFloats(c.getString(1), 31)
                return m to corr
            }
        }
        return null
    }

    fun deleteSpeakerCalibration(routeId: String) {
        writableDatabase.delete("speaker_calibration", "route_id = ?", arrayOf(routeId))
    }

    fun loadHearingCurve(): PersonalHearingCurve {
        readableDatabase.rawQuery(
            "SELECT enabled, left_boost_6_json, right_boost_6_json FROM hearing_curve WHERE id = 1",
            null
        ).use { c ->
            if (c.moveToFirst()) {
                return PersonalHearingCurve(
                    enabled = c.getInt(0) == 1,
                    leftEarBoostDb = jsonToFloats(c.getString(1), 6),
                    rightEarBoostDb = jsonToFloats(c.getString(2), 6)
                )
            }
        }
        return PersonalHearingCurve()
    }

    fun saveHearingCurve(curve: PersonalHearingCurve) {
        val cv = ContentValues().apply {
            put("id", 1)
            put("enabled", if (curve.enabled) 1 else 0)
            put("left_boost_6_json", floatsToJson(curve.leftEarBoostDb))
            put("right_boost_6_json", floatsToJson(curve.rightEarBoostDb))
        }
        writableDatabase.insertWithOnConflict("hearing_curve", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getSetting(key: String, defaultValue: String): String {
        val db = readableDatabase
        db.rawQuery(
            "SELECT setting_value FROM app_settings WHERE setting_key = ?",
            arrayOf(key)
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return cursor.getString(0)
            }
        }
        return defaultValue
    }

    fun setSetting(key: String, value: String) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("setting_key", key)
            put("setting_value", value)
        }
        db.insertWithOnConflict("app_settings", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun floatsToJson(values: List<Float>): String {
        val array = JSONArray()
        values.forEach { array.put(it.toDouble()) }
        return array.toString()
    }

    private fun jsonToFloats(json: String, expectedCount: Int): List<Float> {
        return try {
            val array = JSONArray(json)
            List(expectedCount) { index ->
                if (index < array.length()) array.getDouble(index).toFloat() else 0f
            }
        } catch (_: Exception) {
            List(expectedCount) { 0f }
        }
    }
}
