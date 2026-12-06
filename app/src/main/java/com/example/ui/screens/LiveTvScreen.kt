package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.model.ChannelEntity
import com.example.data.model.ChannelWithNowPlaying
import com.example.data.model.VideoQuality
import com.example.ui.components.qualityBadgeColor
import com.example.ui.components.qualityShortLabel
import com.example.ui.components.tvFocusable
import com.example.ui.theme.LiveCrimson
import com.example.ui.viewmodel.FilterState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LiveTvScreen(
    channels: List<ChannelWithNowPlaying>,
    activeChannel: ChannelWithNowPlaying?,
    filters: FilterState,
    categories: List<String>,
    languages: List<String>,
    isFavoritesScreen: Boolean,
    isTvLayout: Boolean,
    onTuneChannel: (ChannelWithNowPlaying, Boolean) -> Unit,
    onToggleFavorite: (ChannelEntity) -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectQuality: (VideoQuality) -> Unit,
    onSelectCategory: (String) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onClearFilters: () -> Unit,
    onOpenAddManifest: () -> Unit,
    playerSlot: @Composable (Modifier) -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useSplitPane = isTvLayout || maxWidth >= 600.dp || maxWidth > maxHeight

        if (useSplitPane) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Left Pane: Live Broadcast Monitor + Current Program Metadata
                Column(
                    modifier = Modifier
                        .weight(1.25f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    playerSlot(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(18.dp))
                    )
                    ActiveBroadcastDetailCard(
                        activeChannel = activeChannel,
                        onOpenAddManifest = onOpenAddManifest
                    )
                }

                // Right Pane: Filter Bar + Scrollable Channel Zap List
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!isFavoritesScreen) {
                        ChannelFilterControls(
                            filters = filters,
                            categories = categories,
                            languages = languages,
                            onSearchChange = onSearchChange,
                            onSelectQuality = onSelectQuality,
                            onSelectCategory = onSelectCategory,
                            onSelectLanguage = onSelectLanguage,
                            onClearFilters = onClearFilters
                        )
                    }
                    ChannelListContent(
                        channels = channels,
                        activeChannelId = activeChannel?.channel?.id,
                        isFavoritesScreen = isFavoritesScreen,
                        onTuneChannel = onTuneChannel,
                        onToggleFavorite = onToggleFavorite,
                        onClearFilters = onClearFilters,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        } else {
            // Compact Portrait Phone Layout
            Column(modifier = Modifier.fillMaxSize()) {
                playerSlot(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isFavoritesScreen) {
                        ChannelFilterControls(
                            filters = filters,
                            categories = categories,
                            languages = languages,
                            onSearchChange = onSearchChange,
                            onSelectQuality = onSelectQuality,
                            onSelectCategory = onSelectCategory,
                            onSelectLanguage = onSelectLanguage,
                            onClearFilters = onClearFilters
                        )
                    }
                    ChannelListContent(
                        channels = channels,
                        activeChannelId = activeChannel?.channel?.id,
                        isFavoritesScreen = isFavoritesScreen,
                        onTuneChannel = onTuneChannel,
                        onToggleFavorite = onToggleFavorite,
                        onClearFilters = onClearFilters,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveBroadcastDetailCard(
    activeChannel: ChannelWithNowPlaying?,
    onOpenAddManifest: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (activeChannel == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Ready to Watch Live TV", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Select any channel on the right or import your Stremio Live TV manifest link.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Button(onClick = onOpenAddManifest) {
                    Icon(Icons.Rounded.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add Manifest")
                }
            }
        } else {
            val ch = activeChannel.channel
            val current = activeChannel.currentProgram
            val next = activeChannel.nextProgram
            val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = LiveCrimson,
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = "ON AIR",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onError,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = "CH ${ch.channelNumber} • ${ch.name}",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "${qualityShortLabel(ch.quality)} • ${ch.language}",
                        style = MaterialTheme.typography.labelMedium,
                        color = qualityBadgeColor(ch.quality)
                    )
                }

                if (current != null) {
                    Text(
                        text = "${current.title} (${timeFmt.format(Date(current.startTimeMs))} – ${timeFmt.format(Date(current.endTimeMs))})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = current.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (next != null) {
                    Text(
                        text = "Up Next at ${timeFmt.format(Date(next.startTimeMs))}: ${next.title}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun ChannelFilterControls(
    filters: FilterState,
    categories: List<String>,
    languages: List<String>,
    onSearchChange: (String) -> Unit,
    onSelectQuality: (VideoQuality) -> Unit,
    onSelectCategory: (String) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onClearFilters: () -> Unit
) {
    var languageMenuExpanded by remember { mutableStateOf(false) }
    val hasActiveFilter = filters.searchQuery.isNotBlank() ||
        filters.selectedQuality != VideoQuality.ALL ||
        filters.selectedCategory != "All" ||
        filters.selectedLanguage != "All"

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = filters.searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Search channels, #, or shows…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (filters.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear Search", modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("channel_search_input")
            )

            Box {
                FilterChip(
                    selected = filters.selectedLanguage != "All",
                    onClick = { languageMenuExpanded = true },
                    leadingIcon = { Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(if (filters.selectedLanguage == "All") "Lang" else filters.selectedLanguage) },
                    modifier = Modifier
                        .tvFocusable(shape = RoundedCornerShape(10.dp))
                        .testTag("language_filter_button")
                )
                DropdownMenu(
                    expanded = languageMenuExpanded,
                    onDismissRequest = { languageMenuExpanded = false }
                ) {
                    languages.forEach { lang ->
                        DropdownMenuItem(
                            text = { Text(lang) },
                            onClick = {
                                onSelectLanguage(lang)
                                languageMenuExpanded = false
                            }
                        )
                    }
                }
            }
        }

        // Quality + Category filter chips row
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(VideoQuality.entries) { quality ->
                FilterChip(
                    selected = filters.selectedQuality == quality,
                    onClick = { onSelectQuality(quality) },
                    label = { Text(quality.label) },
                    modifier = Modifier
                        .tvFocusable(shape = RoundedCornerShape(10.dp))
                        .testTag("quality_chip_${quality.name.lowercase()}")
                )
            }
            items(categories.filter { it != "All" }) { category ->
                FilterChip(
                    selected = filters.selectedCategory == category,
                    onClick = {
                        onSelectCategory(if (filters.selectedCategory == category) "All" else category)
                    },
                    leadingIcon = {
                        Icon(Icons.Rounded.FilterList, contentDescription = null, modifier = Modifier.size(14.dp))
                    },
                    label = { Text(category) },
                    modifier = Modifier
                        .tvFocusable(shape = RoundedCornerShape(10.dp))
                        .testTag("category_chip_${category.lowercase()}")
                )
            }
            if (hasActiveFilter) {
                item {
                    TextButton(onClick = onClearFilters) {
                        Text("Reset")
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelListContent(
    channels: List<ChannelWithNowPlaying>,
    activeChannelId: String?,
    isFavoritesScreen: Boolean,
    onTuneChannel: (ChannelWithNowPlaying, Boolean) -> Unit,
    onToggleFavorite: (ChannelEntity) -> Unit,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (channels.isEmpty()) {
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(24.dp)
            ) {
                Icon(
                    imageVector = if (isFavoritesScreen) Icons.Rounded.StarOutline else Icons.Rounded.LiveTv,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(44.dp)
                )
                Text(
                    text = if (isFavoritesScreen) "No favorite channels yet" else "No matching channels",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = if (isFavoritesScreen) {
                        "Star any channel in Live TV or the EPG Guide to pin it here for instant zapping."
                    } else {
                        "Try clearing your HD/SD, category, or language filters."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!isFavoritesScreen) {
                    TextButton(onClick = onClearFilters) {
                        Text("Clear Filters")
                    }
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        items(channels, key = { it.channel.id }) { item ->
            ChannelCardRow(
                item = item,
                isPlaying = item.channel.id == activeChannelId,
                onClick = { onTuneChannel(item, false) },
                onToggleFavorite = { onToggleFavorite(item.channel) }
            )
        }
    }
}

@Composable
private fun ChannelCardRow(
    item: ChannelWithNowPlaying,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val ch = item.channel
    val prog = item.currentProgram
    val now = System.currentTimeMillis()
    val progress = if (prog != null && prog.endTimeMs > prog.startTimeMs) {
        ((now - prog.startTimeMs).toFloat() / (prog.endTimeMs - prog.startTimeMs).toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        color = if (isPlaying) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.52f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = if (isPlaying) 1.5.dp else 1.dp,
            color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .tvFocusable()
            .clickable { onClick() }
            .testTag("channel_card_${ch.channelNumber}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Channel Logo / Number Emblem
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (!ch.logoUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = ch.logoUrl,
                        contentDescription = ch.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(4.dp)
                    )
                } else {
                    Text(
                        text = ch.channelNumber.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${ch.channelNumber}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = ch.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        color = qualityBadgeColor(ch.quality).copy(alpha = 0.16f),
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = qualityShortLabel(ch.quality),
                            style = MaterialTheme.typography.labelSmall,
                            color = qualityBadgeColor(ch.quality),
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }

                Text(
                    text = prog?.title ?: ch.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${ch.category} • ${ch.language}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (prog != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            }

            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier
                    .tvFocusable(shape = RoundedCornerShape(24.dp))
                    .testTag("favorite_channel_${ch.channelNumber}")
            ) {
                Icon(
                    imageVector = if (ch.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    contentDescription = if (ch.isFavorite) "Remove favorite" else "Add favorite",
                    tint = if (ch.isFavorite) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
