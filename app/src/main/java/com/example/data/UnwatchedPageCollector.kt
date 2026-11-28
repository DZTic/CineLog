package com.example.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Rassemble jusqu'à [targetCount] titres non vus en parcourant au plus [maxPages] pages.
 *
 * Les pages sont demandées par lots de [pagesPerBatch] en parallèle (au lieu d'une par une),
 * puis traitées dans l'ordre : le résultat est identique à un parcours séquentiel, l'ordre
 * des titres est conservé et on s'arrête à la première page vide.
 */
internal suspend fun collectUnwatchedPages(
    watchedIds: Set<String>,
    targetCount: Int,
    maxPages: Int,
    pagesPerBatch: Int,
    fetchPage: suspend (page: Int) -> List<CineTitle>
): List<CineTitle> = coroutineScope {
    val accumulated = mutableListOf<CineTitle>()
    val seenIds = mutableSetOf<String>()
    var nextPage = 1

    while (accumulated.size < targetCount && nextPage <= maxPages) {
        val lastPage = minOf(nextPage + pagesPerBatch.coerceAtLeast(1) - 1, maxPages)
        val batch = (nextPage..lastPage).map { page -> async { fetchPage(page) } }.awaitAll()
        nextPage = lastPage + 1

        for (pageItems in batch) {
            if (pageItems.isEmpty()) return@coroutineScope accumulated
            for (item in pageItems) {
                if (item.id !in watchedIds && seenIds.add(item.id)) {
                    accumulated.add(item)
                    if (accumulated.size >= targetCount) return@coroutineScope accumulated
                }
            }
        }
    }
    accumulated
}
