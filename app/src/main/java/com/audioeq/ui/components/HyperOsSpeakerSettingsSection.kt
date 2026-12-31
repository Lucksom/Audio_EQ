package com.audioeq.ui.components

import android.view.Surface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.audioeq.audio.HyperOsSpeakerBalanceHook
import com.audioeq.audio.HyperOsSpeakerBalanceHook.Mode
import com.audioeq.ui.l10n.Text
import com.audioeq.ui.theme.JetBrainsMonoFontFamily
import com.audioeq.ui.theme.LocalMonetPalette
import com.audioeq.ui.theme.SpaceGroteskFontFamily
import kotlin.math.roundToInt

@Composable
fun HyperOsSpeakerSettingsSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val palette = LocalMonetPalette.current

    LaunchedEffect(context) {
        HyperOsSpeakerBalanceHook.ensureInitialized(context)
    }

    val config by HyperOsSpeakerBalanceHook.config.collectAsState()
    val rotation by HyperOsSpeakerBalanceHook.activeRotation.collectAsState()
    val isSpeakerRoute by HyperOsSpeakerBalanceHook.lastSpeakerRouteActive.collectAsState()
    val engineStatus by HyperOsSpeakerBalanceHook.lastEngineStatus.collectAsState()
    val deviceInfo = remember { HyperOsSpeakerBalanceHook.getDeviceCompatibilityInfo() }

    val deviceBadgeText = remember(deviceInfo) {
        when {
            deviceInfo.isPocoF7Onyx && deviceInfo.isHyperOs ->
                "Detected: POCO F7 (onyx) · HyperOS"
            deviceInfo.isHyperOs ->
                "Detected: HyperOS (${deviceInfo.device}) · Calibrated for POCO F7 (onyx)"
            else ->
                "Detected: ${deviceInfo.manufacturer} ${deviceInfo.model} (${deviceInfo.device}) · Built for HyperOS / POCO F7 (onyx)"
        }
    }

    val rotationLabel = when (rotation) {
        Surface.ROTATION_90 -> "90°"
        Surface.ROTATION_270 -> "270°"
        else -> "0°"
    }

    val liveStateText = when {
        !config.enabled -> "Disabled · Standard EQ active"
        !isSpeakerRoute -> "Standby · Non-speaker output (0.0 dB)"
        config.mode == Mode.DOLBY_MINUS_MISOUND -> "Active · Built-in Speaker · Dolby − MiSound"
        config.autoRotate -> "Active · Built-in Speaker · Dolby Only ($rotationLabel)"
        else -> "Active · Built-in Speaker · Dolby Only (0°)"
    }
    val peakPreview = remember(config, rotation) {
        HyperOsSpeakerBalanceHook.formatPeakCutPreview(config, rotation)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(palette.sLow)
            .border(1.dp, palette.outlineV.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .padding(16.dp)
            .testTag("hyperos_speaker_optimization_card"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "HYPEROS SPEAKER OPTIMIZATION",
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            letterSpacing = 0.8.sp,
            color = palette.primary
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(palette.sHigh)
                .border(1.dp, palette.outlineV.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = palette.primary,
                modifier = Modifier.size(16.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "For HyperOS only · Tested and extracted from POCO F7 (onyx)",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.onSurface
                )
                Text(
                    text = deviceBadgeText,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.5.sp,
                    color = if (deviceInfo.isPocoF7Onyx) palette.primary else palette.onVar
                )
            }
        }

        V7SwitchRow(
            title = "Speaker optimization",
            subtitle = "Asymmetric L/R balance & headroom trim on built-in speakers only (resets to 0 dB on headphones/Bluetooth)",
            checked = config.enabled,
            enabled = true,
            onCheckedChange = { checked ->
                HyperOsSpeakerBalanceHook.updateConfig(context) { it.copy(enabled = checked) }
            },
            testTag = "hyperos_speaker_balance_switch"
        )

        AnimatedVisibility(visible = config.enabled) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HorizontalDivider(color = palette.outlineV.copy(alpha = 0.5f))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSpeakerRoute) palette.primaryC.copy(alpha = 0.45f)
                            else palette.sHigh
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = liveStateText,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = if (isSpeakerRoute) palette.primary else palette.onVar,
                        modifier = Modifier.testTag("hyperos_speaker_live_status")
                    )
                    Text(
                        text = peakPreview,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.5.sp,
                        color = palette.onSurface,
                        modifier = Modifier.testTag("hyperos_speaker_peak_preview")
                    )
                    Text(
                        text = "Engine: $engineStatus",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.5.sp,
                        color = palette.onVar,
                        modifier = Modifier.testTag("hyperos_speaker_engine_status")
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Compensation Mode",
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = palette.onSurface
                    )
                    V7SegmentedRow(
                        options = listOf(
                            Mode.DOLBY_MINUS_MISOUND.id to "Dolby − MiSound",
                            Mode.DOLBY_ONLY.id to "Dolby Only"
                        ),
                        selectedValue = config.mode.id,
                        enabled = true,
                        onSelect = { selectedId ->
                            val nextMode = Mode.fromId(selectedId)
                            HyperOsSpeakerBalanceHook.updateConfig(context) { it.copy(mode = nextMode) }
                        },
                        modifier = Modifier.testTag("hyperos_speaker_mode_selector")
                    )

                    if (config.mode == Mode.DOLBY_MINUS_MISOUND) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Turn off if Dolby Atmos is ON — leaving Dolby − MiSound active with Dolby on double-cuts the earpiece.",
                                fontSize = 11.5.sp,
                                color = palette.onSurface,
                                modifier = Modifier.testTag("hyperos_dolby_warning_caption")
                            )
                        }
                    } else {
                        Text(
                            text = "Use when system MiSound is disabled.",
                            fontSize = 11.5.sp,
                            color = palette.onVar
                        )
                    }
                }

                HorizontalDivider(color = palette.outlineV.copy(alpha = 0.5f))

                V7SwitchRow(
                    title = "Auto-rotate profile (0° / 90° / 270°)",
                    subtitle = "Switches landscape spatializer curves by screen rotation in Dolby Only mode",
                    checked = config.autoRotate,
                    enabled = true,
                    onCheckedChange = { checked ->
                        HyperOsSpeakerBalanceHook.updateConfig(context) { it.copy(autoRotate = checked) }
                    },
                    testTag = "hyperos_speaker_auto_rotate_switch"
                )

                HorizontalDivider(color = palette.outlineV.copy(alpha = 0.5f))

                V7SwitchRow(
                    title = "Swap Left / Right channels",
                    subtitle = "Mirrors the correction curve onto the opposite channel if earpiece L/R is inverted",
                    checked = config.swapChannels,
                    enabled = true,
                    onCheckedChange = { checked ->
                        HyperOsSpeakerBalanceHook.updateConfig(context) { it.copy(swapChannels = checked) }
                    },
                    testTag = "hyperos_speaker_swap_lr_switch"
                )

                HorizontalDivider(color = palette.outlineV.copy(alpha = 0.5f))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val pct = (config.deltaScale * 100f).roundToInt().coerceIn(50, 100)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Compensation strength",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.onSurface
                        )
                        Text(
                            text = "$pct%",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = palette.primary,
                            modifier = Modifier.testTag("hyperos_speaker_strength_value")
                        )
                    }
                    Text(
                        text = "Scale attenuation depth (50%–100%) by ear if upper-mids sound over-damped",
                        fontSize = 11.5.sp,
                        color = palette.onVar
                    )
                    Slider(
                        value = config.deltaScale,
                        onValueChange = { raw ->
                            val stepped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.5f, 1.0f)
                            HyperOsSpeakerBalanceHook.updateConfig(context) { it.copy(deltaScale = stepped) }
                        },
                        valueRange = 0.5f..1.0f,
                        steps = 9,
                        colors = SliderDefaults.colors(
                            thumbColor = palette.primary,
                            activeTrackColor = palette.primary,
                            inactiveTrackColor = palette.sTop
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("hyperos_speaker_strength_slider")
                    )
                }
            }
        }
    }
}
