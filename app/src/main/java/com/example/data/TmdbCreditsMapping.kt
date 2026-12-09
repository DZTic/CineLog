package com.example.data

// Who made a title, as shown on the detail screen and grouped in the Profile's
// "top directors" stat. Used to be the first three actors (#141).

/** Up to two directors from the crew, or null when TMDB lists none. */
internal fun List<TmdbCrew>?.directorNames(): String? =
    this?.filter { it.job == "Director" }?.map { it.name }?.filter { it.isNotBlank() }
        ?.distinct()?.take(2)?.takeIf { it.isNotEmpty() }?.joinToString()

/** First three billed actors. */
internal fun List<TmdbCast>?.topCastNames(): List<String> =
    this?.map { it.name }?.filter { it.isNotBlank() }?.take(3) ?: emptyList()

/** Series: creators, else director credits, else the network. */
internal fun TmdbTvDetail.creatorLabel(): String? =
    createdBy?.map { it.name }?.filter { it.isNotBlank() }?.take(2)
        ?.takeIf { it.isNotEmpty() }?.joinToString()
        ?: credits?.crew.directorNames()
        ?: networks?.firstOrNull()?.name?.takeIf { it.isNotBlank() }
