package com.example.ui.video

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.video.SubtitleBackgroundStyle
import com.example.core.video.SubtitleColorPreset
import com.example.core.video.SubtitleEncodingPreset
import com.example.core.video.VideoDecoderPolicy
import com.example.core.video.VideoSubtitleSettings
import com.example.core.video.VideoSubtitleSettingsPolicy
import com.example.ui.player.EditorialFonts

private val SettingsSheetBg = Color(0xFF1E2533)
private val SettingsSheetSurface = Color(0xFF141923)
private val SettingsSheetBorder = Color(0xFF2B3548)
private val SettingsSheetInk = Color(0xFFF1F5F9)
private val SettingsSheetMuted = Color(0xFF94A3B8)
private val SettingsSheetBackdrop = Color(0x99000000)

/** Reusable straight-corner option picker sheet used for Decoder and Aspect Ratio choices. */
@Composable
fun <T> VideoOptionPickerSheet(
    visible: Boolean,
    title: String,
    subtitle: String? = null,
    options: List<T>,
    selectedOption: T,
    optionLabel: (T) -> String,
    optionDetail: (T) -> String? = { null },
    optionTestTag: (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    sheetTestTag: String
) {
    if (visible) BackHandler(onBack = onDismiss)
    val accent = MaterialTheme.colorScheme.primary
    StraightCornerSheetShell(
        visible = visible,
        title = title,
        subtitle = subtitle,
        sheetTestTag = sheetTestTag,
        onDismiss = onDismiss
    ) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
            options.forEach { option ->
                val isSelected = option == selectedOption
                val detail = optionDetail(option)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable { onSelect(option); onDismiss() }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag(optionTestTag(option)),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = optionLabel(option),
                            fontFamily = EditorialFonts.Sans,
                            fontSize = 15.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) accent else SettingsSheetInk
                        )
                        if (!detail.isNullOrBlank()) {
                            Text(
                                text = detail,
                                fontFamily = EditorialFonts.Sans,
                                fontSize = 12.sp,
                                color = SettingsSheetMuted
                            )
                        }
                    }
                    if (isSelected) {
                        Icon(Icons.Default.Check, contentDescription = "Selected", tint = accent, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/** Remembered subtitle appearance, position, sync delay, and character encoding sheet. */
@Composable
fun VideoSubtitleSettingsSheet(
    visible: Boolean,
    settings: VideoSubtitleSettings,
    onUpdateSettings: (VideoSubtitleSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val safe = VideoSubtitleSettingsPolicy.sanitize(settings)
    StraightCornerSheetShell(
        visible = visible,
        title = "Subtitle settings",
        subtitle = "Saved for ExoPlayer and VLC",
        sheetTestTag = "video_subtitle_settings_sheet",
        onDismiss = onDismiss,
        headerAction = {
            TextButton(
                onClick = { onUpdateSettings(VideoSubtitleSettings()) },
                modifier = Modifier.testTag("video_subtitle_settings_reset")
            ) {
                Text("Reset", color = accent, fontSize = 13.sp)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Size", fontFamily = EditorialFonts.Sans, fontSize = 13.sp, color = SettingsSheetInk)
                    Text("${safe.fontSizeSp.toInt()} sp", fontFamily = EditorialFonts.Mono, fontSize = 12.sp, color = accent)
                }
                Slider(
                    value = safe.fontSizeSp,
                    onValueChange = { onUpdateSettings(safe.copy(fontSizeSp = it)) },
                    valueRange = VideoSubtitleSettingsPolicy.MIN_FONT_SIZE_SP..VideoSubtitleSettingsPolicy.MAX_FONT_SIZE_SP,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = SettingsSheetBorder),
                    modifier = Modifier.testTag("video_subtitle_size_slider")
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Text color", fontFamily = EditorialFonts.Sans, fontSize = 13.sp, color = SettingsSheetInk)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SubtitleColorPreset.entries.forEach { preset ->
                        val selected = preset == safe.colorPreset
                        Surface(
                            shape = RectangleShape,
                            color = if (selected) accent.copy(alpha = 0.2f) else SettingsSheetSurface,
                            border = BorderStroke(1.dp, if (selected) accent else SettingsSheetBorder),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clickable { onUpdateSettings(safe.copy(colorPreset = preset)) }
                                .testTag("video_subtitle_color_${preset.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(Color(preset.argbHex)))
                                Text(preset.label, fontFamily = EditorialFonts.Sans, fontSize = 12.sp, color = SettingsSheetInk)
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Outline & background", fontFamily = EditorialFonts.Sans, fontSize = 13.sp, color = SettingsSheetInk)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SubtitleBackgroundStyle.entries.forEach { style ->
                        val selected = style == safe.backgroundStyle
                        Surface(
                            shape = RectangleShape,
                            color = if (selected) accent.copy(alpha = 0.2f) else SettingsSheetSurface,
                            border = BorderStroke(1.dp, if (selected) accent else SettingsSheetBorder),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clickable { onUpdateSettings(safe.copy(backgroundStyle = style)) }
                                .testTag("video_subtitle_bg_${style.name.lowercase()}")
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                                Text(style.label, fontFamily = EditorialFonts.Sans, fontSize = 12.sp, color = if (selected) accent else SettingsSheetInk)
                            }
                        }
                    }
                }
            }

            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Vertical position", fontFamily = EditorialFonts.Sans, fontSize = 13.sp, color = SettingsSheetInk)
                    Text("+${safe.bottomOffsetDp.toInt()} dp", fontFamily = EditorialFonts.Mono, fontSize = 12.sp, color = accent)
                }
                Slider(
                    value = safe.bottomOffsetDp,
                    onValueChange = { onUpdateSettings(safe.copy(bottomOffsetDp = it)) },
                    valueRange = VideoSubtitleSettingsPolicy.MIN_BOTTOM_OFFSET_DP..VideoSubtitleSettingsPolicy.MAX_BOTTOM_OFFSET_DP,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = SettingsSheetBorder),
                    modifier = Modifier.testTag("video_subtitle_offset_slider")
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Subtitle delay", fontFamily = EditorialFonts.Sans, fontSize = 13.sp, color = SettingsSheetInk)
                SyncDelayStepper(
                    delayMs = safe.delayMs,
                    stepMs = VideoSubtitleSettingsPolicy.DELAY_STEP_MS,
                    minMs = VideoSubtitleSettingsPolicy.MIN_DELAY_MS,
                    maxMs = VideoSubtitleSettingsPolicy.MAX_DELAY_MS,
                    minusTag = "video_subtitle_delay_minus",
                    plusTag = "video_subtitle_delay_plus",
                    onChange = { onUpdateSettings(safe.copy(delayMs = it)) }
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Text encoding", fontFamily = EditorialFonts.Sans, fontSize = 13.sp, color = SettingsSheetInk)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SubtitleEncodingPreset.entries.forEach { preset ->
                        val selected = preset == safe.encoding
                        Surface(
                            shape = RectangleShape,
                            color = if (selected) accent.copy(alpha = 0.2f) else SettingsSheetSurface,
                            border = BorderStroke(1.dp, if (selected) accent else SettingsSheetBorder),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clickable { onUpdateSettings(safe.copy(encoding = preset)) }
                                .testTag("video_subtitle_enc_${preset.name.lowercase()}")
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                                Text(preset.label, fontFamily = EditorialFonts.Sans, fontSize = 12.sp, color = if (selected) accent else SettingsSheetInk)
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

/** Audio sync delay control sheet (`-5.0s..+5.0s`, `100ms` steps). */
@Composable
fun VideoAudioDelaySheet(
    visible: Boolean,
    audioDelayMs: Long,
    usingVlcFallback: Boolean,
    onChangeDelay: (Long) -> Unit,
    onSwitchToVlc: () -> Unit,
    onDismiss: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    StraightCornerSheetShell(
        visible = visible,
        title = "Audio delay",
        subtitle = "Adjust lip-sync (-5.0s to +5.0s)",
        sheetTestTag = "video_audio_delay_sheet",
        onDismiss = onDismiss,
        headerAction = {
            TextButton(
                onClick = { onChangeDelay(0L) },
                modifier = Modifier.testTag("video_audio_delay_reset")
            ) {
                Text("Reset", color = accent, fontSize = 13.sp)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SyncDelayStepper(
                delayMs = audioDelayMs,
                stepMs = VideoDecoderPolicy.AUDIO_SYNC_STEP_MS,
                minMs = VideoDecoderPolicy.AUDIO_SYNC_MIN_MS,
                maxMs = VideoDecoderPolicy.AUDIO_SYNC_MAX_MS,
                minusTag = "video_audio_delay_minus",
                plusTag = "video_audio_delay_plus",
                onChange = onChangeDelay
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { onChangeDelay((audioDelayMs - 500L).coerceIn(VideoDecoderPolicy.AUDIO_SYNC_MIN_MS, VideoDecoderPolicy.AUDIO_SYNC_MAX_MS)) },
                    shape = RectangleShape,
                    border = BorderStroke(1.dp, SettingsSheetBorder),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("-0.5s", fontFamily = EditorialFonts.Mono, color = SettingsSheetInk)
                }
                OutlinedButton(
                    onClick = { onChangeDelay((audioDelayMs + 500L).coerceIn(VideoDecoderPolicy.AUDIO_SYNC_MIN_MS, VideoDecoderPolicy.AUDIO_SYNC_MAX_MS)) },
                    shape = RectangleShape,
                    border = BorderStroke(1.dp, SettingsSheetBorder),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("+0.5s", fontFamily = EditorialFonts.Mono, color = SettingsSheetInk)
                }
            }
            if (!usingVlcFallback) {
                Text(
                    text = "Live audio delay runs on VLC decoder. Switch now to apply immediately.",
                    fontFamily = EditorialFonts.Sans,
                    fontSize = 12.sp,
                    color = SettingsSheetMuted
                )
                Button(
                    onClick = { onSwitchToVlc(); onDismiss() },
                    shape = RectangleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("video_audio_delay_switch_vlc")
                ) {
                    Text("Switch to VLC", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun SyncDelayStepper(
    delayMs: Long,
    stepMs: Long,
    minMs: Long,
    maxMs: Long,
    minusTag: String,
    plusTag: String,
    onChange: (Long) -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = RectangleShape,
            color = SettingsSheetSurface,
            border = BorderStroke(1.dp, SettingsSheetBorder),
            modifier = Modifier.size(48.dp).clickable { onChange((delayMs - stepMs).coerceIn(minMs, maxMs)) }.testTag(minusTag)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Remove, contentDescription = "Decrease delay", tint = SettingsSheetInk, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = VideoDecoderPolicy.formatSyncDelayLabel(delayMs),
            fontFamily = EditorialFonts.Mono,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (delayMs == 0L) SettingsSheetInk else accent,
            modifier = Modifier.widthIn(min = 76.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Surface(
            shape = RectangleShape,
            color = SettingsSheetSurface,
            border = BorderStroke(1.dp, SettingsSheetBorder),
            modifier = Modifier.size(48.dp).clickable { onChange((delayMs + stepMs).coerceIn(minMs, maxMs)) }.testTag(plusTag)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Add, contentDescription = "Increase delay", tint = SettingsSheetInk, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun StraightCornerSheetShell(
    visible: Boolean,
    title: String,
    subtitle: String? = null,
    sheetTestTag: String,
    onDismiss: () -> Unit,
    headerAction: @Composable () -> Unit = {},
    content: @Composable () -> Unit
) {
    if (visible) BackHandler(onBack = onDismiss)
    AnimatedVisibility(visible = visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(150))) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SettingsSheetBackdrop)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
        )
    }
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(tween(220)) { it } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(140))
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Surface(
                shape = RectangleShape,
                color = SettingsSheetBg,
                border = BorderStroke(1.dp, SettingsSheetBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                    .testTag(sheetTestTag)
            ) {
                Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(title, fontFamily = EditorialFonts.Serif, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = SettingsSheetInk)
                            if (!subtitle.isNullOrBlank()) {
                                Text(subtitle, fontFamily = EditorialFonts.Sans, fontSize = 12.sp, color = SettingsSheetMuted)
                            }
                        }
                        headerAction()
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = SettingsSheetInk)
                        }
                    }
                    HorizontalDivider(color = SettingsSheetBorder)
                    content()
                }
            }
        }
    }
}
