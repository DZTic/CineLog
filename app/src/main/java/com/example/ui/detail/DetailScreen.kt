package com.example.ui.detail

import com.example.R
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.CineTitle
import com.example.data.DbLogEntry
import com.example.data.SeasonStatus
import com.example.data.TitleType
import com.example.ui.detail.DetailViewModel
import com.example.ui.components.SwipeToDismissContainer
import com.example.ui.components.HalfStarRatingBar
import com.example.ui.components.LocalShowCommunityRatings
import com.example.ui.components.TypeBadge
import com.example.ui.components.WatchedBadge
import com.example.ui.theme.StarGold
import com.example.util.DateFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    titleId: String,
    viewModel: DetailViewModel,
    onBackClick: () -> Unit,
    onLogClick: (CineTitle) -> Unit,
    onTitleClick: (String) -> Unit = {},
    onSagaClick: (Int) -> Unit = {},
    onEditLogClick: (CineTitle, DbLogEntry) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val currentTitle by viewModel.currentTitle.collectAsStateWithLifecycle()
    val logs by viewModel.currentTitleLogs.collectAsStateWithLifecycle()
    val loading by viewModel.detailLoading.collectAsStateWithLifecycle()
    val error by viewModel.detailError.collectAsStateWithLifecycle()
    val customLists by viewModel.allCustomLists.collectAsStateWithLifecycle()

    val watchlist by viewModel.allWatchlist.collectAsStateWithLifecycle()
    val collectionTitles by viewModel.collectionTitles.collectAsStateWithLifecycle()
    val seasonProgress by viewModel.currentSeasonProgress.collectAsStateWithLifecycle()
    val isInWatchlist = remember(watchlist, titleId) {
        watchlist.any { it.titleId == titleId }
    }

    var showListDialog by remember { mutableStateOf(false) }
    var logToDelete by remember { mutableStateOf<DbLogEntry?>(null) }

    LaunchedEffect(titleId) {
        viewModel.loadTitleDetail(titleId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Fiche Détail") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        modifier = modifier
    ) { innerPadding ->
        if (loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else if (error != null) {
            val errorRes = error ?: R.string.error_generic
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(errorRes),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = { viewModel.loadTitleDetail(titleId) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text(stringResource(R.string.action_retry), color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
        } else {
            val title = currentTitle
            if (title != null) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(bottom = 32.dp)
                ) {
                    // Header Poster + Basic info
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                        ) {
                            // Poster image
                            Box(
                                modifier = Modifier
                                    .width(120.dp)
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                if (title.posterUrl != null) {
                                    val formattedUrl = androidx.compose.runtime.remember(title.posterUrl) { com.example.util.formatPosterUrl(title.posterUrl, com.example.util.PosterSize.DETAIL) }
                                    val posterFallback = com.example.util.ImagePlaceholders.movie()
                                    AsyncImage(
                                        model = formattedUrl,
                                        contentDescription = title.title,
                                        placeholder = posterFallback,
                                        error = posterFallback,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Default.Movie,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(36.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.width(16.dp))

                            // Metadata
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TypeBadge(type = title.type)
                                    if (logs.isNotEmpty()) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        WatchedBadge()
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = title.title,
                                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Année : ${title.year}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!title.studioOrDirector.isNullOrBlank()) {
                                    Text(
                                        text = stringResource(
                                            when (title.type) {
                                                TitleType.ANIME -> R.string.detail_studio
                                                TitleType.SERIE -> R.string.detail_creator
                                                TitleType.FILM -> R.string.detail_director
                                            },
                                            title.studioOrDirector
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (title.cast.isNotEmpty()) {
                                    Text(
                                        text = stringResource(R.string.detail_cast, title.cast.joinToString()),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (LocalShowCommunityRatings.current && title.voteAverage > 0) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.Star,
                                            contentDescription = "Note moyenne",
                                            tint = StarGold,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "${String.format("%.1f", title.voteAverage)} / 5",
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                        Text(
                                            text = " (Communauté)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Genre Chips
                    if (title.genres.isNotEmpty()) {
                        item {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                title.genres.forEach { genre ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = genre,
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                            color = OnSurfaceColor(genre)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }

                    // Primary Action Buttons
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        ) {
                            Button(
                                onClick = { onLogClick(title) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("action_log_title"),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Journaliser ce visionnage", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Row(modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = {
                                        viewModel.toggleWatchlist(
                                            titleId = title.id,
                                            type = title.type,
                                            name = title.title,
                                            posterUrl = title.posterUrl,
                                            collectionId = title.collectionId,
                                            collectionName = title.collectionName,
                                            collectionPosterUrl = title.collectionPosterUrl,
                                            year = title.year,
                                            genres = title.genres,
                                            voteAverage = title.voteAverage
                                        )
                                        val msg = if (isInWatchlist) "Retiré de la Watchlist" else "Ajouté à la Watchlist"
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("action_watchlist"),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = if (isInWatchlist) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                ) {
                                    Icon(
                                        imageVector = if (isInWatchlist) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                        contentDescription = null
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isInWatchlist) "Dans la Watchlist" else "Watchlist")
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                OutlinedButton(
                                    onClick = { showListDialog = true },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Ajouter à une liste")
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    // Synopsis Section
                    if (title.synopsis.isNotBlank()) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                            ) {
                                Text(
                                    text = "Synopsis",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                var synopsisExpanded by rememberSaveable { mutableStateOf(false) }
                                var synopsisOverflows by remember { mutableStateOf(false) }
                                Column(modifier = Modifier.animateContentSize()) {
                                    Text(
                                        text = title.synopsis,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        lineHeight = 20.sp,
                                        maxLines = if (synopsisExpanded) Int.MAX_VALUE else 4,
                                        overflow = TextOverflow.Ellipsis,
                                        onTextLayout = { result ->
                                            if (!synopsisExpanded) synopsisOverflows = result.hasVisualOverflow
                                        }
                                    )
                                    if (synopsisOverflows || synopsisExpanded) {
                                        Text(
                                            text = if (synopsisExpanded) "Réduire" else "Lire la suite",
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = FontWeight.Bold,
                                                textDecoration = TextDecoration.Underline
                                            ),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .padding(top = 4.dp)
                                                .clickable { synopsisExpanded = !synopsisExpanded }
                                                .testTag("synopsis_toggle")
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(24.dp))
                        }
                    }

                    // Saga Section — only for movies belonging to a TMDB collection
                    if (title.collectionId != null && collectionTitles.isNotEmpty()) {
                        item {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { onSagaClick(title.collectionId!!) }
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "Saga",
                                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onBackground
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
                                                contentDescription = "Voir toute la saga",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                        if (!title.collectionName.isNullOrBlank()) {
                                            Text(
                                                text = title.collectionName,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    TextButton(
                                        onClick = {
                                            viewModel.addAllToWatchlist(collectionTitles)
                                            Toast.makeText(
                                                context,
                                                "Saga ajoutée à la Watchlist",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Tout ajouter", fontSize = 13.sp)
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(collectionTitles, key = { it.id }) { sagaTitle ->
                                        Column(
                                            modifier = Modifier
                                                .width(100.dp)
                                                .clickable { onTitleClick(sagaTitle.id) },
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(2f / 3f)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                            ) {
                                                if (sagaTitle.posterUrl != null) {
                                                    val formattedUrl = androidx.compose.runtime.remember(sagaTitle.posterUrl) { com.example.util.formatPosterUrl(sagaTitle.posterUrl, com.example.util.PosterSize.CARD) }
                                                    val posterFallback = com.example.util.ImagePlaceholders.movie()
                                                    AsyncImage(
                                                        model = formattedUrl,
                                                        contentDescription = sagaTitle.title,
                                                        placeholder = posterFallback,
                                                        error = posterFallback,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = sagaTitle.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onBackground,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center
                                            )
                                            Text(
                                                text = sagaTitle.year,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(24.dp))
                        }
                    }

                    // Seasons / Episodes block
                    if (title.seasons.isNotEmpty()) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                            ) {
                                Text(
                                    text = "Saisons & Épisodes",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                title.seasons.forEach { season ->
                                    val status = seasonProgress[season.seasonNumber] ?: SeasonStatus.NOT_WATCHED
                                    val accentColor = when (status) {
                                        SeasonStatus.WATCHED -> Color(0xFF4CAF50)
                                        SeasonStatus.WATCHING -> Color(0xFFFFA726)
                                        SeasonStatus.NOT_WATCHED -> MaterialTheme.colorScheme.surfaceVariant
                                    }
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                        border = if (status != SeasonStatus.NOT_WATCHED) {
                                            BorderStroke(1.dp, accentColor.copy(alpha = 0.6f))
                                        } else {
                                            null
                                        }
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = season.name,
                                                    modifier = Modifier.weight(1f),
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = "${season.episodeCount} épisodes",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                SeasonStatus.values().forEach { option ->
                                                    val selected = option == status
                                                    val optionColor = when (option) {
                                                        SeasonStatus.WATCHED -> Color(0xFF4CAF50)
                                                        SeasonStatus.WATCHING -> Color(0xFFFFA726)
                                                        SeasonStatus.NOT_WATCHED -> MaterialTheme.colorScheme.onSurfaceVariant
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .background(
                                                                if (selected) optionColor.copy(alpha = 0.18f)
                                                                else Color.Transparent
                                                            )
                                                            .border(
                                                                width = 1.dp,
                                                                color = if (selected) optionColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                                                shape = RoundedCornerShape(12.dp)
                                                            )
                                                            .clickable {
                                                                viewModel.setSeasonStatus(
                                                                    title.id,
                                                                    season.seasonNumber,
                                                                    option
                                                                )
                                                            }
                                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                                    ) {
                                                        Text(
                                                            text = stringResource(option.displayNameRes),
                                                            style = MaterialTheme.typography.bodySmall.copy(
                                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                                            ),
                                                            color = if (selected) optionColor else MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(24.dp))
                        }
                    }

                    // User Review Logs History
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        ) {
                            Text(
                                text = "Vos visionnages (${logs.size})",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }

                    if (logs.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Vous n'avez pas encore journalisé ce titre. Cliquez sur le bouton ci-dessus pour ajouter votre premier visionnage !",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    } else {
                        items(logs, key = { it.id }) { log ->
                            SwipeToDismissContainer(
                                onDelete = { logToDelete = log },
                                onSecondaryAction = { onEditLogClick(title, log) },
                                secondaryIcon = Icons.Default.Edit,
                                cornerRadius = 12.dp
                            ) {
                                LogItemRow(
                                    log = log,
                                    onDelete = { logToDelete = log },
                                    onEdit = { onEditLogClick(title, log) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Delete Confirmation Dialog
        if (logToDelete != null) {
            AlertDialog(
                onDismissRequest = { logToDelete = null },
                title = { Text("Supprimer ce visionnage ?") },
                text = { Text("Cette action est irréversible. Voulez-vous vraiment supprimer ce visionnage ?") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            logToDelete?.let { viewModel.deleteLog(it.id) }
                            logToDelete = null
                        }
                    ) {
                        Text("Supprimer", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { logToDelete = null }) {
                        Text("Annuler")
                    }
                }
            )
        }

        // List Selection Dialog
        if (showListDialog) {
            AlertDialog(
                onDismissRequest = { showListDialog = false },
                title = { Text("Ajouter à une liste") },
                text = {
                    if (customLists.isEmpty()) {
                        Text(
                            "Vous n'avez créé aucune liste personnalisée pour l'instant. Allez dans l'onglet 'Mes listes' pour créer votre première liste.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column {
                            customLists.forEach { list ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clickable {
                                            val title = currentTitle
                                            if (title != null) {
                                                viewModel.addTitleToCustomList(list.id, title)
                                                Toast
                                                    .makeText(
                                                        context,
                                                        "Ajouté à la liste '${list.name}' !",
                                                        Toast.LENGTH_SHORT
                                                    )
                                                    .show()
                                                showListDialog = false
                                            }
                                        },
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    Text(
                                        text = list.name,
                                        modifier = Modifier.padding(16.dp),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showListDialog = false }) {
                        Text("Fermer")
                    }
                }
            )
        }
    }
}

@Composable
fun LogItemRow(
    log: DbLogEntry,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val formattedDate = remember(log.dateVue) { DateFormatter.formatFullDate(log.dateVue) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Vu le $formattedDate",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (log.revisionnage) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(10.dp)
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = "Revisionnage",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                // Edit & Delete Buttons
                Row {
                    IconButton(onClick = onEdit) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Modifier le visionnage du $formattedDate",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Supprimer le visionnage du $formattedDate",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                HalfStarRatingBar(rating = log.note, starSize = 16.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${log.note} ★",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = StarGold
                )
            }

            if (log.critique.isNotBlank()) {
                var revealSpoiler by remember(log.id) { mutableStateOf(false) }
                Spacer(modifier = Modifier.height(8.dp))
                if (log.spoiler) {
                    if (revealSpoiler) {
                        Text(
                            text = log.critique,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.error.copy(alpha = 0.1f))
                                .clickable { revealSpoiler = true }
                                .padding(8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "⚠️ Critique contenant des spoilers. Cliquer pour afficher.",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                } else {
                    Text(
                        text = log.critique,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun OnSurfaceColor(genre: String): Color {
    // Pastel accents only read on a dark chip; use deeper shades on a light one (#151).
    val light = MaterialTheme.colorScheme.surfaceVariant.luminance() > 0.5f
    return when (genre.lowercase()) {
        "action" -> if (light) Color(0xFFC62828) else Color(0xFFFF8A80)
        "science-fiction", "sci-fi" -> if (light) Color(0xFF01579B) else Color(0xFF80D8FF)
        "drame" -> if (light) Color(0xFF9A4A00) else Color(0xFFFFD180)
        "animation", "anime" -> if (light) Color(0xFF33691E) else Color(0xFFCCFF90)
        "fantastique" -> if (light) Color(0xFF8E24AA) else Color(0xFFEA80FC)
        else -> MaterialTheme.colorScheme.onSurface
    }
}
