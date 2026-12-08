package com.example.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Pure white rounded overflow popup menu with crisp black text and icons.
 */
@Composable
fun ClaudeWhiteDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val activeTypography = MaterialTheme.typography
    MaterialTheme(
        colorScheme = lightColorScheme(
            surface = Color.White,
            background = Color.White,
            surfaceVariant = Color(0xFFF6F4EE),
            surfaceTint = Color.Transparent,
            onSurface = Color(0xFF141413)
        ),
        shapes = Shapes(extraSmall = RoundedCornerShape(16.dp)),
        typography = activeTypography
    ) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            modifier = modifier
                .background(Color.White, RoundedCornerShape(16.dp))
                .border(1.dp, Color(0xFFEAE7E1), RoundedCornerShape(16.dp)),
            content = content
        )
    }
}

/**
 * Shared 3-dot overflow menu for Recent history items on both Home Screen and Sidebar Recent tab.
 * Exact option order: Select, Favourite, Properties, Remove from history.
 */
@Composable
fun RecentHistoryOverflowMenu(
    expanded: Boolean,
    isFavorite: Boolean,
    isSelected: Boolean,
    onDismiss: () -> Unit,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    onProperties: () -> Unit,
    onRemoveFromHistory: () -> Unit
) {
    ClaudeWhiteDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .widthIn(min = 188.dp, max = 232.dp)
            .testTag("recent_history_overflow_menu")
    ) {
        RecentMenuRow(
            label = if (isSelected) "Deselect" else "Select",
            icon = Icons.Outlined.CheckCircle,
            tint = Color(0xFF141413),
            testTag = "recent_menu_select",
            onClick = {
                onDismiss()
                onSelect()
            }
        )
        RecentMenuRow(
            label = if (isFavorite) "Remove favourite" else "Favourite",
            icon = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
            tint = if (isFavorite) Color(0xFFD9941E) else Color(0xFF141413),
            textColor = Color(0xFF141413),
            testTag = "recent_menu_favourite",
            onClick = {
                onDismiss()
                onToggleFavorite()
            }
        )
        RecentMenuRow(
            label = "Properties",
            icon = Icons.Outlined.Info,
            tint = Color(0xFF141413),
            testTag = "recent_menu_properties",
            onClick = {
                onDismiss()
                onProperties()
            }
        )
        HorizontalDivider(
            color = Color(0xFFEBE8E0),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
        )
        RecentMenuRow(
            label = "Remove from history",
            icon = Icons.Outlined.DeleteOutline,
            tint = Color(0xFF141413),
            textColor = Color(0xFF141413),
            testTag = "recent_menu_remove",
            onClick = {
                onDismiss()
                onRemoveFromHistory()
            }
        )
    }
}

@Composable
private fun RecentMenuRow(
    label: String,
    icon: ImageVector,
    tint: Color,
    testTag: String,
    textColor: Color = tint,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = textColor,
                maxLines = 1
            )
        },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        },
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
        modifier = Modifier
            .height(42.dp)
            .testTag(testTag)
    )
}

/**
 * Compact header bar shown when multi-selecting recent history entries inside Sidebar or Home.
 */
@Composable
fun RecentSelectionHeaderStrip(
    selectedCount: Int,
    allSelected: Boolean,
    onSelectAllToggle: () -> Unit,
    onClearSelection: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onClearSelection,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Exit selection",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "$selectedCount selected",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            TextButton(
                onClick = onSelectAllToggle,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.testTag("recent_select_all_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.SelectAll,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (allSelected) "Deselect all" else "Select all",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/**
 * Flat docked bottom action bar for selected Recent history items.
 */
@Composable
fun RecentSelectionActionBar(
    selectedCount: Int,
    allFavorites: Boolean,
    canShowProperties: Boolean,
    onToggleFavorites: () -> Unit,
    onShowProperties: () -> Unit,
    onRemoveSelected: () -> Unit,
    applyNavPadding: Boolean = true,
    modifier: Modifier = Modifier
) {
    val activeCharcoal = Color(0xFF1C1B1F)
    Surface(
        shape = RectangleShape,
        color = Color.White,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = 1.dp,
                color = Color(0xFFE6E4DF)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (applyNavPadding) Modifier.navigationBarsPadding() else Modifier)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                RecentActionBarItem(
                    icon = if (allFavorites) Icons.Filled.Star else Icons.Outlined.StarOutline,
                    label = if (allFavorites) "Unfavourite" else "Favourite",
                    tint = if (allFavorites) Color(0xFFD9941E) else activeCharcoal,
                    onClick = onToggleFavorites,
                    testTag = "recent_batch_favourite"
                )
                if (canShowProperties) {
                    RecentActionBarItem(
                        icon = Icons.Outlined.Info,
                        label = "Properties",
                        tint = activeCharcoal,
                        onClick = onShowProperties,
                        testTag = "recent_batch_properties"
                    )
                }
                RecentActionBarItem(
                    icon = Icons.Outlined.DeleteOutline,
                    label = if (selectedCount > 1) "Remove ($selectedCount)" else "Remove",
                    tint = activeCharcoal,
                    onClick = onRemoveSelected,
                    testTag = "recent_batch_remove"
                )
            }
        }
    }
}

@Composable
private fun RecentActionBarItem(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Column(
        modifier = Modifier
            .widthIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1
        )
    }
}
