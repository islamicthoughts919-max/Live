package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.ChannelEntity
import com.example.data.model.ChannelWithNowPlaying
import com.example.data.model.EpgProgramEntity
import com.example.data.model.VideoQuality
import com.example.ui.components.qualityBadgeColor
import com.example.ui.components.qualityShortLabel
import com.example.ui.components.tvFocusable
import com.example.ui.theme.LiveCrimson
import com.example.ui.viewmodel.FilterState
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpgGuideScreen(
    channels: List<ChannelWithNowPlaying>,
    activeChannelId: String?,
    filters: FilterState,
    categories: List<String>,
    languages: List<String>,
    isRefreshingEpg: Boolean,
    onTuneChannel: (ChannelWithNowPlaying, Boolean) -> Unit,
    onToggleFavorite: (ChannelEntity) -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectQuality: (VideoQuality) -> Unit,
    onSelectCategory: (String) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onClearFilters: () -> Unit,
    onRefreshEpg: () -> Unit
) {
    var currentTimeMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000L)
            currentTimeMs = System.currentTimeMillis()
        }
    }

    val timelineStartMs = remember(currentTimeMs / TimeUnit.MINUTES.toMillis(30)) {
        val cal = Calendar.getInstance().apply { timeInMillis = currentTimeMs }
        cal.set(Calendar.MINUTE, if (cal.get(Calendar.MINUTE) < 30) 0 else 30)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.timeInMillis - TimeUnit.HOURS.toMillis(1)
    }
    val totalHours = 12
    val dpPerMinute = 3.6.dp
    val totalTimelineWidth = dpPerMinute * (totalHours * 60)

    val horizontalScrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    val nowMinutesFromStart = ((currentTimeMs - timelineStartMs).toFloat() / 60_000f)
        .coerceIn(0f, (totalHours * 60).toFloat())
    val nowNeedleOffsetDp = dpPerMinute * nowMinutesFromStart

    var inspectedPair by remember { mutableStateOf<Pair<ChannelWithNowPlaying, EpgProgramEntity>?>(null) }

    // Scroll initially so the "Now" live needle sits cleanly near the left edge
    LaunchedEffect(Unit) {
        val px = with(density) { (nowNeedleOffsetDp - 36.dp).coerceAtLeast(0.dp).toPx().toInt() }
        horizontalScrollState.scrollTo(px)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val channelColWidth: Dp = if (maxWidth >= 700.dp) 156.dp else 116.dp
        val rowHeight = 68.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top EPG Toolbar + Filter Strip
            Column(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Broadcast EPG Guide", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "${channels.size} channels • Tap program for details or channel to watch live",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                coroutineScope.launch {
                                    val px = with(density) { (nowNeedleOffsetDp - 36.dp).coerceAtLeast(0.dp).toPx().toInt() }
                                    horizontalScrollState.animateScrollTo(px)
                                }
                            },
                            modifier = Modifier
                                .tvFocusable(shape = RoundedCornerShape(12.dp))
                                .testTag("epg_jump_now_button")
                        ) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Now")
                        }
                        IconButton(
                            onClick = onRefreshEpg,
                            enabled = !isRefreshingEpg,
                            modifier = Modifier
                                .tvFocusable(shape = RoundedCornerShape(24.dp))
                                .testTag("epg_refresh_button")
                        ) {
                            if (isRefreshingEpg) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh EPG")
                            }
                        }
                    }
                }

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

            // Synchronized 2D EPG Header (Time Ruler)
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .width(channelColWidth)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = "CHANNELS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .horizontalScroll(horizontalScrollState)
                    ) {
                        Row(modifier = Modifier.width(totalTimelineWidth)) {
                            for (slot in 0 until totalHours * 2) {
                                val slotTime = timelineStartMs + TimeUnit.MINUTES.toMillis(slot * 30L)
                                Box(
                                    modifier = Modifier
                                        .width(dpPerMinute * 30)
                                        .fillMaxHeight()
                                        .padding(start = 8.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Text(
                                        text = timeFormatter.format(Date(slotTime)),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        // Live "NOW" pill on the time ruler
                        Box(
                            modifier = Modifier
                                .offset(x = nowNeedleOffsetDp - 2.dp)
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(LiveCrimson)
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Synchronized Channel Rows + Program Grid
            if (channels.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No channels match the active EPG filters.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("epg_grid_list")
                ) {
                    items(channels, key = { it.channel.id }) { item ->
                        val ch = item.channel
                        val isActive = ch.id == activeChannelId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeight)
                        ) {
                            // Sticky Channel Cell
                            Surface(
                                color = if (isActive) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                modifier = Modifier
                                    .width(channelColWidth)
                                    .fillMaxHeight()
                                    .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                                    .tvFocusable(shape = RoundedCornerShape(4.dp))
                                    .clickable { onTuneChannel(item, true) }
                                    .testTag("epg_channel_${ch.channelNumber}")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "${ch.channelNumber}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = qualityShortLabel(ch.quality),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = qualityBadgeColor(ch.quality)
                                        )
                                        if (ch.isFavorite) {
                                            Icon(
                                                Icons.Rounded.Star,
                                                contentDescription = "Favorite",
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = ch.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            // Synchronized Horizontal Timeline Programs Track
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .horizontalScroll(horizontalScrollState)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(totalTimelineWidth)
                                        .fillMaxHeight()
                                ) {
                                    val timelineEndMs = timelineStartMs + TimeUnit.HOURS.toMillis(totalHours.toLong())
                                    item.upcomingPrograms.forEach { program ->
                                        if (program.endTimeMs <= timelineStartMs || program.startTimeMs >= timelineEndMs) {
                                            return@forEach
                                        }
                                        val clampedStart = maxOf(program.startTimeMs, timelineStartMs)
                                        val clampedEnd = minOf(program.endTimeMs, timelineEndMs)
                                        val offsetMin = (clampedStart - timelineStartMs).toFloat() / 60_000f
                                        val durationMin = ((clampedEnd - clampedStart).toFloat() / 60_000f).coerceAtLeast(15f)
                                        val isNow = currentTimeMs in program.startTimeMs..program.endTimeMs

                                        val progProgress = if (isNow) {
                                            ((currentTimeMs - program.startTimeMs).toFloat() /
                                                (program.endTimeMs - program.startTimeMs).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                                        } else 0f

                                        Surface(
                                            color = if (isNow) {
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(
                                                width = if (isNow) 1.2.dp else 0.6.dp,
                                                color = if (isNow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                            ),
                                            modifier = Modifier
                                                .offset(x = dpPerMinute * offsetMin)
                                                .width((dpPerMinute * durationMin) - 3.dp)
                                                .fillMaxHeight()
                                                .padding(vertical = 3.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .tvFocusable(shape = RoundedCornerShape(8.dp), focusedScale = 1.02f)
                                                .clickable { inspectedPair = item to program }
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                                verticalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = program.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    color = if (isNow) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
                                                )
                                                Text(
                                                    text = "${timeFormatter.format(Date(program.startTimeMs))}–${timeFormatter.format(Date(program.endTimeMs))}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1
                                                )
                                                if (isNow) {
                                                    LinearProgressIndicator(
                                                        progress = { progProgress },
                                                        color = MaterialTheme.colorScheme.primary,
                                                        trackColor = MaterialTheme.colorScheme.surface,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(2.5.dp)
                                                            .clip(RoundedCornerShape(2.dp))
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Vertical Glowing Current-Time Live Needle
                                    Box(
                                        modifier = Modifier
                                            .offset(x = nowNeedleOffsetDp - 1.dp)
                                            .width(2.dp)
                                            .fillMaxHeight()
                                            .background(LiveCrimson.copy(alpha = 0.85f))
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Program Inspector Bottom Sheet
    inspectedPair?.let { (channelItem, program) ->
        ModalBottomSheet(
            onDismissRequest = { inspectedPair = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CH ${channelItem.channel.channelNumber} • ${channelItem.channel.name}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = program.title,
                            style = MaterialTheme.typography.headlineSmall
                        )
                    }
                    IconButton(onClick = { onToggleFavorite(channelItem.channel) }) {
                        Icon(
                            imageVector = if (channelItem.channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = "Favorite Channel",
                            tint = if (channelItem.channel.isFavorite) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = "${timeFormatter.format(Date(program.startTimeMs))} – ${timeFormatter.format(Date(program.endTimeMs))} • ${program.category} • ${channelItem.channel.language} • ${qualityShortLabel(channelItem.channel.quality)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = program.description.ifBlank { channelItem.channel.description },
                    style = MaterialTheme.typography.bodyMedium
                )
                Button(
                    onClick = {
                        inspectedPair = null
                        onTuneChannel(channelItem, true)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("epg_watch_channel_button")
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Watch ${channelItem.channel.name} Live")
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}
