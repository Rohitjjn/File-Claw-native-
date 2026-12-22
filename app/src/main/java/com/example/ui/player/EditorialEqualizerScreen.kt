package com.example.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.audio.EqualizerBandState
import com.example.core.audio.EqualizerStatePolicy
import com.example.viewmodel.PlayerViewModel
import kotlin.math.roundToInt

/**
 * Full-screen Equalizer editor styled in the Round 19 Claude Warm Editorial palette.
 * Reachable exclusively from the music player's 3-dot overflow menu.
 *
 * Applies contrast adjustments documented in the Round 20 `contrast.py` audit:
 * - Switch ON thumb `#FFFFFF` on `#D97757` (3.12:1).
 * - Switch OFF track `#6B6860` in Light mode so `#FFFFFF` thumb achieves 5.56:1.
 * - Light slider active track uses `#C66444` (3.45:1 on `#F2EFE9`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorialEqualizerScreen(
    playerViewModel: PlayerViewModel,
    isDarkTheme: Boolean = isSystemInDarkTheme(),
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val eqState by playerViewModel.equalizerState.collectAsState()
    val editorialColors = if (isDarkTheme) DarkEditorialPlayerColors else LightEditorialPlayerColors

    SystemBarsAppearanceEffect(isDarkCanvas = isDarkTheme)
    BackHandler { onBackClick() }

    CompositionLocalProvider(LocalEditorialColors provides editorialColors) {
        val colors = LocalEditorialColors.current
        val controlsEnabled = eqState.enabled && eqState.deviceSupported
        val bodyAlpha by animateFloatAsState(
            targetValue = if (controlsEnabled) 1f else 0.38f,
            animationSpec = tween(180),
            label = "eq_body_alpha"
        )

        val switchColors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = colors.terracotta,
            checkedBorderColor = colors.terracotta,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = if (colors.isDark) colors.strong else colors.secondary,
            uncheckedBorderColor = if (colors.isDark) colors.strong else colors.secondary,
            disabledCheckedThumbColor = Color.White.copy(alpha = 0.7f),
            disabledUncheckedThumbColor = Color.White.copy(alpha = 0.7f),
            disabledCheckedTrackColor = colors.terracotta.copy(alpha = 0.4f),
            disabledUncheckedTrackColor = colors.strong.copy(alpha = 0.45f)
        )

        val sliderActiveColor = if (colors.isDark) colors.terracotta else colors.terracottaText
        val sliderInactiveColor = if (colors.isDark) colors.hairline else colors.strong

        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = modifier
                .fillMaxSize()
                .editorialPaperTexture(colors.paper, colors.dotGrid)
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("equalizer_screen")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 440.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier
                            .semantics { contentDescription = "Back to music player" }
                            .testTag("equalizer_back")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(colors.elevated)
                                .border(1.dp, colors.hairline, CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ChevronLeft,
                                contentDescription = null,
                                tint = colors.ink,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Equalizer",
                            fontFamily = EditorialFonts.Serif,
                            fontWeight = FontWeight.Medium,
                            fontSize = 26.sp,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = eqState.statusLabel,
                            fontFamily = EditorialFonts.Mono,
                            fontSize = 11.sp,
                            color = colors.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Master ON/OFF card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.elevated,
                    border = BorderStroke(1.dp, colors.hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (controlsEnabled) colors.terracottaTint else colors.surface
                                )
                                .border(
                                    1.dp,
                                    if (controlsEnabled) colors.terracottaText.copy(alpha = 0.45f) else colors.hairline,
                                    RoundedCornerShape(12.dp)
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Equalizer,
                                contentDescription = null,
                                tint = if (controlsEnabled) colors.terracottaText else colors.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (eqState.enabled) "Equalizer on" else "Equalizer off",
                                fontFamily = EditorialFonts.Sans,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp,
                                color = colors.ink
                            )
                            Text(
                                text = if (eqState.enabled) {
                                    "Applied to the music player audio session"
                                } else {
                                    "Bypassed — flat response"
                                },
                                fontFamily = EditorialFonts.Sans,
                                fontSize = 12.sp,
                                color = colors.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Switch(
                            checked = eqState.enabled,
                            onCheckedChange = { enabled -> playerViewModel.setEqualizerEnabled(enabled) },
                            enabled = eqState.deviceSupported,
                            colors = switchColors,
                            modifier = Modifier.testTag("equalizer_toggle")
                        )
                    }
                }

                // Inline calm status notice when device does not support Equalizer effect
                if (!eqState.deviceSupported) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = null,
                                tint = colors.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "This device does not expose a hardware or software equalizer for this audio output.",
                                fontFamily = EditorialFonts.Sans,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = colors.secondary
                            )
                        }
                    }
                } else if (!eqState.enabled) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Turn on to shape the sound — applies to the music player only",
                        fontFamily = EditorialFonts.Sans,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = colors.secondary,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Interactive body dimmed when OFF
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(bodyAlpha)
                ) {
                    Text(
                        text = "PRESETS",
                        fontFamily = EditorialFonts.Mono,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp,
                        letterSpacing = 1.2.sp,
                        color = colors.secondary,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    val visiblePresets = buildList {
                        addAll(EqualizerStatePolicy.PRESET_NAMES)
                        if (eqState.isCustom) {
                            add(EqualizerStatePolicy.PRESET_CUSTOM)
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        visiblePresets.forEach { presetName ->
                            val selected = eqState.activePresetName == presetName
                            val isCustomTag = presetName == EqualizerStatePolicy.PRESET_CUSTOM
                            EqualizerPresetChip(
                                label = presetName,
                                selected = selected,
                                enabled = controlsEnabled && !isCustomTag,
                                testTag = EqualizerStatePolicy.presetTestTag(presetName),
                                onClick = {
                                    if (!isCustomTag) {
                                        playerViewModel.applyEqualizerPreset(presetName)
                                    }
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                    ) {
                        Text(
                            text = "FREQUENCY BANDS",
                            fontFamily = EditorialFonts.Mono,
                            fontWeight = FontWeight.Medium,
                            fontSize = 11.sp,
                            letterSpacing = 1.2.sp,
                            color = colors.secondary
                        )
                        Text(
                            text = "${eqState.bandCount} bands",
                            fontFamily = EditorialFonts.Mono,
                            fontSize = 11.sp,
                            color = colors.mutedText
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.elevated,
                        border = BorderStroke(1.dp, colors.hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            eqState.bands.forEach { band ->
                                EqualizerBandRow(
                                    band = band,
                                    enabled = controlsEnabled,
                                    activeColor = sliderActiveColor,
                                    inactiveColor = sliderInactiveColor,
                                    onValueChange = { percent ->
                                        playerViewModel.setEqualizerBandPercent(band.index, percent)
                                    }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TextButton(
                            onClick = { playerViewModel.resetEqualizer() },
                            enabled = controlsEnabled,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("equalizer_reset")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.RestartAlt,
                                contentDescription = null,
                                tint = if (controlsEnabled) colors.terracottaText else colors.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Reset to Flat",
                                fontFamily = EditorialFonts.Sans,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = if (controlsEnabled) colors.terracottaText else colors.secondary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun EqualizerPresetChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val colors = LocalEditorialColors.current
    val bgColor by animateColorAsState(
        targetValue = if (selected) colors.terracottaTint else colors.surface,
        animationSpec = tween(160),
        label = "eq_preset_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) colors.terracottaText else colors.hairline,
        animationSpec = tween(160),
        label = "eq_preset_border"
    )
    val textColor = if (selected) colors.terracottaText else colors.ink

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Text(
                text = label,
                fontFamily = EditorialFonts.Sans,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                fontSize = 13.sp,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EqualizerBandRow(
    band: EqualizerBandState,
    enabled: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    onValueChange: (Int) -> Unit
) {
    val colors = LocalEditorialColors.current

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
    ) {
        Text(
            text = band.label,
            fontFamily = EditorialFonts.Mono,
            fontSize = 12.sp,
            color = colors.secondary,
            maxLines = 1,
            modifier = Modifier.width(56.dp)
        )

        Slider(
            value = band.percent.toFloat(),
            onValueChange = { raw -> onValueChange(raw.roundToInt()) },
            valueRange = EqualizerStatePolicy.MIN_PERCENT.toFloat()..EqualizerStatePolicy.MAX_PERCENT.toFloat(),
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = activeColor,
                activeTrackColor = activeColor,
                inactiveTrackColor = inactiveColor,
                disabledThumbColor = colors.secondary,
                disabledActiveTrackColor = colors.secondary,
                disabledInactiveTrackColor = inactiveColor.copy(alpha = 0.6f)
            ),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .padding(horizontal = 6.dp)
                .semantics {
                    contentDescription = "${band.label} band at ${EqualizerStatePolicy.formatPercentLabel(band.percent)}"
                }
                .testTag("equalizer_band_${band.index}")
        )

        Text(
            text = EqualizerStatePolicy.formatPercentLabel(band.percent),
            fontFamily = EditorialFonts.Mono,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            color = if (band.percent == 0) colors.secondary else colors.ink,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(46.dp)
        )
    }
}
