package com.example.ui.video

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.text.Cue
import com.example.core.video.SubtitleBackgroundStyle
import com.example.core.video.VideoSubtitleSettings
import com.example.core.video.VideoSubtitleSettingsPolicy

/**
 * Custom Compose subtitle renderer kept outside pinch-zoom transforms so subtitles stay crisp,
 * bottom-centered inside the video area, clear of controls/nav bars, and Devanagari/Hindi-safe.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VideoSubtitleOverlay(
    cues: List<Cue>,
    settings: VideoSubtitleSettings,
    controlsVisible: Boolean,
    isInPipMode: Boolean,
    modifier: Modifier = Modifier
) {
    if (cues.isEmpty()) return

    val safe = VideoSubtitleSettingsPolicy.sanitize(settings)
    val effectiveFontSp = if (isInPipMode) {
        (safe.fontSizeSp * 0.62f).coerceIn(9f, 13f)
    } else {
        safe.fontSizeSp
    }
    val bottomPaddingDp = VideoSubtitleSettingsPolicy.computeBottomPaddingDp(
        controlsVisible = controlsVisible,
        isInPip = isInPipMode,
        userBottomOffsetDp = safe.bottomOffsetDp
    )
    val textColor = Color(safe.colorPreset.argbHex)
    val boxColor = when (safe.backgroundStyle) {
        SubtitleBackgroundStyle.TRANSLUCENT_BOX -> Color.Black.copy(alpha = 0.58f)
        SubtitleBackgroundStyle.SOLID_BOX -> Color.Black.copy(alpha = 0.92f)
        else -> Color.Transparent
    }
    val containerModifier = if (isInPipMode) {
        modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = bottomPaddingDp.dp)
            .testTag("video_subtitle_overlay")
    } else {
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, bottom = bottomPaddingDp.dp)
            .testTag("video_subtitle_overlay")
    }

    Box(modifier = containerModifier, contentAlignment = Alignment.BottomCenter) {
        Column(
            modifier = Modifier.widthIn(max = 680.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (isInPipMode) 2.dp else 4.dp)
        ) {
            cues.forEach { cue ->
                val bmp = cue.bitmap
                if (bmp != null) {
                    val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = "Subtitle image",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth(if (isInPipMode) 0.9f else 0.85f)
                    )
                } else {
                    val rawText = cue.text?.toString()?.trim().orEmpty()
                    if (rawText.isNotEmpty()) {
                        SubtitleLineText(
                            text = rawText,
                            fontSizeSp = effectiveFontSp,
                            textColor = textColor,
                            backgroundStyle = safe.backgroundStyle,
                            boxColor = boxColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SubtitleLineText(
    text: String,
    fontSizeSp: Float,
    textColor: Color,
    backgroundStyle: SubtitleBackgroundStyle,
    boxColor: Color
) {
    // FontFamily.SansSerif ensures full system shaping fallback for Hindi/Devanagari & CJK scripts.
    val baseStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = fontSizeSp.sp,
        lineHeight = (fontSizeSp * 1.32f).sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center
    )
    val boxMod = if (boxColor.alpha > 0f) {
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(boxColor)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    } else {
        Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
    }

    Box(modifier = boxMod, contentAlignment = Alignment.Center) {
        if (backgroundStyle == SubtitleBackgroundStyle.OUTLINE) {
            Text(
                text = text,
                style = baseStyle.copy(
                    color = Color.Black,
                    drawStyle = Stroke(
                        width = (fontSizeSp * 0.22f).coerceIn(3f, 7f),
                        join = StrokeJoin.Round
                    )
                ),
                textAlign = TextAlign.Center
            )
            Text(
                text = text,
                style = baseStyle.copy(color = textColor),
                textAlign = TextAlign.Center
            )
        } else {
            val shadow = if (backgroundStyle == SubtitleBackgroundStyle.SHADOW) {
                Shadow(
                    color = Color.Black.copy(alpha = 0.95f),
                    offset = Offset(1.5f, 2f),
                    blurRadius = 6f
                )
            } else {
                null
            }
            Text(
                text = text,
                style = baseStyle.copy(color = textColor, shadow = shadow),
                textAlign = TextAlign.Center
            )
        }
    }
}
