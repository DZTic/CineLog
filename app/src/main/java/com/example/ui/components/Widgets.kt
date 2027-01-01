package com.example.ui.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import java.text.NumberFormat
import kotlin.math.ceil
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.StarHalf
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.util.Locale

import coil.compose.AsyncImage
import com.example.R
import com.example.data.CineTitle
import com.example.data.TitleType
import com.example.data.UNRATED
import com.example.ui.theme.CinemaPrimary
import com.example.ui.theme.CinemaSecondary
import com.example.ui.theme.CinemaTertiary
import com.example.ui.theme.StarGold

/**
 * Badge visuel pour identifier le type de titre.
 */
@Composable
fun TypeBadge(
    type: TitleType,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val (backgroundColor, textColor, label) = when (type) {
        TitleType.FILM -> Triple(CinemaTertiary.copy(alpha = 0.15f), CinemaTertiary, "FILM")
        TitleType.SERIE -> Triple(Color(0xFFBB86FC).copy(alpha = 0.15f), Color(0xFFBB86FC), "SÉRIE")
        TitleType.ANIME -> Triple(CinemaPrimary.copy(alpha = 0.15f), CinemaPrimary, "ANIME")
    }

    val paddingValues = if (compact) {
        Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
    } else {
        Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
    }

    val fontSize = if (compact) 9.sp else 11.sp

    val accessibleTypeLabel = when (type) {
        TitleType.FILM -> "Film"
        TitleType.SERIE -> "Série"
        TitleType.ANIME -> "Anime"
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(backgroundColor)
            .then(paddingValues)
            .semantics(mergeDescendants = true) {
                contentDescription = "Type : $accessibleTypeLabel"
            }
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp
        )
    }
}

/**
 * Badge visuel affiché sur la fiche détail quand le titre a déjà été
 * journalisé au moins une fois, pour le voir en un coup d'œil sans avoir
 * à faire défiler jusqu'à la section "Vos visionnages".
 */
@Composable
fun WatchedBadge(
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val watchedGreen = Color(0xFF4CAF50)
    val paddingValues = if (compact) {
        Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
    } else {
        Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
    }
    val fontSize = if (compact) 9.sp else 11.sp

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(watchedGreen.copy(alpha = 0.15f))
            .then(paddingValues)
            .clearAndSetSemantics {
                contentDescription = "Déjà vu"
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.CheckCircle,
            contentDescription = null,
            tint = watchedGreen,
            modifier = Modifier.size(if (compact) 11.dp else 13.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = "DÉJÀ VU",
            color = watchedGreen,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp
        )
    }
}

private const val MAX_RATING = 5

/** "3,5" or "3.5": the decimal separator of the app's language. */
@Composable
private fun formattedRating(rating: Float): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(rating, locale) {
        NumberFormat.getInstance(locale).apply { maximumFractionDigits = 1 }.format(rating)
    }
}

/** What a screen reader says of a rating. */
@Composable
private fun ratingDescription(rating: Float): String =
    if (rating > UNRATED) stringResource(R.string.rating_out_of_five, formattedRating(rating))
    else stringResource(R.string.log_unrated)

/** Half-star rating at [x] in a bar of [width]: each star is split in two halves. */
internal fun ratingAt(x: Float, width: Float): Float =
    (ceil(x / width * MAX_RATING * 2) / 2f).coerceIn(0.5f, MAX_RATING.toFloat())

/**
 * Composant de notation en demi-étoiles interactif (ou en lecture seule).
 *
 * Interactive, it is one slider for accessibility services: it was ten unlabelled targets of
 * half a star each (#181). It is set by a tap, by dragging, or with the arrow keys.
 */
@Composable
fun HalfStarRatingBar(
    rating: Float,
    onRatingChanged: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier,
    starSize: Dp = 24.dp
) {
    val description = ratingDescription(rating)
    if (onRatingChanged == null) {
        Stars(rating, starSize, modifier.clearAndSetSemantics { contentDescription = description })
        return
    }

    val label = stringResource(R.string.rating_label)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentRating by rememberUpdatedState(rating)
    val currentOnRatingChanged by rememberUpdatedState(onRatingChanged)
    fun setRating(value: Float): Boolean {
        val rounded = ((value * 2).roundToInt() / 2f).coerceIn(UNRATED, MAX_RATING.toFloat())
        if (rounded == currentRating) return false
        currentOnRatingChanged(rounded)
        return true
    }
    fun PointerInputScope.setRatingAt(x: Float) {
        val width = size.width.toFloat()
        setRating(ratingAt(if (isRtl) width - x else x, width))
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics {
                contentDescription = label
                stateDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(rating, 0f..MAX_RATING.toFloat(), steps = MAX_RATING * 2 - 1)
                setProgress { setRating(it) }
            }
            .onKeyEvent { event ->
                val step = when (event.key) {
                    Key.DirectionRight -> if (isRtl) -0.5f else 0.5f
                    Key.DirectionLeft -> if (isRtl) 0.5f else -0.5f
                    else -> return@onKeyEvent false
                }
                // At the end of the scale the key is left to move the focus.
                event.type == KeyEventType.KeyDown && setRating(currentRating + step)
            }
            .focusable()
            .pointerInput(isRtl) { detectTapGestures { setRatingAt(it.x) } }
            .pointerInput(isRtl) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    setRatingAt(change.position.x)
                }
            }
    ) {
        Stars(rating, starSize)
    }
}

@Composable
private fun Stars(rating: Float, starSize: Dp, modifier: Modifier = Modifier) {
    Row(modifier = modifier) {
        for (star in 1..MAX_RATING) {
            Icon(
                imageVector = when {
                    rating >= star -> Icons.Filled.Star
                    rating >= star - 0.5f -> Icons.AutoMirrored.Filled.StarHalf
                    else -> Icons.Filled.StarBorder
                },
                contentDescription = null,
                tint = StarGold,
                modifier = Modifier.size(starSize)
            )
        }
    }
}

/** A viewing's stars and value, or "not rated": five empty stars would read as a 0 (#168). */
@Composable
fun LogRating(
    note: Float,
    modifier: Modifier = Modifier,
    starSize: Dp = 14.dp,
    textStyle: TextStyle = MaterialTheme.typography.bodySmall,
    label: String = "$note ★"
) {
    if (note <= UNRATED) {
        Text(
            text = stringResource(R.string.log_unrated),
            style = textStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier
        )
        return
    }
    // Read once: the stars and the text say the same thing.
    val description = ratingDescription(note)
    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Stars(note, starSize)
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = textStyle.copy(fontWeight = FontWeight.Bold),
            color = StarGold
        )
    }
}

/**
 * Carte de titre pour afficher une affiche de film, série, anime sous forme de grille.
 */
@Composable
fun TitleCard(
    title: CineTitle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isInWatchlist: Boolean = false,
    isWatched: Boolean = false
) {
    val typeLabel = when (title.type) {
        TitleType.FILM -> "Film"
        TitleType.SERIE -> "Série"
        TitleType.ANIME -> "Anime"
    }
    val showRating = LocalShowCommunityRatings.current && title.voteAverage > 0f
    val compositeDescription = remember(title.id, title.title, title.year, title.voteAverage, showRating, isInWatchlist, isWatched) {
        buildString {
            append(title.title)
            append(", ").append(typeLabel)
            if (title.year.isNotBlank()) {
                append(", ").append(title.year)
            }
            if (showRating) {
                append(", note ").append(String.format(Locale.FRENCH, "%.1f", title.voteAverage))
            }
            if (isInWatchlist) {
                append(", déjà dans la watchlist")
            }
            if (isWatched) {
                append(", déjà vu")
            }
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("title_card_${title.id}")
            .clearAndSetSemantics {
                contentDescription = compositeDescription
            }
            .clickable { onClick() },
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.Transparent
        )
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (title.posterUrl != null) {
                    val formattedUrl = androidx.compose.runtime.remember(title.posterUrl) { com.example.util.formatPosterUrl(title.posterUrl, com.example.util.PosterSize.CARD) }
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
                            imageVector = Icons.Default.Movie,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }
                
                // Overlay de type badge
                TypeBadge(
                    type = title.type,
                    compact = true,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                )

                // Badge indiquant que le titre est déjà dans la watchlist,
                // pour éviter de croire qu'on ne l'a pas encore ajouté.
                if (isInWatchlist) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f))
                            .padding(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bookmark,
                            contentDescription = "Dans la watchlist",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }

                // Badge indiquant que le titre a déjà été vu
                if (isWatched) {
                    Box(
                        modifier = Modifier
                            .align(if (isInWatchlist) Alignment.BottomStart else Alignment.TopStart)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f))
                            .padding(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Déjà vu",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = title.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = title.year,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (showRating) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = null,
                        tint = StarGold,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = String.format("%.1f", title.voteAverage),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

/**
 * Carte dédiée à une saga (collection TMDB regroupant plusieurs films),
 * utilisée à la place de TitleCard dans Watchlist, Activité Récente et
 * Recherche quand plusieurs films d'une même franchise sont regroupés.
 * Contrairement à TitleCard : badge "SAGA" (pas le type du dernier film
 * consulté), affiche l'affiche officielle de la saga elle-même (pas celle
 * d'un film en particulier), et indique le nombre de films en texte sous
 * le titre plutôt que via un badge superposé sur l'affiche.
 */
@Composable
fun SagaCard(
    name: String,
    posterUrl: String?,
    filmCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isComplete: Boolean = false
) {
    val filmCountText = if (filmCount > 1) "$filmCount films" else "$filmCount film"
    val compositeDescription = remember(name, filmCount, isComplete) {
        buildString {
            append("Saga ").append(name)
            append(", ").append(filmCountText)
            if (isComplete) {
                append(", vue en entier")
            }
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = compositeDescription
            }
            .clickable { onClick() },
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.Transparent
        )
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (posterUrl != null) {
                    val formattedUrl = androidx.compose.runtime.remember(posterUrl) { com.example.util.formatPosterUrl(posterUrl, com.example.util.PosterSize.CARD) }
                    val posterFallback = com.example.util.ImagePlaceholders.collections()
                    AsyncImage(
                        model = formattedUrl,
                        contentDescription = name,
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
                            imageVector = Icons.Default.Collections,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }

                // Badge "SAGA", visuellement distinct des badges FILM/SÉRIE/ANIME
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(CinemaSecondary.copy(alpha = 0.9f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "SAGA",
                        color = MaterialTheme.colorScheme.onSecondary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                }

                // Badge indiquant que tous les films de la saga ont été vus.
                if (isComplete) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Saga vue en entier",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (filmCount > 1) "$filmCount films" else "$filmCount film",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * État vide pour les listes.
 */
@Composable
fun EmptyState(
    message: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    icon: ImageVector = Icons.Default.Movie,
    action: (@Composable () -> Unit)? = null,
    extraContent: (@Composable () -> Unit)? = null
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(36.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp)
                )
            }
            if (title != null) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            if (action != null) {
                Spacer(modifier = Modifier.height(16.dp))
                action()
            }
            if (extraContent != null) {
                Spacer(modifier = Modifier.height(20.dp))
                extraContent()
            }
        }
    }
}
