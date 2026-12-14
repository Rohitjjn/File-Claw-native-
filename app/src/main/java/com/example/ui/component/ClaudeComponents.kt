package com.example.ui.component

import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.glass
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import com.example.ui.theme.ClaudeMutedText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClaudeAppBar(
    title: String,
    onNavIconClick: (() -> Unit)? = null,
    navIcon: ImageVector? = Icons.Default.Menu,
    actions: @Composable RowScope.() -> Unit = {},
    modifier: Modifier = Modifier,
    surfaceColor: Color? = null,
    windowInsets: WindowInsets = WindowInsets.statusBars
) {
    Surface(
        color = surfaceColor ?: MaterialTheme.colorScheme.background,
        modifier = modifier
            .testTag("claude_app_bar")
            .fillMaxWidth()
    ) {
        Column {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.2).sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    if (onNavIconClick != null && navIcon != null) {
                        IconButton(onClick = onNavIconClick, modifier = Modifier.testTag("app_bar_nav_icon")) {
                            Icon(
                                imageVector = navIcon,
                                contentDescription = "Navigation Menu",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurface
                ),
                windowInsets = windowInsets
            )
            HorizontalDivider(
                thickness = 0.8.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
            )
        }
    }
}

@Composable
fun ClaudeButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    containerColor: Color? = null,
    testTag: String = "claude_button"
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 2.dp,
            pressedElevation = 0.dp
        ),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor ?: MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = (containerColor ?: MaterialTheme.colorScheme.primary).copy(alpha = 0.5f)
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        modifier = modifier
            .testTag(testTag)
            .minimumInteractiveComponentSize()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
            )
        }
    }
}


fun Modifier.premiumLoadingPulse(isLoading: Boolean): Modifier = this.then(
    if (isLoading) {
        Modifier.graphicsLayer {
            alpha = 0.5f // Simplified premium dim effect without heavy infinite animations
        }
    } else {
        Modifier
    }
)

@Composable
fun PremiumSkeleton(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition()
    val alpha by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 0.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        )
    )
    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = alpha), RoundedCornerShape(8.dp))
    )
}

@Composable
fun PremiumLoadingIndicator(modifier: Modifier = Modifier, text: String? = null) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(
            color = MaterialTheme.colorScheme.primary,
            strokeWidth = 4.dp,
            strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
            modifier = Modifier.size(48.dp)
        )
        if (text != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                modifier = Modifier.premiumLoadingPulse(true)
            )
        }
    }
}

@Composable
fun ClaudeCard(
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val borderColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.85f)
    }

    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    val cardShape = RoundedCornerShape(16.dp)
    Surface(
        shape = cardShape,
        color = containerColor,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
        shadowElevation = 0.5.dp,
        modifier = modifier.let {
            if (onClick != null) {
                it.clickable(onClick = onClick)
            } else {
                it
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            content = content
        )
    }
}

@Composable
fun FileIcon(
    extension: String,
    modifier: Modifier = Modifier,
    size: Int = 40
) {
    RealisticFileIcon(
        extension = extension,
        modifier = modifier,
        sizeDp = size
    )
}

fun formatFileSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format("%.1f MB", mb)
}

fun formatElapsedTime(timestamp: Long): String {
    val now = System.currentTimeMillis()
    val diff = now - timestamp
    if (diff < 60 * 1000) return "just now"
    val mins = diff / (60 * 1000)
    if (mins < 60) return if (mins == 1L) "1 min ago" else "$mins mins ago"
    val hours = mins / 60
    if (hours < 24) return if (hours == 1L) "1 hour ago" else "$hours hours ago"
    val days = hours / 24
    return if (days == 1L) "1 day ago" else "$days days ago"
}

@Composable
fun FileExtensionBadge(extension: String, modifier: Modifier = Modifier) {
    val ext = extension.uppercase()
    val (badgeBg, badgeFg) = when (ext) {
        "PDF", "PPT", "PPTX", "MP3", "WAV", "FLAC", "M4A", "OGG" ->
            Color(0xFFC62828).copy(alpha = 0.14f) to Color(0xFFC62828)
        "TXT", "LOG", "CFG", "INI" ->
            Color(0xFF475569).copy(alpha = 0.14f) to Color(0xFF475569)
        "DOC", "DOCX", "MD", "MP4", "MKV", "AVI" ->
            Color(0xFF2563EB).copy(alpha = 0.14f) to Color(0xFF2563EB)
        "PNG", "JPG", "JPEG", "WEBP", "GIF", "SVG", "XLS", "XLSX", "APK" ->
            Color(0xFF2E7D5B).copy(alpha = 0.14f) to Color(0xFF2E7D5B)
        "JSON", "XML", "HTML", "CSS", "JS", "KT", "PY", "ZIP", "RAR", "7Z", "TAR", "GZ" ->
            Color(0xFF475569).copy(alpha = 0.14f) to Color(0xFF334155)
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) to MaterialTheme.colorScheme.primary
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = badgeBg,
        modifier = modifier
    ) {
        Text(
            text = ext.take(4),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = badgeFg,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun StaggeredAnimatedItem(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var isVisible by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        val delayMillis = ((index % 12) * 35).toLong()
        kotlinx.coroutines.delay(delayMillis)
        isVisible = true
    }

    val alpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isVisible) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 260,
            easing = androidx.compose.animation.core.FastOutSlowInEasing
        ),
        label = "stagger_alpha"
    )

    val translationY by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isVisible) 0f else 28f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessLow
        ),
        label = "stagger_trans_y"
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                this.alpha = alpha
                this.translationY = translationY
            }
    ) {
        content()
    }
}
