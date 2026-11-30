package com.example.data.repository

import com.example.data.*
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Runs [block] inside a single database transaction. */
typealias TransactionRunner = suspend (block: suspend () -> Unit) -> Unit

class BackupRepository(
    private val logDao: LogDao,
    private val watchlistDao: WatchlistDao,
    private val customListDao: CustomListDao,
    private val seasonProgressDao: SeasonProgressDao,
    private val moshi: Moshi = Moshi.Builder().build(),
    // Runs the whole import atomically (Room `withTransaction` in the app): a failure
    // halfway leaves the database untouched instead of half imported (#142).
    private val transactionRunner: TransactionRunner = { block -> block() }
) {

    companion object {
        private const val CSV_DATE_PATTERN = "yyyy-MM-dd HH:mm:ss"

        private val csvDateFormat = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat {
                return SimpleDateFormat(CSV_DATE_PATTERN, Locale.getDefault())
            }
        }
    }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val backup = CineLogBackup(
            version = 1,
            exportedAt = System.currentTimeMillis(),
            logs = logDao.getAllLogsList(),
            watchlist = watchlistDao.getAllWatchlistList(),
            customLists = customListDao.getAllCustomListsList(),
            customListTitles = customListDao.getAllCustomListTitlesList(),
            seasonProgress = seasonProgressDao.getAllSeasonProgressList()
        )
        val adapter = moshi.adapter(CineLogBackup::class.java).indent("  ")
        adapter.toJson(backup)
    }

    suspend fun exportBackupCsv(): String = withContext(Dispatchers.IO) {
        val logs = logDao.getAllLogsList()
        val watchlist = watchlistDao.getAllWatchlistList()
        val customLists = customListDao.getAllCustomListsList()
        val customListTitles = customListDao.getAllCustomListTitlesList()

        val sb = StringBuilder()
        val dateFormat = csvDateFormat.get()!!

        sb.append("=== LOGS DE VISIONNAGE ===\n")
        sb.append("ID,ID_Titre,Type,Titre,Date_Vue,Note,Critique,Revisionnage,Spoiler,Collection\n")
        for (e in logs) {
            val dateStr = dateFormat.format(Date(e.dateVue))
            sb.append("${e.id},\"${e.titleId}\",\"${e.titleType}\",\"${escapeCsv(e.titleName)}\",\"$dateStr\",${e.note},\"${escapeCsv(e.critique)}\",${e.revisionnage},${e.spoiler},\"${escapeCsv(e.collectionName ?: "")}\"\n")
        }

        sb.append("\n=== WATCHLIST ===\n")
        sb.append("ID_Titre,Type,Titre,Date_Ajout,Annee,Genres,Note_Moyenne,Collection\n")
        for (w in watchlist) {
            val dateStr = dateFormat.format(Date(w.dateAdded))
            sb.append("\"${w.titleId}\",\"${w.titleType}\",\"${escapeCsv(w.titleName)}\",\"$dateStr\",\"${w.titleYear ?: ""}\",\"${escapeCsv(w.titleGenres ?: "")}\",${w.titleVoteAverage ?: ""},\"${escapeCsv(w.collectionName ?: "")}\"\n")
        }

        sb.append("\n=== LISTES PERSONNALISEES ===\n")
        sb.append("ID_Liste,Nom_Liste,Description\n")
        for (l in customLists) {
            sb.append("${l.id},\"${escapeCsv(l.name)}\",\"${escapeCsv(l.description)}\"\n")
        }

        sb.append("\n=== TITRES EN LISTES ===\n")
        sb.append("ID_Entree,ID_Liste,ID_Titre,Type,Titre,Ordre\n")
        for (t in customListTitles) {
            sb.append("${t.id},${t.listId},\"${t.titleId}\",\"${t.titleType}\",\"${escapeCsv(t.titleName)}\",${t.orderIndex}\n")
        }

        sb.toString()
    }

    private fun escapeCsv(text: String): String {
        val escaped = text.replace("\"", "\"\"")
        // CSV formula injection: a cell starting with =, +, -, @ or tab
        // would be interpreted as a formula by Excel/LibreOffice.
        // Prefixing with a single quote neutralizes it.
        return if (escaped.isNotEmpty() && "=-+@\t".contains(escaped.first())) {
            "'" + escaped
        } else {
            escaped
        }
    }

    suspend fun importBackup(content: String): ImportSummary = withContext(Dispatchers.IO) {
        val trimmed = content.trim()
        if (trimmed.startsWith("{")) {
            val adapter = moshi.adapter(CineLogBackup::class.java)
            val backup = adapter.fromJson(trimmed) ?: throw IllegalArgumentException("Format JSON invalide")

            // Every titleType is validated before it reaches Room: the UI used to
            // crash at launch on a value outside TitleType (#148).
            val logs = backup.logs.mapNotNull { e -> normalizeType(e.titleType)?.let { e.copy(titleType = it) } }
            val watchlist = backup.watchlist.mapNotNull { w -> normalizeType(w.titleType)?.let { w.copy(titleType = it) } }
            val listTitles = backup.customListTitles.mapNotNull { t -> normalizeType(t.titleType)?.let { t.copy(titleType = it) } }
            val skipped = (backup.logs.size - logs.size) +
                (backup.watchlist.size - watchlist.size) +
                (backup.customListTitles.size - listTitles.size)

            lateinit var summary: ImportSummary
            transactionRunner {
                val logResult = mergeLogs(logs)
                val watchlistResult = mergeWatchlist(watchlist)
                val listResult = mergeCustomLists(backup.customLists, listTitles)
                if (backup.seasonProgress.isNotEmpty()) seasonProgressDao.upsertAll(backup.seasonProgress)
                summary = ImportSummary(
                    logsCount = logResult.inserted,
                    watchlistCount = watchlistResult.inserted,
                    customListsCount = listResult.inserted,
                    seasonProgressCount = backup.seasonProgress.size,
                    skippedCount = skipped + listResult.orphans,
                    duplicateCount = logResult.duplicates + watchlistResult.duplicates + listResult.duplicates
                )
            }
            summary
        } else {
            val parsed = parseCsvImport(trimmed)
            if (parsed.logs.isEmpty() && parsed.watchlist.isEmpty()) {
                if (parsed.skipped > 0) {
                    throw IllegalArgumentException(
                        "Fichier CSV non reconnu : ${parsed.skipped} ligne(s) ignorée(s). " +
                            "Seuls les exports CSV de CinéLog sont pris en charge."
                    )
                }
                throw IllegalArgumentException("Fichier CSV non reconnu ou vide")
            }
            lateinit var summary: ImportSummary
            transactionRunner {
                val logResult = mergeLogs(parsed.logs)
                val watchlistResult = mergeWatchlist(parsed.watchlist)
                summary = ImportSummary(
                    logsCount = logResult.inserted,
                    watchlistCount = watchlistResult.inserted,
                    customListsCount = 0,
                    seasonProgressCount = 0,
                    skippedCount = parsed.skipped,
                    duplicateCount = logResult.duplicates + watchlistResult.duplicates
                )
            }
            summary
        }
    }

    private class MergeResult(val inserted: Int, val duplicates: Int, val orphans: Int = 0)

    /**
     * Log ids are auto-generated and differ from one device to another (#142): the backup's
     * ids are dropped so Room assigns new keys instead of REPLACE-ing unrelated local logs.
     * A log already present locally (same title, same watch date) is not inserted again,
     * which keeps re-importing the same file idempotent.
     */
    private suspend fun mergeLogs(incoming: List<DbLogEntry>): MergeResult {
        if (incoming.isEmpty()) return MergeResult(0, 0)
        val seen = logDao.getAllLogsList().mapTo(HashSet()) { it.titleId to it.dateVue }
        val toInsert = incoming.filter { seen.add(it.titleId to it.dateVue) }.map { it.copy(id = 0) }
        if (toInsert.isNotEmpty()) logDao.insertLogs(toInsert)
        return MergeResult(toInsert.size, incoming.size - toInsert.size)
    }

    /** The local watchlist entry wins: an import only adds missing titles. */
    private suspend fun mergeWatchlist(incoming: List<DbWatchlist>): MergeResult {
        if (incoming.isEmpty()) return MergeResult(0, 0)
        val existing = watchlistDao.getAllWatchlistList().mapTo(HashSet()) { it.titleId }
        val toInsert = incoming.distinctBy { it.titleId }.filter { it.titleId !in existing }
        if (toInsert.isNotEmpty()) watchlistDao.insertWatchlists(toInsert)
        return MergeResult(toInsert.size, incoming.size - toInsert.size)
    }

    /**
     * Lists get new local ids; a list already present (same name and creation date, i.e. the
     * same list exported earlier) is reused. Titles are re-attached through the id mapping
     * and appended after the titles the target list already holds. Titles pointing to a list
     * missing from the backup are skipped instead of landing in an unrelated local list.
     */
    private suspend fun mergeCustomLists(
        lists: List<DbCustomList>,
        titles: List<DbCustomListTitle>
    ): MergeResult {
        if (lists.isEmpty() && titles.isEmpty()) return MergeResult(0, 0)
        val localTitles = customListDao.getAllCustomListTitlesList()
        val byKey = customListDao.getAllCustomListsList()
            .associateTo(HashMap()) { (it.name to it.dateCreated) to it.id }

        val idMap = HashMap<Int, Int>()
        var inserted = 0
        var duplicates = 0
        for (list in lists) {
            val key = list.name to list.dateCreated
            val localId = byKey[key]
            if (localId != null) {
                idMap[list.id] = localId
                duplicates++
            } else {
                val newId = customListDao.insertCustomList(list.copy(id = 0)).toInt()
                byKey[key] = newId
                idMap[list.id] = newId
                inserted++
            }
        }

        val presentInList = HashMap<Int, HashSet<String>>()
        val nextOrder = HashMap<Int, Int>()
        for (t in localTitles) {
            presentInList.getOrPut(t.listId) { HashSet() }.add(t.titleId)
            nextOrder[t.listId] = maxOf(nextOrder[t.listId] ?: 0, t.orderIndex + 1)
        }
        val toInsert = mutableListOf<DbCustomListTitle>()
        var orphans = 0
        for (title in titles.sortedBy { it.orderIndex }) {
            val listId = idMap[title.listId]
            if (listId == null) {
                orphans++
                continue
            }
            if (!presentInList.getOrPut(listId) { HashSet() }.add(title.titleId)) {
                duplicates++
                continue
            }
            val order = nextOrder[listId] ?: 0
            nextOrder[listId] = order + 1
            toInsert += title.copy(id = 0, listId = listId, orderIndex = order)
        }
        if (toInsert.isNotEmpty()) customListDao.insertCustomListTitles(toInsert)
        return MergeResult(inserted, duplicates, orphans)
    }

    /** Canonical TitleType name for [raw], or `null` when the row must be rejected. */
    private fun normalizeType(raw: String?): String? = TitleType.parseOrNull(raw)?.name

    private class CsvImport(
        val logs: List<DbLogEntry>,
        val watchlist: List<DbWatchlist>,
        val skipped: Int
    )

    private fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (c == '"') {
                if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                    current.append('"')
                    i++
                } else {
                    inQuotes = !inQuotes
                }
            } else if (c == ',' && !inQuotes) {
                result.add(current.toString())
                current.clear()
            } else {
                current.append(c)
            }
            i++
        }
        result.add(current.toString())
        return result
    }

    private fun parseCsvImport(content: String): CsvImport {
        val logs = mutableListOf<DbLogEntry>()
        val watchlist = mutableListOf<DbWatchlist>()
        var skipped = 0

        var currentSection = ""
        val lines = content.lines()
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isBlank()) continue
            if (line.startsWith("===")) {
                when {
                    line.contains("LOGS") -> currentSection = "LOGS"
                    line.contains("WATCHLIST") -> currentSection = "WATCHLIST"
                    else -> currentSection = ""
                }
                continue
            }

            val cols = parseCsvLine(line)
            if (cols.isEmpty()) continue

            if (cols[0].equals("ID", ignoreCase = true) || cols[0].equals("ID_Titre", ignoreCase = true) || cols[0].startsWith("ID_")) {
                continue
            }

            if (currentSection == "LOGS" || (currentSection == "" && cols.size >= 8)) {
                try {
                    val titleId = cols.getOrNull(1)?.trim()
                    val type = normalizeType(cols.getOrNull(2))
                    if (titleId.isNullOrEmpty() || type == null) {
                        skipped++
                        continue
                    }
                    val name = cols.getOrNull(3) ?: ""
                    val dateStr = cols.getOrNull(4) ?: ""
                    val dateVue = parseDateOrTimestamp(dateStr)
                    val note = cols.getOrNull(5)?.toFloatOrNull() ?: 0f
                    val critique = cols.getOrNull(6) ?: ""
                    val revisionnage = cols.getOrNull(7)?.toBoolean() ?: false
                    val spoiler = cols.getOrNull(8)?.toBoolean() ?: false
                    val collectionName = cols.getOrNull(9).takeIf { !it.isNullOrBlank() }

                    logs.add(
                        // The CSV ID column is ignored: log ids are local to a device (#142).
                        DbLogEntry(
                            titleId = titleId,
                            titleType = type,
                            titleName = name,
                            titlePosterUrl = null,
                            dateVue = dateVue,
                            note = note,
                            critique = critique,
                            revisionnage = revisionnage,
                            spoiler = spoiler,
                            collectionName = collectionName
                        )
                    )
                } catch (e: Exception) {
                    skipped++
                }
            } else if (currentSection == "WATCHLIST") {
                try {
                    val titleId = cols.getOrNull(0)?.trim()
                    val type = normalizeType(cols.getOrNull(1))
                    if (titleId.isNullOrEmpty() || type == null) {
                        skipped++
                        continue
                    }
                    val name = cols.getOrNull(2) ?: ""
                    val dateStr = cols.getOrNull(3) ?: ""
                    val dateAdded = parseDateOrTimestamp(dateStr)
                    val year = cols.getOrNull(4)
                    val genres = cols.getOrNull(5)
                    val voteAverage = cols.getOrNull(6)?.toFloatOrNull()
                    val collectionName = cols.getOrNull(7).takeIf { !it.isNullOrBlank() }

                    watchlist.add(
                        DbWatchlist(
                            titleId = titleId,
                            titleType = type,
                            titleName = name,
                            titlePosterUrl = null,
                            dateAdded = dateAdded,
                            titleYear = year,
                            titleGenres = genres,
                            titleVoteAverage = voteAverage,
                            collectionName = collectionName
                        )
                    )
                } catch (e: Exception) {
                    skipped++
                }
            }
        }

        return CsvImport(logs, watchlist, skipped)
    }

    private fun parseDateOrTimestamp(str: String): Long {
        val longVal = str.toLongOrNull()
        if (longVal != null) return longVal
        return try {
            csvDateFormat.get()?.parse(str)?.time ?: System.currentTimeMillis()
        } catch (e: Exception) {
            System.currentTimeMillis()
        }
    }
}
