package com.example.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.DbLogEntry
import com.example.data.ProfileStats
import com.example.data.TitleType
import com.example.data.UNRATED
import com.example.data.averageNote
import com.example.data.isRated
import com.example.ui.profile.ProfileViewModel
import com.example.ui.components.EmptyState
import com.example.ui.components.SkeletonProfileContent
import com.example.ui.theme.CinemaTertiary
import com.example.ui.theme.StarGold
import com.example.util.DateFormatter
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    onNavigateToLists: (() -> Unit)? = null,
    onNavigateToSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val loadedLogs by viewModel.allLogs.collectAsStateWithLifecycle()
    val loadedWatchlist by viewModel.allWatchlist.collectAsStateWithLifecycle()
    val loadedCustomLists by viewModel.allCustomLists.collectAsStateWithLifecycle()
    val loadedStats by viewModel.profileStats.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.profileRefreshing.collectAsStateWithLifecycle()
    val pullToRefreshState = rememberPullToRefreshState()
    val snackbarHostState = remember { SnackbarHostState() }

    val profileError by viewModel.profileError.collectAsStateWithLifecycle()
    val errorMessage = profileError?.let { stringResource(it) }
    val retryLabel = stringResource(R.string.action_retry)
    LaunchedEffect(errorMessage) {
        if (errorMessage != null) {
            val result = snackbarHostState.showSnackbar(
                message = errorMessage,
                actionLabel = retryLabel,
                duration = SnackbarDuration.Long
            )
            viewModel.clearProfileError()
            if (result == SnackbarResult.ActionPerformed) viewModel.refreshProfile()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Profil & Statistiques",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                },
                actions = {
                    if (onNavigateToSettings != null) {
                        IconButton(onClick = onNavigateToSettings) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = stringResource(R.string.nav_settings),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = modifier
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { viewModel.refreshProfile() },
            state = pullToRefreshState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val logs = loadedLogs
            val watchlist = loadedWatchlist
            val customLists = loadedCustomLists
            val stats = loadedStats
            if (isRefreshing || logs == null || watchlist == null || customLists == null || stats == null) {
                SkeletonProfileContent(modifier = Modifier.testTag("profile_loading"))
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Shortcut Card to "Mes Listes Thématiques"
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = onNavigateToLists != null) { onNavigateToLists?.invoke() },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.List,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = "Mes Listes Thématiques",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${customLists.size} liste(s) personnalisée(s)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = "Voir mes listes",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (logs.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            EmptyState(
                                message = "Aucun visionnage journalisé pour le moment.\nVos graphiques et statistiques apparaîtront dès que vous aurez enregistré votre premier log !"
                            )
                        }
                    } else {
                        // Key Stats Rows
                        StatsOverviewPanel(logs = logs, watchlistCount = watchlist.size)

                        // Nouvelles statistiques issue #29
                        StreakCard(stats = stats)
                        MonthlyScoreCard(stats = stats)
                        if (stats.titlesWithMetadata < stats.distinctTitles) {
                            Text(
                                text = stringResource(
                                    R.string.profile_metadata_coverage,
                                    stats.titlesWithMetadata,
                                    stats.distinctTitles
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("profile_metadata_coverage")
                            )
                        }
                        TopGenresCard(stats = stats)
                        TopDirectorsOrStudiosCard(stats = stats)
                        CommunityDeltaCard(stats = stats)
                        TotalRuntimeCard(stats = stats)
                        MostProductiveYearCard(stats = stats)

                        // 1. Segmented Bar: Proportion of FILM / SERIE / ANIME
                        TypeDistributionCard(logs = logs)

                        // 2. Activity Chart: Month by Month
                        MonthlyActivityCard(stats = stats)

                        // 3. Score Distribution Histogram
                        ScoreDistributionCard(logs = logs)
                    }
                }
            }
        }
    }
}

@Composable
fun StatsOverviewPanel(
    logs: List<DbLogEntry>,
    watchlistCount: Int,
    modifier: Modifier = Modifier
) {
    // Titles, not viewings: rewatches have their own counter (#165).
    val totalCount = remember(logs) { logs.distinctBy { it.titleId }.size }
    val averageScore = remember(logs) { logs.averageNote() }
    val rewatchedCount = logs.count { it.revisionnage }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "$totalCount",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary
                )
                Text(text = "Titres vus", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (averageScore > UNRATED) String.format("%.2f", averageScore) else "–",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = StarGold
                )
                Text(text = "Note moyenne", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "$rewatchedCount",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = CinemaTertiary
                )
                Text(text = "Revisionnages", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun TypeDistributionCard(
    logs: List<DbLogEntry>,
    modifier: Modifier = Modifier
) {
    // Same unit as "Titres vus" above (#165).
    val titles = remember(logs) { logs.distinctBy { it.titleId } }
    val total = titles.size.toFloat()
    val films = titles.count { it.titleType == TitleType.FILM.name }.toFloat()
    val series = titles.count { it.titleType == TitleType.SERIE.name }.toFloat()
    val animes = titles.count { it.titleType == TitleType.ANIME.name }.toFloat()

    val filmPercent = if (total > 0) films / total else 0f
    val seriesPercent = if (total > 0) series / total else 0f
    val animePercent = if (total > 0) animes / total else 0f

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Répartition par Catégorie",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(16.dp))

            // Segmented progress bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp)
                    .clip(RoundedCornerShape(8.dp))
            ) {
                if (films > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .weight(if (filmPercent > 0) filmPercent else 0.0001f)
                            .background(CinemaTertiary)
                    )
                }
                if (series > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .weight(if (seriesPercent > 0) seriesPercent else 0.0001f)
                            .background(MaterialTheme.colorScheme.tertiary)
                    )
                }
                if (animes > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .weight(if (animePercent > 0) animePercent else 0.0001f)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Legends
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LegendItem(
                    color = CinemaTertiary,
                    label = "Films",
                    count = films.toInt(),
                    percent = (filmPercent * 100).toInt()
                )
                LegendItem(
                    color = MaterialTheme.colorScheme.tertiary,
                    label = "Séries",
                    count = series.toInt(),
                    percent = (seriesPercent * 100).toInt()
                )
                LegendItem(
                    color = MaterialTheme.colorScheme.primary,
                    label = "Animes",
                    count = animes.toInt(),
                    percent = (animePercent * 100).toInt()
                )
            }
        }
    }
}

@Composable
fun LegendItem(
    color: Color,
    label: String,
    count: Int,
    percent: Int
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Column {
            Text(text = label, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
            Text(text = "$count ($percent%)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
        }
    }
}

@Composable
fun MonthlyActivityCard(
    stats: ProfileStats,
    modifier: Modifier = Modifier
) {
    // Bucketed by (year, month) in ProfileStats, off the main thread (#164).
    val months = remember(stats.monthlySeries) { stats.monthlySeries.takeLast(6) }
    if (months.isEmpty()) return
    val maxCount = remember(months) { months.maxOf { it.count } }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Activité des 6 derniers mois",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(24.dp))

            // Bars row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                months.forEach { point ->
                    val count = point.count
                    val barHeightFraction = if (maxCount > 0) count.toFloat() / maxCount.toFloat() else 0f
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag("activity_month_${point.year}_${point.month}")
                    ) {
                        Text(
                            text = if (count > 0) "$count" else "",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 10.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        // The bar area takes the room left by the labels; the bar itself is sized
                        // before it is painted, so its height follows the count (#164).
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .width(16.dp),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight(barHeightFraction)
                                    .testTag("activity_bar")
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                MaterialTheme.colorScheme.primary,
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                                            )
                                        )
                                    )
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = DateFormatter.formatMonthAbbreviation(point.timestamp)
                                .replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 11.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ScoreDistributionCard(
    logs: List<DbLogEntry>,
    modifier: Modifier = Modifier
) {
    // Collect count for each half-star from 0.5 to 5.0 (10 steps)
    val scoreMap = remember(logs) {
        val steps = listOf(0.5f, 1.0f, 1.5f, 2.0f, 2.5f, 3.0f, 3.5f, 4.0f, 4.5f, 5.0f)
        val counts = steps.associateWith { 0 }.toMutableMap()
        logs.filter { it.isRated }.forEach { log ->
            val nearestStep = steps.minByOrNull { Math.abs(it - log.note) } ?: 3.0f
            counts[nearestStep] = (counts[nearestStep] ?: 0) + 1
        }
        counts.toSortedMap()
    }

    val maxScoreCount = remember(scoreMap) { scoreMap.values.maxOrNull() ?: 1 }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Distribution de vos notes",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(24.dp))

            // Horizontal distribution bars
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                scoreMap.forEach { (score, count) ->
                    val fraction = if (maxScoreCount > 0) count.toFloat() / maxScoreCount.toFloat() else 0f
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = String.format("%.1f ★", score),
                            style = MaterialTheme.typography.bodySmall,
                            color = StarGold,
                            modifier = Modifier.width(45.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            if (count > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(fraction)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(StarGold)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "$count",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.width(20.dp)
                        )
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------
// Composables statistiques issue #29
// -------------------------------------------------------

@Composable
fun StreakCard(stats: ProfileStats, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${stats.currentStreak}j",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary
                )
                Text(text = "Streak en cours", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${stats.maxStreak}j",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = StarGold
                )
                Text(text = "Record de streak", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun MonthlyScoreCard(stats: ProfileStats, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Note moyenne (12 mois)",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                stats.monthlySeries.forEach { point ->
                    val score = point.averageScore
                    // 12 "MM/YY" labels did not fit side by side: the month initial does (#164).
                    val label = DateFormatter.formatMonthAbbreviation(point.timestamp).take(1).uppercase()
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (score > 0) String.format("%.1f", score) else "–",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            color = StarGold,
                            fontSize = 9.sp
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 10.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TopGenresCard(stats: ProfileStats, modifier: Modifier = Modifier) {
    if (stats.topGenres.isEmpty()) return
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Top genres",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(12.dp))
            stats.topGenres.forEach { (genre, count) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = genre,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "$count",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
fun TopDirectorsOrStudiosCard(stats: ProfileStats, modifier: Modifier = Modifier) {
    if (stats.topDirectorsOrStudios.isEmpty()) return
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.profile_top_directors),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(12.dp))
            stats.topDirectorsOrStudios.forEach { (name, count) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "$count",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
fun CommunityDeltaCard(stats: ProfileStats, modifier: Modifier = Modifier) {
    val delta = stats.communityScoreDelta ?: return
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Écart note perso vs. communauté",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = String.format("%+.2f", delta),
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = if (delta >= 0) StarGold else MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Text(
                text = if (delta >= 0) "Tu notes plus généreusement" else "Tu es plus sévère que la communauté",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
fun TotalRuntimeCard(stats: ProfileStats, modifier: Modifier = Modifier) {
    if (stats.totalRuntimeMinutes <= 0) return
    val days = stats.totalRuntimeMinutes / (24 * 60)
    val hours = (stats.totalRuntimeMinutes % (24 * 60)) / 60
    val mins = stats.totalRuntimeMinutes % 60
    val label = buildString {
        if (days > 0) append("${days}j ")
        if (hours > 0) append("${hours}h ")
        if (mins > 0 && days == 0) append("${mins}min")
    }.trim()
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Temps total estimé",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
fun MostProductiveYearCard(stats: ProfileStats, modifier: Modifier = Modifier) {
    val year = stats.mostProductiveYear ?: return
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Année la plus productive",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = year.first,
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = CinemaTertiary,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Text(
                text = "${year.second} visionnage${if (year.second > 1) "s" else ""}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}
