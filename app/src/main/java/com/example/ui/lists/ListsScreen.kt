package com.example.ui.lists

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.example.R
import com.example.data.CineTitle
import com.example.data.DbCustomListTitle
import com.example.data.TitleType
import com.example.ui.lists.ListsViewModel
import com.example.ui.components.EmptyState
import com.example.ui.components.SkeletonWatchlistList
import com.example.ui.components.SwipeToDismissContainer
import com.example.ui.components.TypeBadge
import com.example.ui.components.rememberUndoSnackbarController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class DragDropState(
    val lazyListState: LazyListState,
    private val coroutineScope: CoroutineScope,
    private val onMove: (fromIndex: Int, toIndex: Int) -> Unit,
    private val onDragEnd: () -> Unit
) {
    var draggingItemIndex by mutableStateOf<Int?>(null)
        private set

    var draggingItemOffset by mutableFloatStateOf(0f)
        private set

    fun onDragStart(index: Int) {
        draggingItemIndex = index
        draggingItemOffset = 0f
    }

    fun onDrag(dragAmount: Float) {
        val currentIndex = draggingItemIndex ?: return
        draggingItemOffset += dragAmount

        val visibleItems = lazyListState.layoutInfo.visibleItemsInfo
        val currentItemInfo = visibleItems.firstOrNull { it.index == currentIndex } ?: return

        val currentItemCenter = currentItemInfo.offset + currentItemInfo.size / 2f + draggingItemOffset

        val targetItem = visibleItems.firstOrNull { item ->
            item.index != currentIndex &&
                    currentItemCenter >= item.offset &&
                    currentItemCenter <= item.offset + item.size
        }

        if (targetItem != null) {
            val targetIndex = targetItem.index
            onMove(currentIndex, targetIndex)
            draggingItemOffset = (currentItemInfo.offset + draggingItemOffset) - targetItem.offset
            draggingItemIndex = targetIndex
        }

        val viewportStart = lazyListState.layoutInfo.viewportStartOffset
        val viewportEnd = lazyListState.layoutInfo.viewportEndOffset
        val startOffset = currentItemInfo.offset + draggingItemOffset
        val endOffset = startOffset + currentItemInfo.size
        val scrollThreshold = 60f

        if (startOffset < viewportStart + scrollThreshold) {
            val scrollDelta = (startOffset - (viewportStart + scrollThreshold)) * 0.2f
            coroutineScope.launch {
                lazyListState.scrollBy(scrollDelta)
            }
        } else if (endOffset > viewportEnd - scrollThreshold) {
            val scrollDelta = (endOffset - (viewportEnd - scrollThreshold)) * 0.2f
            coroutineScope.launch {
                lazyListState.scrollBy(scrollDelta)
            }
        }
    }

    fun onDragInterrupted() {
        if (draggingItemIndex != null) {
            onDragEnd()
        }
        draggingItemIndex = null
        draggingItemOffset = 0f
    }
}

@Composable
fun rememberDragDropState(
    lazyListState: LazyListState,
    onMove: (Int, Int) -> Unit,
    onDragEnd: () -> Unit
): DragDropState {
    val coroutineScope = rememberCoroutineScope()
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    return remember(lazyListState) {
        DragDropState(
            lazyListState = lazyListState,
            coroutineScope = coroutineScope,
            onMove = { from, to -> currentOnMove(from, to) },
            onDragEnd = { currentOnDragEnd() }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListsScreen(
    viewModel: ListsViewModel,
    onTitleClick: (String) -> Unit,
    onBackClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var activeListId by rememberSaveable { mutableStateOf<Int?>(null) }
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }

    val loadedCustomLists by viewModel.allCustomLists.collectAsStateWithLifecycle()
    val customLists = loadedCustomLists.orEmpty()
    // Only the id is saveable; the list itself is read back from the loaded lists (#177).
    var listToDeleteId by rememberSaveable { mutableStateOf<Int?>(null) }
    val listToDelete = customLists.firstOrNull { it.id == listToDeleteId }

    if (activeListId == null) {
        // OVERVIEW: List of Custom Lists
        Scaffold(
            contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            "Mes Listes Thématiques",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    },
                    navigationIcon = {
                        if (onBackClick != null) {
                            IconButton(onClick = onBackClick) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            floatingActionButton = {
                FloatingActionButton(
                    onClick = { showCreateDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("fab_create_list")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Créer une liste")
                }
            },
            modifier = modifier
        ) { innerPadding ->
            if (loadedCustomLists == null) {
                SkeletonWatchlistList(modifier = Modifier.padding(innerPadding).testTag("lists_loading"))
            } else if (customLists.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyState(
                        message = "Vous n'avez créé aucune liste thématique.\nCliquez sur le bouton + ci-dessous pour créer votre première liste !"
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(customLists, key = { "list_${it.id}" }) { list ->
                        SwipeToDismissContainer(
                            onDelete = { listToDeleteId = list.id },
                            requiresConfirmation = true,
                            cornerRadius = 12.dp
                        ) {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("custom_list_item_${list.id}")
                                    .clickable { activeListId = list.id },
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = list.name,
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Icon(
                                            imageVector = Icons.Default.ChevronRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    if (list.description.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = list.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Delete List Confirmation Dialog
            if (listToDelete != null) {
                AlertDialog(
                    onDismissRequest = { listToDeleteId = null },
                    title = { Text("Supprimer la liste ?") },
                    text = { Text("Cette action est irréversible. Voulez-vous vraiment supprimer la liste '${listToDelete.name}' ?") },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                viewModel.deleteCustomList(listToDelete.id)
                                listToDeleteId = null
                            }
                        ) {
                            Text("Supprimer", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { listToDeleteId = null }) {
                            Text("Annuler")
                        }
                    }
                )
            }

            // Create List Dialog
            if (showCreateDialog) {
                var newListName by rememberSaveable { mutableStateOf("") }
                var newListDesc by rememberSaveable { mutableStateOf("") }

                AlertDialog(
                    onDismissRequest = { showCreateDialog = false },
                    title = { Text("Nouvelle Liste") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = newListName,
                                onValueChange = { newListName = it },
                                label = { Text("Nom de la liste") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("input_new_list_name")
                            )

                            OutlinedTextField(
                                value = newListDesc,
                                onValueChange = { newListDesc = it },
                                label = { Text("Description (optionnelle)") },
                                maxLines = 3,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("input_new_list_description")
                            )
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                if (newListName.trim().isNotBlank()) {
                                    viewModel.createCustomList(newListName, newListDesc)
                                    showCreateDialog = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            modifier = Modifier.testTag("btn_confirm_create_list")
                        ) {
                            Text("Créer", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showCreateDialog = false }) {
                            Text("Annuler")
                        }
                    }
                )
            }
        }
    } else {
        // DETAIL VIEW: Content of a specific List
        // The detail is an internal state, not a destination: without this, the system back
        // gesture left the whole Lists screen (#177).
        BackHandler { activeListId = null }

        val listId = activeListId!!
        val listDetailFlow = remember(listId) { viewModel.getCustomListDetail(listId) }
        val listTitlesFlow = remember(listId) { viewModel.getCustomListTitlesFlow(listId) }
        val listDetail by listDetailFlow.collectAsStateWithLifecycle(null)
        // Null until Room has answered (#180).
        val loadedListTitles by listTitlesFlow.collectAsStateWithLifecycle(null)
        val listTitles = loadedListTitles.orEmpty()
        var showDeleteListDialog by rememberSaveable { mutableStateOf(false) }
        val context = LocalContext.current
        val snackbarHostState = remember { SnackbarHostState() }
        val undoSnackbar = rememberUndoSnackbarController(snackbarHostState)
        val removedMessage = stringResource(R.string.list_title_removed)
        val removeTitle: (DbCustomListTitle) -> Unit = { title ->
            viewModel.removeTitleFromCustomList(title.id)
            undoSnackbar.show(removedMessage.format(title.titleName)) { viewModel.restoreTitleToCustomList(title) }
        }

        var localListTitles by remember(listTitles) { mutableStateOf(listTitles) }
        val lazyListState = rememberLazyListState()

        val dragDropState = rememberDragDropState(
            lazyListState = lazyListState,
            onMove = { fromIndex, toIndex ->
                localListTitles = localListTitles.toMutableList().apply {
                    add(toIndex, removeAt(fromIndex))
                }
            },
            onDragEnd = {
                viewModel.reorderCustomListTitles(listId, localListTitles)
            }
        )

        Scaffold(
            contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = listDetail?.name ?: "Détails de la liste",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { activeListId = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showDeleteListDialog = true }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Supprimer la liste entière",
                                tint = MaterialTheme.colorScheme.error
                            )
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // List Description Header
                if (!listDetail?.description.isNullOrBlank()) {
                    Text(
                        text = listDetail?.description ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }

                if (loadedListTitles == null) {
                    SkeletonWatchlistList(modifier = Modifier.weight(1f).testTag("list_titles_loading"))
                } else if (listTitles.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyState(
                            message = "Cette liste ne contient aucun titre.\n\nPour en ajouter un, rendez-vous sur la fiche détail d'un titre et cliquez sur 'Ajouter à une liste'."
                        )
                    }
                } else {
                    LazyColumn(
                        state = lazyListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Stable key: a key containing the index changed on every move, which
                        // recreated the item and cancelled the drag gesture after one step (#149).
                        itemsIndexed(localListTitles, key = { _, item -> "list_item_${item.id}" }) { index, item ->
                            val cineTitle = item.toCineTitle()
                            val isDragging = index == dragDropState.draggingItemIndex
                            val currentIndex by rememberUpdatedState(index)

                            SwipeToDismissContainer(
                                onDelete = { removeTitle(item) },
                                cornerRadius = 8.dp
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .zIndex(if (isDragging) 1f else 0f)
                                        .graphicsLayer {
                                            translationY = if (isDragging) dragDropState.draggingItemOffset else 0f
                                            shadowElevation = if (isDragging) 16f else 0f
                                            scaleX = if (isDragging) 1.02f else 1f
                                            scaleY = if (isDragging) 1.02f else 1f
                                        }
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Drag handle icon ⋮⋮
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = "Réordonner ${cineTitle.title}",
                                        tint = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .padding(end = 8.dp)
                                            .testTag("drag_handle_${item.id}")
                                            .pointerInput(item.id) {
                                                try {
                                                    detectDragGestures(
                                                        onDragStart = { dragDropState.onDragStart(currentIndex) },
                                                        onDrag = { change, dragAmount ->
                                                            change.consume()
                                                            dragDropState.onDrag(dragAmount.y)
                                                        },
                                                        onDragEnd = { dragDropState.onDragInterrupted() },
                                                        onDragCancel = { dragDropState.onDragInterrupted() }
                                                    )
                                                } finally {
                                                    // Gesture coroutine cancelled mid-drag (item disposed):
                                                    // still end the drag so the order is saved and the
                                                    // item does not stay lifted.
                                                    if (dragDropState.draggingItemIndex == currentIndex) {
                                                        dragDropState.onDragInterrupted()
                                                    }
                                                }
                                            }
                                    )

                                    // Mini Poster
                                    Box(
                                        modifier = Modifier
                                            .size(width = 40.dp, height = 60.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(MaterialTheme.colorScheme.surface)
                                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onTitleClick(cineTitle.id) }
                                    ) {
                                        if (cineTitle.posterUrl != null) {
                                            val formattedUrl = androidx.compose.runtime.remember(cineTitle.posterUrl) { com.example.util.formatPosterUrl(cineTitle.posterUrl, com.example.util.PosterSize.THUMBNAIL) }
                                            val posterFallback = com.example.util.ImagePlaceholders.movie()
                                            AsyncImage(
                                                model = formattedUrl,
                                                contentDescription = cineTitle.title,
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
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(12.dp))

                                    // Text Title & Type
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onTitleClick(cineTitle.id) }
                                    ) {
                                        Text(
                                            text = cineTitle.title,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        TypeBadge(type = cineTitle.type, compact = true)
                                    }

                                    // Delete from list action
                                    IconButton(
                                        onClick = { removeTitle(item) }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Retirer ${cineTitle.title} de la liste",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (showDeleteListDialog) {
            AlertDialog(
                onDismissRequest = { showDeleteListDialog = false },
                title = { Text("Supprimer la liste ?") },
                text = { Text("Cette action est irréversible. Voulez-vous vraiment supprimer cette liste ?") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showDeleteListDialog = false
                            viewModel.deleteCustomList(listId)
                            activeListId = null
                            Toast.makeText(context, "Liste supprimée !", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text("Supprimer", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteListDialog = false }) {
                        Text("Annuler")
                    }
                }
            )
        }
    }
}

private fun DbCustomListTitle.toCineTitle(): CineTitle {
    val tType = TitleType.fromDb(titleType)
    return CineTitle(
        id = titleId,
        type = tType,
        title = titleName,
        year = "",
        posterUrl = titlePosterUrl,
        synopsis = "",
        genres = emptyList(),
        voteAverage = 0f
    )
}
