package com.example.ui.components

import androidx.compose.runtime.compositionLocalOf

/**
 * Whether the community ratings (TMDB / MyAnimeList) may be displayed. Provided once by the
 * Activity from the user's preference; every component showing `voteAverage` must check it.
 * The user's own ratings are never affected.
 */
val LocalShowCommunityRatings = compositionLocalOf { true }
