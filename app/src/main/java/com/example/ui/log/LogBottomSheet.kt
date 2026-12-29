package com.example.ui.log

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CineTitle
import com.example.data.DbLogEntry
import com.example.data.UNRATED
import com.example.ui.log.LogViewModel
import com.example.ui.components.HalfStarRatingBar
import com.example.util.DateFormatter
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogBottomSheet(
    title: CineTitle,
    viewModel: LogViewModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    existingLog: DbLogEntry? = null
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val isEditing = existingLog != null

    // Saveable: a rotation or a theme change used to lose everything typed here (#168).
    var rating by rememberSaveable { mutableStateOf(existingLog?.note ?: UNRATED) }
    var critiqueText by rememberSaveable { mutableStateOf(existingLog?.critique ?: "") }
    var isRevisionnage by rememberSaveable { mutableStateOf(existingLog?.revisionnage ?: false) }
    var isSpoiler by rememberSaveable { mutableStateOf(existingLog?.spoiler ?: false) }
    var dateSelected by rememberSaveable { mutableStateOf(existingLog?.dateVue ?: System.currentTimeMillis()) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }

    if (showDatePicker) {
        LogDatePickerDialog(
            date = dateSelected,
            onDatePicked = {
                dateSelected = it
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false }
        )
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp)
                .verticalScroll(rememberScrollState())
        ) {
                // Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (isEditing) "Modifier le visionnage" else "Journaliser",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = title.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Fermer")
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                    modifier = Modifier.padding(vertical = 12.dp)
                )

                // 1. Interactive Rating (Half Stars)
                Text(
                    text = stringResource(R.string.log_rating_label),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    HalfStarRatingBar(
                        rating = rating,
                        onRatingChanged = { rating = it },
                        starSize = 36.dp,
                        modifier = Modifier.testTag("log_rating_selector")
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    if (rating > UNRATED) {
                        Text(
                            text = "$rating ★",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        IconButton(
                            onClick = { rating = UNRATED },
                            modifier = Modifier.testTag("btn_clear_rating")
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.log_rating_clear),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.log_unrated),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // 2. Date Section
                Text(
                    text = "Date de visionnage",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { showDatePicker = true }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = DateFormatter.formatDayMonthYear(dateSelected),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "Modifier",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 3. Toggles: Rewatch and Spoiler
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Revisionnage (déjà vu)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isRevisionnage,
                        onCheckedChange = { isRevisionnage = it },
                        modifier = Modifier.testTag("toggle_rewatch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Contient des Spoilers",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isSpoiler,
                        onCheckedChange = { isSpoiler = it },
                        modifier = Modifier.testTag("toggle_spoilers")
                    )
                }

                if (isSpoiler) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.1f))
                            .padding(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "La critique sera masquée par défaut pour les autres.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // 4. Critique / Notes (TextField)
                Text(
                    text = "Votre critique / notes (optionnel)",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                TextField(
                    value = critiqueText,
                    onValueChange = { critiqueText = it },
                    placeholder = { Text("Qu'en avez-vous pensé ?", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .testTag("input_critique"),
                    shape = RoundedCornerShape(8.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    ),
                    maxLines = 5
                )

                Spacer(modifier = Modifier.height(24.dp))

                // 5. Actions Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Annuler")
                    }

                    Button(
                        onClick = {
                            viewModel.logVisionnage(
                                id = existingLog?.id ?: 0,
                                titleId = title.id,
                                titleType = title.type.name,
                                titleName = title.title,
                                titlePosterUrl = title.posterUrl,
                                dateVue = dateSelected,
                                note = rating,
                                critique = critiqueText,
                                revisionnage = isRevisionnage,
                                spoiler = isSpoiler,
                                collectionId = title.collectionId,
                                collectionName = title.collectionName,
                                collectionPosterUrl = title.collectionPosterUrl,
                                // The sheet is already closed when a failure comes back (#163).
                                onError = {
                                    android.widget.Toast.makeText(
                                        appContext, appContext.getString(com.example.R.string.log_save_failed),
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                            )
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_save_log")
                    ) {
                        Text(
                            if (isEditing) "Mettre à jour" else "Enregistrer",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
    }
}

/** Day picker limited to today and before. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogDatePickerDialog(
    date: Long,
    onDatePicked: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val today = remember { localDayToUtcMidnight(System.currentTimeMillis()) }
    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val state = rememberDatePickerState(
        // Entries saved in the future by earlier versions open on today.
        initialSelectedDateMillis = localDayToUtcMidnight(date).coerceAtMost(today),
        yearRange = FIRST_YEAR..currentYear,
        selectableDates = remember(today, currentYear) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= today
                override fun isSelectableYear(year: Int) = year <= currentYear
            }
        }
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { state.selectedDateMillis?.let { onDatePicked(withPickedDay(date, it)) } },
                enabled = state.selectedDateMillis != null
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        }
    ) {
        DatePicker(state = state)
    }
}

private const val FIRST_YEAR = 1900
