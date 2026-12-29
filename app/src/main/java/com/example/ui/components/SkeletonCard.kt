package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp

// ---------------------------------------------------------------------------
// Shimmer brush helper
// ---------------------------------------------------------------------------

/** Animation partagee par tous les blocs d'un meme squelette, voir [rememberShimmer]. */
@Stable
class Shimmer internal constructor(
    internal val offset: State<Float>,
    internal val colors: List<Color>
)

/**
 * Degrade horizontal qui se deplace en continu de gauche a droite, donnant l'illusion d'une
 * lumiere qui balaie le squelette de contenu.
 */
@Composable
fun rememberShimmer(): Shimmer {
    val transition = rememberInfiniteTransition(label = "shimmer")
    // Not read here: reading it during composition recomposed the whole skeleton on every
    // frame. Only Modifier.shimmer reads it, while drawing (#175).
    val offset = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_translate"
    )

    // From the theme: fixed dark greys were black blocks on the light theme. Slightly off
    // surfaceVariant, which is the background of the list rows.
    val surface = MaterialTheme.colorScheme.surfaceVariant
    val content = MaterialTheme.colorScheme.onSurfaceVariant
    return remember(offset, surface, content) {
        val base = lerp(surface, content, 0.12f)
        Shimmer(offset, listOf(base, lerp(surface, content, 0.24f), base))
    }
}

private fun Modifier.shimmer(shimmer: Shimmer): Modifier = drawBehind {
    val end = shimmer.offset.value
    drawRect(Brush.linearGradient(shimmer.colors, start = Offset(end - 300f, 0f), end = Offset(end, 0f)))
}

// ---------------------------------------------------------------------------
// Skeleton individuel (carte d'affiche)
// ---------------------------------------------------------------------------

/**
 * Squelette anime d'une [TitleCard] — meme ratio d'aspect 2:3, meme
 * structure avec bloc image + deux lignes de texte en dessous.
 */
@Composable
fun SkeletonTitleCard(
    modifier: Modifier = Modifier,
    shimmer: Shimmer = rememberShimmer()
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .shimmer(shimmer)
        )
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.85f)
                .height(12.dp)
                .clip(RoundedCornerShape(4.dp))
                .shimmer(shimmer)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.5f)
                .height(10.dp)
                .clip(RoundedCornerShape(4.dp))
                .shimmer(shimmer)
        )
    }
}

// ---------------------------------------------------------------------------
// Skeleton pour les lignes de liste (Watchlist list-mode)
// ---------------------------------------------------------------------------

/**
 * Squelette anime d'une ligne pleine largeur de la Watchlist (mode Liste).
 */
@Composable
fun SkeletonListRow(
    modifier: Modifier = Modifier,
    shimmer: Shimmer = rememberShimmer()
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(12.dp)
    ) {
        Box(
            modifier = Modifier
                .width(50.dp)
                .height(75.dp)
                .clip(RoundedCornerShape(4.dp))
                .shimmer(shimmer)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.4f)
                    .height(10.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmer(shimmer)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmer(shimmer)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.55f)
                    .height(10.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmer(shimmer)
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Skeleton pour Discover : CarouselSection + grille
// ---------------------------------------------------------------------------

/**
 * Squelette d'une section Carousel (titre de section + rangee de cartes).
 */
@Composable
fun SkeletonCarouselSection(
    cardCount: Int = 5,
    modifier: Modifier = Modifier,
    shimmer: Shimmer = rememberShimmer()
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .width(140.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(4.dp))
                .shimmer(shimmer)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = false,
            modifier = Modifier.fillMaxWidth()
        ) {
            items(cardCount) {
                SkeletonTitleCard(modifier = Modifier.width(110.dp), shimmer = shimmer)
            }
        }
    }
}

/**
 * Squelette complet de l'ecran Decouvrir (3 sections carrousel).
 */
@Composable
fun SkeletonDiscoverContent(
    modifier: Modifier = Modifier
) {
    val shimmer = rememberShimmer()
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SkeletonCarouselSection(shimmer = shimmer)
        SkeletonCarouselSection(shimmer = shimmer)
        SkeletonCarouselSection(shimmer = shimmer)
    }
}

/**
 * Squelette de la vue Grille filtree de l'ecran Decouvrir.
 */
@Composable
fun SkeletonDiscoverGrid(
    itemCount: Int = 9,
    modifier: Modifier = Modifier
) {
    val shimmer = rememberShimmer()
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        userScrollEnabled = false,
        modifier = modifier.fillMaxSize()
    ) {
        items(itemCount) {
            SkeletonTitleCard(shimmer = shimmer)
        }
    }
}

// ---------------------------------------------------------------------------
// Skeleton pour l'Accueil
// ---------------------------------------------------------------------------

/**
 * Squelette de l'Accueil (compteurs + journal), sans hauteur imposee : il est affiche dans un
 * element de grille.
 */
@Composable
fun SkeletonHomeContent(
    itemCount: Int = 5,
    modifier: Modifier = Modifier
) {
    val shimmer = rememberShimmer()
    Column(modifier = modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(16.dp))
        SkeletonStatCard(height = 100, shimmer = shimmer)
        Spacer(modifier = Modifier.height(16.dp))
        repeat(itemCount) {
            SkeletonListRow(shimmer = shimmer)
        }
    }
}

// ---------------------------------------------------------------------------
// Skeleton pour la Watchlist
// ---------------------------------------------------------------------------

/**
 * Squelette complet de la Watchlist (grille).
 */
@Composable
fun SkeletonWatchlistGrid(
    itemCount: Int = 9,
    modifier: Modifier = Modifier
) {
    val shimmer = rememberShimmer()
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        userScrollEnabled = false,
        modifier = modifier.fillMaxSize()
    ) {
        items(itemCount) {
            SkeletonTitleCard(shimmer = shimmer)
        }
    }
}

/**
 * Squelette complet de la Watchlist (liste).
 */
@Composable
fun SkeletonWatchlistList(
    itemCount: Int = 6,
    modifier: Modifier = Modifier
) {
    val shimmer = rememberShimmer()
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        repeat(itemCount) {
            SkeletonListRow(shimmer = shimmer)
        }
    }
}

// ---------------------------------------------------------------------------
// Skeleton pour le Profil
// ---------------------------------------------------------------------------

/**
 * Squelette d'une carte de statistiques ou de graphique.
 */
@Composable
fun SkeletonStatCard(
    height: Int = 100,
    modifier: Modifier = Modifier,
    shimmer: Shimmer = rememberShimmer()
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(RoundedCornerShape(12.dp))
            .shimmer(shimmer)
    )
}

/**
 * Squelette complet de l'ecran Profil (panneau stats + 3 graphiques).
 */
@Composable
fun SkeletonProfileContent(
    modifier: Modifier = Modifier
) {
    val shimmer = rememberShimmer()
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SkeletonStatCard(height = 100, shimmer = shimmer)
        SkeletonStatCard(height = 120, shimmer = shimmer)
        SkeletonStatCard(height = 200, shimmer = shimmer)
        SkeletonStatCard(height = 220, shimmer = shimmer)
    }
}
