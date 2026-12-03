package com.example.ui.browser

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ItemSizePreset
import com.example.model.SortBy
import com.example.model.ViewMode
import com.example.ui.components.glassSpecularBorder
import com.example.ui.components.glassSurfaceColor

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ViewOptionsBottomSheet(
    activeViewMode: ViewMode,
    activeItemSize: ItemSizePreset,
    activeSortBy: SortBy,
    activeSortAscending: Boolean,
    onSelectViewMode: (ViewMode) -> Unit,
    onSelectItemSize: (ItemSizePreset) -> Unit,
    onSelectSort: (SortBy, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = glassSurfaceColor(MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("view_options_bottom_sheet"),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = "View & Grid Options",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Customize layout density, card size, and sorting",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 1. Layout Mode Cards (List vs Grid)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "LAYOUT STYLE",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LayoutModeCard(
                        title = "List View",
                        subtitle = "Clean detail rows",
                        icon = Icons.AutoMirrored.Rounded.ViewList,
                        selected = activeViewMode == ViewMode.LIST,
                        onClick = { onSelectViewMode(ViewMode.LIST) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sheet_mode_list")
                    )
                    LayoutModeCard(
                        title = "Grid View",
                        subtitle = "Visual cards & thumbs",
                        icon = Icons.Rounded.GridView,
                        selected = activeViewMode == ViewMode.GRID,
                        onClick = { onSelectViewMode(ViewMode.GRID) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sheet_mode_grid")
                    )
                }
            }

            // 2. Density / Size Visual Wireframe Cards
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (activeViewMode == ViewMode.GRID) "GRID CARD SIZE" else "ROW DENSITY",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ItemSizePreset.entries.forEach { preset ->
                        val shortTag = when (preset) {
                            ItemSizePreset.SMALL -> "s"
                            ItemSizePreset.NORMAL -> "m"
                            ItemSizePreset.LARGE -> "l"
                            ItemSizePreset.EXTRA_LARGE -> "xl"
                        }
                        val colHint = if (activeViewMode == ViewMode.GRID) {
                            when (preset) {
                                ItemSizePreset.SMALL -> "3 cols"
                                ItemSizePreset.NORMAL -> "2 cols"
                                ItemSizePreset.LARGE -> "2 cols • Tall"
                                ItemSizePreset.EXTRA_LARGE -> "1 col • Big"
                            }
                        } else {
                            when (preset) {
                                ItemSizePreset.SMALL -> "Compact"
                                ItemSizePreset.NORMAL -> "Balanced"
                                ItemSizePreset.LARGE -> "Roomy"
                                ItemSizePreset.EXTRA_LARGE -> "Extra Big"
                            }
                        }
                        SizeDensityCard(
                            preset = preset,
                            viewMode = activeViewMode,
                            hint = colHint,
                            selected = activeItemSize == preset,
                            onClick = { onSelectItemSize(preset) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("size_preset_$shortTag")
                        )
                    }
                }
            }

            // 3. Sort Order & Direction
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Sort,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "SORT BY",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectSort(activeSortBy, !activeSortAscending) }
                            .testTag("sheet_sort_direction_btn")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (activeSortAscending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (activeSortAscending) "Ascending" else "Descending",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SortBy.entries.forEach { sortOption ->
                        val selected = activeSortBy == sortOption
                        FilterChip(
                            selected = selected,
                            onClick = {
                                val nextAsc = if (activeSortBy == sortOption) !activeSortAscending else true
                                onSelectSort(sortOption, nextAsc)
                            },
                            label = {
                                Text(
                                    text = sortOption.displayName,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LayoutModeCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    val bg by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        },
        animationSpec = spring(),
        label = "layout_card_bg"
    )

    Surface(
        shape = shape,
        color = bg,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .let { mod ->
                if (selected) mod.border(1.5.dp, MaterialTheme.colorScheme.primary, shape)
                else mod.glassSpecularBorder(shape)
            }
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SizeDensityCard(
    preset: ItemSizePreset,
    viewMode: ViewMode,
    hint: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(15.dp)
    val bg by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
        },
        animationSpec = spring(),
        label = "density_card_bg"
    )
    val accentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)

    Surface(
        shape = shape,
        color = bg,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .let { mod ->
                if (selected) mod.border(1.5.dp, MaterialTheme.colorScheme.primary, shape)
                else mod.glassSpecularBorder(shape)
            }
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MiniLayoutWireframe(
                preset = preset,
                viewMode = viewMode,
                accentColor = accentColor
            )
            Text(
                text = preset.displayName,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MiniLayoutWireframe(
    preset: ItemSizePreset,
    viewMode: ViewMode,
    accentColor: Color
) {
    Box(
        modifier = Modifier
            .size(width = 44.dp, height = 30.dp),
        contentAlignment = Alignment.Center
    ) {
        if (viewMode == ViewMode.LIST) {
            val rowCount = when (preset) {
                ItemSizePreset.SMALL -> 4
                ItemSizePreset.NORMAL -> 3
                ItemSizePreset.LARGE -> 2
                ItemSizePreset.EXTRA_LARGE -> 2
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(if (preset == ItemSizePreset.EXTRA_LARGE) 4.dp else 3.dp)
            ) {
                repeat(rowCount) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (preset == ItemSizePreset.EXTRA_LARGE) 10.dp else if (preset == ItemSizePreset.LARGE) 8.dp else 5.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(accentColor.copy(alpha = 0.72f))
                    )
                }
            }
        } else {
            when (preset) {
                ItemSizePreset.SMALL -> {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        repeat(2) {
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                repeat(3) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(RoundedCornerShape(2.5.dp))
                                            .background(accentColor.copy(alpha = 0.8f))
                                    )
                                }
                            }
                        }
                    }
                }
                ItemSizePreset.NORMAL -> {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        repeat(2) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                repeat(2) {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 16.dp, height = 11.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(accentColor.copy(alpha = 0.8f))
                                    )
                                }
                            }
                        }
                    }
                }
                ItemSizePreset.LARGE -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(2) {
                            Box(
                                modifier = Modifier
                                    .size(width = 18.dp, height = 24.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(accentColor.copy(alpha = 0.8f))
                            )
                        }
                    }
                }
                ItemSizePreset.EXTRA_LARGE -> {
                    Box(
                        modifier = Modifier
                            .size(width = 40.dp, height = 26.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(accentColor.copy(alpha = 0.85f))
                    )
                }
            }
        }
    }
}
