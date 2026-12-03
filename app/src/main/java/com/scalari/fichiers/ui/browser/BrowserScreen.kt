@file:OptIn(ExperimentalMaterial3Api::class)

package com.scalari.fichiers.ui.browser

import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CloudDownload
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalContentColor
import com.scalari.fichiers.data.StorageRoot
import com.scalari.fichiers.data.formatSize
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import com.scalari.fichiers.ui.components.subtitle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Eject
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.scalari.fichiers.FileManagerApp
import com.scalari.fichiers.data.Clip
import com.scalari.fichiers.data.FileClipboard
import com.scalari.fichiers.data.FileItem
import com.scalari.fichiers.data.FileOps
import com.scalari.fichiers.data.FileType
import com.scalari.fichiers.data.FileTypes
import com.scalari.fichiers.data.OperationManager
import com.scalari.fichiers.data.vault.VaultManager
import com.scalari.fichiers.data.vault.VaultState
import com.scalari.fichiers.ui.AppNavigator
import com.scalari.fichiers.ui.FileOpener
import com.scalari.fichiers.ui.LocalSnackbarHostState
import com.scalari.fichiers.ui.components.ConfirmDialog
import com.scalari.fichiers.ui.components.FileGridItem
import com.scalari.fichiers.ui.components.FileRow
import com.scalari.fichiers.ui.components.NameInputDialog
import com.scalari.fichiers.ui.components.PropertiesDialog
import com.scalari.fichiers.ui.components.SortDialog
import kotlinx.coroutines.launch
import java.io.File
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex

private sealed interface BrowserDialog {
    data object NewFolder : BrowserDialog
    data object NewFile : BrowserDialog
    data object Sort : BrowserDialog
    data class Rename(val item: FileItem) : BrowserDialog
    data class Delete(val files: List<File>) : BrowserDialog
    data class Properties(val files: List<File>) : BrowserDialog
    data class Compress(val files: List<File>) : BrowserDialog
    data class Archive(val item: FileItem) : BrowserDialog
    data class Vault(val files: List<File>) : BrowserDialog
    data class Drop(val files: List<File>, val target: File) : BrowserDialog
    data class Wifi(val files: List<File>) : BrowserDialog
    data class ArchivePassword(val item: FileItem) : BrowserDialog
    data class ApkCheck(val item: FileItem, val report: com.scalari.fichiers.data.ApkInspector.Report) : BrowserDialog
}

/**
 * Glisser-déposer : appui long sur un élément sélectionné, puis glisser jusqu'à un dossier.
 * Les positions des lignes affichées sont relevées à chaque mise en page (coordonnées de la fenêtre).
 */
private class DragController {
    val bounds = HashMap<String, Rect>()
    var pos by mutableStateOf<Offset?>(null)
    var listBounds = Rect.Zero

    fun target(p: Offset, dirs: Set<String>, selected: Set<String>): String? =
        bounds.entries.firstOrNull { (path, r) ->
            path in dirs && r.contains(p) && path !in selected &&
                // Pas de dossier déposé dans lui-même ou dans un de ses sous-dossiers.
                selected.none { path.startsWith("$it/") }
        }?.key
}

@Composable
private fun Modifier.dragEntry(item: FileItem, selected: Boolean, dnd: DragController, onDrop: (Offset) -> Unit): Modifier {
    DisposableEffect(item.path) { onDispose { dnd.bounds.remove(item.path) } }
    val currentDrop by rememberUpdatedState(onDrop)
    val positioned = onGloballyPositioned { dnd.bounds[item.path] = it.boundsInRoot() }
    if (!selected) return positioned
    return positioned.pointerInput(item.path) {
        detectDragGesturesAfterLongPress(
            onDragStart = { off -> dnd.pos = (dnd.bounds[item.path]?.topLeft ?: Offset.Zero) + off },
            onDrag = { change, amount ->
                change.consume()
                dnd.pos = dnd.pos?.plus(amount)
            },
            onDragEnd = {
                dnd.pos?.let { currentDrop(it) }
                dnd.pos = null
            },
            onDragCancel = { dnd.pos = null },
        )
    }
}

@Suppress("DEPRECATION")
@Composable
fun BrowserScreen(startPath: String?, openSearch: Boolean, navigator: AppNavigator, isTab: Boolean = false) {
    val vm: BrowserViewModel = viewModel { BrowserViewModel(FileManagerApp.instance, startPath, openSearch) }
    val state by vm.state.collectAsStateWithLifecycle()
    val globalSettings by FileManagerApp.instance.settingsState.collectAsStateWithLifecycle()
    // Tri et affichage propres au dossier courant s'il en a, sinon les réglages généraux.
    val folderView = globalSettings.folderViews[state.currentDir.absolutePath]
    val settings = globalSettings.forFolder(state.currentDir.absolutePath)
    val clip by FileClipboard.clip.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = FileManagerApp.instance.settings

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() }

    var dialog by remember { mutableStateOf<BrowserDialog?>(null) }
    val dnd = remember { DragController() }

    // Position de défilement mémorisée par dossier (restaurée en remontant).
    val positions = remember { mutableStateMapOf<String, Pair<Int, Int>>() }
    val dirKey = state.currentDir.absolutePath
    val listState = remember(dirKey) { positions[dirKey].let { LazyListState(it?.first ?: 0, it?.second ?: 0) } }
    val gridState = remember(dirKey) { positions[dirKey].let { LazyGridState(it?.first ?: 0, it?.second ?: 0) } }
    fun savePosition() {
        positions[dirKey] = if (settings.gridView) gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        else listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
    }
    fun goTo(dir: File) {
        savePosition()
        // En descendant dans un sous-dossier, repartir du haut.
        if (FileOps.isInside(dir, state.currentDir)) positions.remove(dir.absolutePath)
        vm.navigateTo(dir)
    }
    fun goBack() {
        savePosition()
        vm.goBack()
    }

    // Retour : annule la sélection, ferme la recherche, revient au dossier précédent ;
    // sans historique, l'écran se ferme et on revient d'où l'on vient (accueil…).
    BackHandler(enabled = state.selectionMode || state.searchActive || state.canGoBack) {
        when {
            state.selectionMode -> vm.clearSelection()
            state.searchActive -> vm.setSearchActive(false)
            else -> goBack()
        }
    }

    fun message(text: String) { scope.launch { snackbar.showSnackbar(text) } }
    // Import depuis Google Drive (ou tout autre fournisseur du sélecteur Android) vers le dossier courant.
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) OperationManager.importUris(uris, state.currentDir)
    }
    // Clouds installés, relus au retour dans l'appli (installation ou désinstallation entre-temps).
    var otherClouds by remember { mutableStateOf(com.scalari.fichiers.ui.CloudApps.installedOthers(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { otherClouds = com.scalari.fichiers.ui.CloudApps.installedOthers(context) }
    fun sendToDrive(files: List<File>) {
        when (com.scalari.fichiers.ui.GoogleDrive.upload(context, files)) {
            com.scalari.fichiers.ui.GoogleDrive.Upload.SENT -> {
                if (files.any { it.isDirectory }) message("Dossiers ignorés : compressez-les d'abord (Plus → Compresser)")
            }
            com.scalari.fichiers.ui.GoogleDrive.Upload.NO_FILES -> message("Les dossiers ne s'envoient pas tels quels : compressez-les d'abord (Plus → Compresser)")
            com.scalari.fichiers.ui.GoogleDrive.Upload.NOT_INSTALLED -> {
                message("Google Drive n'est pas installé")
                com.scalari.fichiers.ui.GoogleDrive.openPlayStore(context)
            }
        }
    }

    fun open(item: FileItem) {
        when {
            item.isDirectory -> goTo(item.file)
            com.scalari.fichiers.data.ArchiveExtractor.isArchive(item.name) -> dialog = BrowserDialog.Archive(item)
            item.extension == "apk" -> scope.launch {
                val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.scalari.fichiers.data.ApkInspector.inspect(context, item.file) }
                if (r == null) message("APK illisible ou endommagé") else dialog = BrowserDialog.ApkCheck(item, r)
            }
            navigator.openInternal(item) -> Unit
            !FileOpener.openExternal(context, item.file) -> message("Aucune application pour ouvrir ce fichier")
        }
    }

    fun onItemClick(item: FileItem) = if (state.selectionMode) vm.toggleSelection(item) else open(item)
    // En sélection, appui long sur un autre élément : sélectionne toute la plage.
    fun onItemLongClick(item: FileItem) = if (state.selectionMode) vm.selectRange(item) else vm.toggleSelection(item)
    // Un élément déjà sélectionné : l'appui long sert à le faire glisser.
    fun longClickFor(item: FileItem): (() -> Unit)? =
        if (state.selectionMode && item.path in state.selected) null else ({ onItemLongClick(item) })
    val dirPaths = state.visibleItems.asSequence().filter { it.isDirectory }.map { it.path }.toSet()
    val hoverTarget = dnd.pos?.let { dnd.target(it, dirPaths, state.selected) }
    fun drop(p: Offset) {
        val target = dnd.target(p, dirPaths, state.selected) ?: return
        val files = vm.selectedFiles()
        if (files.isNotEmpty()) dialog = BrowserDialog.Drop(files, File(target))
    }
    // Défilement automatique quand on glisse près du haut ou du bas de la liste.
    LaunchedEffect(dnd.pos != null) {
        while (dnd.pos != null) {
            val y = dnd.pos?.y ?: break
            val b = dnd.listBounds
            val edge = 72f
            val delta = when {
                y < b.top + edge -> -18f
                y > b.bottom - edge -> 18f
                else -> 0f
            }
            if (delta != 0f) {
                if (settings.gridView) gridState.scrollBy(delta) else listState.scrollBy(delta)
            }
            kotlinx.coroutines.delay(16)
        }
    }

    fun requestDelete(files: List<File>) {
        if (settings.confirmDelete) dialog = BrowserDialog.Delete(files) else vm.delete(files)
    }

    Scaffold(
        topBar = {
            when {
                state.selectionMode -> SelectionTopBar(
                    count = state.selected.size,
                    onClose = vm::clearSelection,
                    onSelectAll = vm::selectAll,
                )

                state.searchActive -> SearchTopBar(
                    query = state.searchQuery,
                    folderName = if (state.atRoot) state.rootName else state.currentDir.name,
                    onQuery = vm::onSearchQuery,
                    onClose = { vm.setSearchActive(false) },
                )

                else -> TopAppBar(
                    title = {
                        Column {
                            Text(
                                if (state.atRoot) state.rootName else state.currentDir.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${state.items.size} élément${if (state.items.size > 1) "s" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    navigationIcon = {
                        if (!isTab || state.canGoBack) {
                            IconButton(onClick = { if (state.canGoBack) goBack() else navigator.back() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour")
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { vm.setSearchActive(true) }) { Icon(Icons.Filled.Search, "Rechercher") }
                        IconButton(onClick = {
                            scope.launch {
                                val path = state.currentDir.absolutePath
                                // Liste → Grille → Galerie → Liste.
                                if (settings.gridView && !globalSettings.gallery) repo.setGallery(true)
                                else {
                                    repo.setGallery(false)
                                    val grid = !settings.gridView
                                    if (folderView != null) repo.setFolderView(path, folderView.copy(grid = grid)) else repo.setGridView(grid)
                                }
                            }
                        }) {
                            Icon(
                                when {
                                    !settings.gridView -> Icons.Filled.GridView
                                    !globalSettings.gallery -> Icons.Filled.PhotoLibrary
                                    else -> Icons.Filled.ViewList
                                },
                                "Changer d'affichage (liste, grille, galerie)",
                            )
                        }
                        var menu by remember { mutableStateOf(false) }
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Plus") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            val isFav = state.currentDir.absolutePath in settings.favorites
                            MenuItem("Nouveau dossier", Icons.Filled.CreateNewFolder) { menu = false; dialog = BrowserDialog.NewFolder }
                            MenuItem("Nouveau fichier", Icons.Filled.NoteAdd) { menu = false; dialog = BrowserDialog.NewFile }
                            MenuItem("Trier", Icons.Filled.Sort) { menu = false; dialog = BrowserDialog.Sort }
                            MenuItem(
                                if (settings.showHidden) "Masquer les fichiers cachés" else "Afficher les fichiers cachés",
                                if (settings.showHidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            ) { menu = false; scope.launch { repo.setShowHidden(!settings.showHidden) } }
                            MenuItem(
                                if (isFav) "Retirer du widget" else "Épingler sur le widget",
                                if (isFav) Icons.Filled.Star else Icons.Filled.StarBorder,
                            ) { menu = false; vm.toggleFavorite(state.currentDir.absolutePath) }
                            MenuItem("Importer ici (Drive…)", Icons.Filled.CloudDownload) {
                                menu = false
                                runCatching { importLauncher.launch(arrayOf("*/*")) }
                                    .onFailure { message("Sélecteur de fichiers indisponible") }
                            }
                            MenuItem("Recevoir en Wi-Fi (QR)", Icons.Filled.Wifi) { menu = false; dialog = BrowserDialog.Wifi(emptyList()) }
                            if (state.volumes.any { it.isRemovable && FileOps.isInside(state.currentDir, it.path) || it.isRemovable && it.path == state.rootDir }) {
                                MenuItem("Éjecter (réglages Android)", Icons.Filled.Eject) {
                                    menu = false
                                    runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) }
                                    message("Touchez la clé ou la carte, puis « Éjecter »")
                                }
                            }
                            MenuItem("Propriétés du dossier", Icons.Filled.Info) {
                                menu = false; dialog = BrowserDialog.Properties(listOf(state.currentDir))
                            }
                            MenuItem("Paramètres", Icons.Filled.Settings) { menu = false; navigator.settings() }
                        }
                    },
                )
            }
        },
        bottomBar = {
            val c = clip
            AnimatedVisibility(
                visible = state.selectionMode,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                val single = vm.selectedItems().singleOrNull()
                SelectionToolbar(
                    single = single,
                    isFavorite = { it in settings.favorites },
                    onCopy = { vm.copySelection(cut = false) },
                    onCut = { vm.copySelection(cut = true) },
                    onDelete = { requestDelete(vm.selectedFiles()) },
                    onShare = { FileOpener.share(context, vm.selectedFiles()) },
                    onRename = { item -> dialog = BrowserDialog.Rename(item) },
                    onCompress = { dialog = BrowserDialog.Compress(vm.selectedFiles()) },
                    onProperties = { dialog = BrowserDialog.Properties(vm.selectedFiles()) },
                    onOpenWith = { item ->
                        if (!FileOpener.openExternal(context, item.file, forceChooser = true, mime = "*/*")) message("Aucune application disponible")
                    },
                    onToggleFavorite = { item -> vm.toggleFavorite(item.path); vm.clearSelection() },
                    onVault = { dialog = BrowserDialog.Vault(vm.selectedFiles()) },
                    onDrive = { sendToDrive(vm.selectedFiles()); vm.clearSelection() },
                    otherClouds = otherClouds,
                    onWifi = { dialog = BrowserDialog.Wifi(vm.selectedFiles()); vm.clearSelection() },
                    onBluetooth = {
                        val files = vm.selectedFiles()
                        vm.clearSelection()
                        if (files.any { it.isDirectory }) message("Bluetooth : fichiers seulement (compressez les dossiers)")
                        else if (!FileOpener.sendBluetooth(context, files)) message("Bluetooth indisponible sur ce téléphone")
                    },
                    onEmail = {
                        val files = vm.selectedFiles()
                        vm.clearSelection()
                        scope.launch {
                            message("Préparation des pièces jointes…")
                            val (att, size) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                runCatching { FileOpener.prepareEmail(context, files) }.getOrDefault(files to 0L)
                            }
                            if (size > 25L * 1024 * 1024) message("Attention : ${com.scalari.fichiers.data.formatSize(size)}, la plupart des messageries refusent au-delà de 25 Mo. Préférez Drive ou le Wi-Fi.")
                            if (!FileOpener.sendEmail(context, att)) message("Aucune application de messagerie")
                        }
                    },
                    onCloud = { app ->
                        val files = vm.selectedFiles()
                        vm.clearSelection()
                        if (com.scalari.fichiers.ui.GoogleDrive.upload(context, app.pkg, files) == com.scalari.fichiers.ui.GoogleDrive.Upload.NO_FILES) {
                            message("Les dossiers ne s'envoient pas tels quels : compressez-les d'abord (Plus → Compresser)")
                        }
                    },
                )
            }
            if (c != null && !state.selectionMode) {
                PasteBar(c, onPaste = vm::paste, onCancel = FileClipboard::clear)
            }
        },
        floatingActionButton = {
            if (!state.selectionMode && !state.searchActive && clip == null) {
                val scrolled by remember(listState, gridState) {
                    derivedStateOf { listState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemIndex > 0 }
                }
                ExtendedFloatingActionButton(
                    onClick = { dialog = BrowserDialog.NewFolder },
                    expanded = !scrolled,
                    icon = { Icon(Icons.Filled.CreateNewFolder, null) },
                    text = { Text("Nouveau dossier") },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            if (!state.searchActive) {
                Breadcrumbs(
                    state.rootDir, state.rootName, state.currentDir, onClick = ::goTo,
                    volumes = state.volumes,
                    onOpenVolumes = vm::refreshVolumes,
                    onSelectVolume = { savePosition(); vm.switchVolume(it) },
                )
            }
            if (state.searchActive) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = !state.searchInContent,
                        onClick = { vm.setSearchInContent(false) },
                        label = { Text("Nom") },
                    )
                    FilterChip(
                        selected = state.searchInContent,
                        onClick = { vm.setSearchInContent(true) },
                        label = { Text("Nom et contenu") },
                        leadingIcon = if (state.searchInContent) {
                            { Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }
                        } else null,
                    )
                }
            }
            if (state.searching) LinearProgressIndicator(Modifier.fillMaxWidth())

            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = { vm.load(userRefresh = true) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onGloballyPositioned { dnd.listBounds = it.boundsInRoot() },
            ) {
                dnd.pos?.let { p ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.primary,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .zIndex(2f)
                            .offset { IntOffset((p.x - dnd.listBounds.left + 24).toInt(), (p.y - dnd.listBounds.top - 56).toInt()) },
                    ) {
                        Text(
                            hoverTarget?.let { "Déposer dans « ${File(it).name} »" }
                                ?: "${state.selected.size} élément${if (state.selected.size > 1) "s" else ""} · glissez sur un dossier",
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                val visible = state.visibleItems
                val showParentInSubtitle = state.searchResults != null
                when {
                    state.loading && visible.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }

                    visible.isEmpty() -> EmptyState(
                        when {
                            state.searchActive && state.searchQuery.isBlank() -> if (state.searchInContent) {
                                "Tapez un mot ou une phrase : recherche dans les noms, puis dans le texte des documents (Word, Excel, PowerPoint, PDF, texte…)"
                            } else {
                                "Tapez un nom pour rechercher dans ce dossier et ses sous-dossiers"
                            }
                            state.searchActive && state.searching -> "Recherche…"
                            state.searchActive -> "Aucun résultat"
                            state.error != null -> state.error!!
                            else -> "Ce dossier est vide"
                        },
                        searching = state.searchActive,
                    )

                    settings.gridView -> LazyVerticalGrid(
                        columns = GridCells.Adaptive(if (globalSettings.gallery) 96.dp else 108.dp),
                        state = gridState,
                        contentPadding = PaddingValues(8.dp, 8.dp, 8.dp, 88.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(visible, key = { it.path }, contentType = { if (it.isDirectory) 0 else 1 }) { item ->
                            FileGridItem(
                                modifier = Modifier.animateItem().dragEntry(item, item.path in state.selected, dnd, ::drop),
                                item = item,
                                selected = item.path in state.selected || item.path == hoverTarget,
                                onClick = { onItemClick(item) },
                                onLongClick = longClickFor(item),
                                gallery = globalSettings.gallery,
                            )
                        }
                    }

                    else -> LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(bottom = 88.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        @Composable
                        fun LazyItemScope.FileEntry(item: FileItem) = FileRow(
                            modifier = Modifier.animateItem().dragEntry(item, item.path in state.selected, dnd, ::drop),
                            item = item,
                            selected = item.path in state.selected || item.path == hoverTarget,
                            onClick = { onItemClick(item) },
                            onLongClick = longClickFor(item),
                            compact = globalSettings.compact,
                            supporting = if (showParentInSubtitle) {
                                item.file.parentFile?.toRelativeString(state.currentDir)?.ifEmpty { "." } ?: ""
                            } else {
                                item.subtitle()
                            },
                        )
                        if (settings.foldersFirst && !showParentInSubtitle) {
                            val (dirs, files) = visible.partition { it.isDirectory }
                            if (dirs.isNotEmpty()) {
                                item(key = "h:dirs", contentType = "header") { SectionHeader("Dossiers", dirs.size) }
                                items(dirs, key = { it.path }, contentType = { 0 }) { FileEntry(it) }
                            }
                            if (files.isNotEmpty()) {
                                item(key = "h:files", contentType = "header") { SectionHeader("Fichiers", files.size) }
                                items(files, key = { it.path }, contentType = { 1 }) { FileEntry(it) }
                            }
                        } else {
                            items(visible, key = { it.path }, contentType = { if (it.isDirectory) 0 else 1 }) { FileEntry(it) }
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ Dialogues
    when (val d = dialog) {
        null -> Unit
        BrowserDialog.NewFolder -> NameInputDialog(
            title = "Nouveau dossier", confirmLabel = "Créer", selectBaseName = false,
            onDismiss = { dialog = null },
            onConfirm = { dialog = null; vm.createFolder(it) },
        )

        BrowserDialog.NewFile -> NameInputDialog(
            title = "Nouveau fichier", initial = "nouveau.txt", confirmLabel = "Créer",
            onDismiss = { dialog = null },
            onConfirm = { dialog = null; vm.createFile(it) },
        )

        BrowserDialog.Sort -> SortDialog(
            sortBy = settings.sortBy, ascending = settings.ascending, foldersFirst = settings.foldersFirst,
            folderName = state.currentDir.name.ifEmpty { "/" },
            folderOnly = folderView != null,
            onDismiss = { dialog = null },
            onApply = { by, asc, folders, onlyHere ->
                dialog = null
                scope.launch {
                    val path = state.currentDir.absolutePath
                    if (onlyHere) {
                        repo.setFolderView(path, com.scalari.fichiers.data.FolderView(by, asc, settings.gridView))
                    } else {
                        // Réglage général : ce dossier suit de nouveau les réglages communs.
                        repo.setFolderView(path, null)
                        repo.setSort(by, asc)
                    }
                    repo.setFoldersFirst(folders)
                }
            },
        )

        is BrowserDialog.Rename -> NameInputDialog(
            title = "Renommer", initial = d.item.name, confirmLabel = "Renommer", selectBaseName = !d.item.isDirectory,
            onDismiss = { dialog = null },
            onConfirm = { dialog = null; vm.rename(d.item, it) },
        )

        is BrowserDialog.Delete -> {
            val toTrash = settings.useTrash
            val label = d.files.singleOrNull()?.name?.let { "« $it »" } ?: "${d.files.size} éléments"
            ConfirmDialog(
                title = if (toTrash) "Mettre à la corbeille ?" else "Supprimer définitivement ?",
                text = if (toTrash) "$label sera déplacé dans la corbeille. Vous pourrez le restaurer."
                else "$label sera supprimé définitivement. Cette action est irréversible.",
                confirmLabel = if (toTrash) "Corbeille" else "Supprimer",
                destructive = !toTrash,
                onDismiss = { dialog = null },
                onConfirm = { dialog = null; vm.delete(d.files) },
            )
        }

        is BrowserDialog.Properties -> PropertiesDialog(d.files, onDismiss = { dialog = null })

        is BrowserDialog.Wifi -> com.scalari.fichiers.ui.components.WifiTransferDialog(d.files, onDismiss = { dialog = null; vm.load() })

        is BrowserDialog.Drop -> {
            val label = d.files.singleOrNull()?.name?.let { "« $it »" } ?: "${d.files.size} éléments"
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text("Dans « ${d.target.name} »") },
                text = { Text("Déplacer ou copier $label dans ce dossier ?") },
                confirmButton = {
                    TextButton(onClick = {
                        dialog = null
                        vm.clearSelection()
                        OperationManager.paste(d.files, d.target, move = true)
                    }) { Text("Déplacer") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { dialog = null }) { Text("Annuler") }
                        TextButton(onClick = {
                            dialog = null
                            vm.clearSelection()
                            OperationManager.paste(d.files, d.target, move = false)
                        }) { Text("Copier") }
                    }
                },
            )
        }

        is BrowserDialog.Compress -> {
            var name by remember { mutableStateOf((d.files.singleOrNull()?.nameWithoutExtension ?: state.currentDir.name.ifEmpty { "archive" }) + ".zip") }
            var pw by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text("Compresser en ZIP") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.OutlinedTextField(name, { name = it }, label = { Text("Nom") }, singleLine = true)
                        androidx.compose.material3.OutlinedTextField(
                            pw, { pw = it }, label = { Text("Mot de passe (facultatif)") }, singleLine = true,
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            supportingText = { Text(if (pw.isEmpty()) "Sans mot de passe : ZIP ordinaire" else "Chiffrement AES-256") },
                        )
                    }
                },
                confirmButton = {
                    TextButton(enabled = name.isNotBlank(), onClick = {
                        dialog = null
                        val n = if (name.endsWith(".zip", true)) name.trim() else name.trim() + ".zip"
                        vm.compress(d.files, n, pw.ifEmpty { null })
                    }) { Text("Compresser") }
                },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Annuler") } },
            )
        }

        is BrowserDialog.ApkCheck -> AlertDialog(
            onDismissRequest = { dialog = null },
            icon = { Icon(if (d.report.alerts.isEmpty()) Icons.Filled.Android else Icons.Filled.Warning, null) },
            title = { Text("${d.report.label} ${d.report.version}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(d.report.packageName, style = MaterialTheme.typography.bodySmall)
                    d.report.alerts.forEach { Text("⚠ $it", color = MaterialTheme.colorScheme.error) }
                    d.report.warnings.forEach { Text(it) }
                    if (d.report.alerts.isEmpty() && d.report.warnings.isEmpty()) Text("Aucun point d'attention détecté.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    if (!FileOpener.openExternal(context, d.item.file)) message("Installation impossible")
                }) { Text(if (d.report.alerts.isEmpty()) "Installer" else "Installer quand même") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Annuler") } },
        )

        is BrowserDialog.ArchivePassword -> {
            var pw by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text("Mot de passe de l'archive") },
                text = {
                    androidx.compose.material3.OutlinedTextField(
                        pw, { pw = it }, singleLine = true, label = { Text(d.item.name) },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    )
                },
                confirmButton = { TextButton(enabled = pw.isNotEmpty(), onClick = { dialog = null; vm.extract(d.item, pw) }) { Text("Extraire") } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Annuler") } },
            )
        }

        is BrowserDialog.Vault -> ConfirmDialog(
            title = "Mettre au coffre-fort ?",
            text = (d.files.singleOrNull()?.name?.let { "« $it »" } ?: "${d.files.size} éléments") +
                " sera chiffré puis retiré de cet emplacement. Il ne sera visible que dans le coffre, après saisie du code.",
            confirmLabel = "Chiffrer",
            onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                vm.clearSelection()
                if (VaultManager.state.value is VaultState.Unlocked) OperationManager.vaultAdd(d.files)
                else {
                    VaultManager.setPending(d.files)
                    navigator.vault()
                }
            },
        )

        is BrowserDialog.Archive -> AlertDialog(
            onDismissRequest = { dialog = null },
            icon = { Icon(Icons.Filled.Archive, null) },
            title = { Text(d.item.name) },
            text = { Text("Que voulez-vous faire de cette archive ?") },
            confirmButton = {
                TextButton(onClick = { dialog = null; vm.extract(d.item) }) { Text("Extraire ici") }
            },
            dismissButton = {
                Row {
                    if (d.item.extension in setOf("zip", "7z")) {
                        TextButton(onClick = { dialog = BrowserDialog.ArchivePassword(d.item) }) { Text("Mot de passe…") }
                    }
                    TextButton(onClick = {
                        dialog = null
                        if (!FileOpener.openExternal(context, d.item.file)) message("Aucune application pour ouvrir ce fichier")
                    }) { Text("Ouvrir avec…") }
                }
            },
        )
    }
}

@Composable
private fun MenuItem(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

@Composable
fun SelectionTopBar(count: Int, onClose: () -> Unit, onSelectAll: () -> Unit) {
    TopAppBar(
        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Annuler la sélection") } },
        title = {
            AnimatedContent(targetState = count, label = "count") { n ->
                Text("$n sélectionné${if (n > 1) "s" else ""}")
            }
        },
        actions = { IconButton(onClick = onSelectAll) { Icon(Icons.Filled.SelectAll, "Tout sélectionner") } },
    )
}

@Composable
private fun ToolbarAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null)
        Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Barre d'actions de sélection, en bas de l'écran (accessible au pouce). */
@Suppress("DEPRECATION")
@Composable
fun SelectionToolbar(
    single: FileItem?,
    isFavorite: (String) -> Boolean,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onRename: (FileItem) -> Unit,
    onCompress: () -> Unit,
    onProperties: () -> Unit,
    onOpenWith: (FileItem) -> Unit,
    onToggleFavorite: (FileItem) -> Unit,
    onVault: () -> Unit,
    onDrive: () -> Unit = {},
    otherClouds: List<com.scalari.fichiers.ui.CloudApps.App> = emptyList(),
    onCloud: (com.scalari.fichiers.ui.CloudApps.App) -> Unit = {},
    onWifi: () -> Unit = {},
    onBluetooth: () -> Unit = {},
    onEmail: () -> Unit = {},
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            ToolbarAction(Icons.Filled.ContentCopy, "Copier", onCopy)
            ToolbarAction(Icons.Filled.ContentCut, "Couper", onCut)
            ToolbarAction(Icons.Filled.Share, "Partager", onShare)
            ToolbarAction(Icons.Filled.Delete, "Supprimer", onDelete)
            Box {
                var menu by remember { mutableStateOf(false) }
                ToolbarAction(Icons.Filled.MoreVert, "Plus") { menu = true }
                var send by remember { mutableStateOf(false) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false; send = false }) {
                    if (send) {
                        MenuItem("Google Drive", Icons.Filled.CloudUpload) { menu = false; send = false; onDrive() }
                        for (app in otherClouds) {
                            MenuItem(app.name, Icons.Filled.CloudUpload) { menu = false; send = false; onCloud(app) }
                        }
                        MenuItem("Wi-Fi (QR)", Icons.Filled.Wifi) { menu = false; send = false; onWifi() }
                        MenuItem("Bluetooth", Icons.Filled.Bluetooth) { menu = false; send = false; onBluetooth() }
                        MenuItem("E-mail", Icons.Filled.Email) { menu = false; send = false; onEmail() }
                        return@DropdownMenu
                    }
                    if (single != null) {
                        MenuItem("Renommer", Icons.Filled.Edit) { menu = false; onRename(single) }
                        if (!single.isDirectory) {
                            MenuItem("Ouvrir avec…", Icons.Filled.OpenInNew) { menu = false; onOpenWith(single) }
                        } else {
                            val fav = isFavorite(single.path)
                            MenuItem(
                                if (fav) "Retirer du widget" else "Épingler sur le widget",
                                if (fav) Icons.Filled.Star else Icons.Filled.StarBorder,
                            ) { menu = false; onToggleFavorite(single) }
                        }
                    }
                    MenuItem("Envoyer vers…", Icons.Filled.Send) { send = true }
                    MenuItem("Compresser (ZIP)", Icons.Filled.Archive) { menu = false; onCompress() }
                    MenuItem("Mettre au coffre-fort", Icons.Filled.Lock) { menu = false; onVault() }
                    MenuItem("Propriétés", Icons.Filled.Info) { menu = false; onProperties() }
                }
            }
        }
    }
}

@Composable
fun SectionHeader(title: String, count: Int) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Text(
            "  $count",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SearchTopBar(query: String, folderName: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TopAppBar(
        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Fermer la recherche") } },
        title = {
            TextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text("Rechercher dans $folderName", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
            )
        },
        actions = {
            if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, "Effacer") }
        },
    )
}

@Composable
fun Breadcrumbs(
    root: File,
    rootName: String,
    current: File,
    onClick: (File) -> Unit,
    volumes: List<StorageRoot> = emptyList(),
    onOpenVolumes: () -> Unit = {},
    onSelectVolume: (StorageRoot) -> Unit = {},
) {
    val segments = remember(root, current) {
        val list = ArrayList<File>()
        var f: File? = current
        while (f != null) {
            list += f
            if (f.absolutePath == root.absolutePath) break
            f = f.parentFile
        }
        list.reversed()
    }
    val rowState = rememberLazyListState()
    LaunchedEffect(segments.size) { if (segments.isNotEmpty()) rowState.animateScrollToItem(segments.lastIndex) }
    val currentVolume = volumes.firstOrNull { it.path.absolutePath == root.absolutePath }
    LazyRow(
        state = rowState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        itemsIndexed(segments, key = { _, f -> f.absolutePath }) { index, f ->
            val last = index == segments.lastIndex
            val chipColor = if (last) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
            val chipContent = if (last) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
            if (index == 0) {
                // Première pastille : le stockage. Un appui ouvre la liste des stockages.
                var menu by remember { mutableStateOf(false) }
                Box {
                    Surface(
                        shape = CircleShape,
                        color = chipColor,
                        contentColor = chipContent,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onOpenVolumes(); menu = true },
                    ) {
                        Row(Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (currentVolume?.isPrimary == false) Icons.Filled.SdCard else Icons.Filled.Smartphone,
                                null, Modifier.size(16.dp),
                            )
                            Text(rootName, style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                            Icon(Icons.Filled.ArrowDropDown, "Changer de stockage", Modifier.size(20.dp))
                        }
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        volumes.forEach { v ->
                            val selected = v.path.absolutePath == root.absolutePath
                            DropdownMenuItem(
                                leadingIcon = {
                                    Icon(
                                        if (v.isPrimary) Icons.Filled.Smartphone else if (v.isRemovable) Icons.Filled.SdCard else Icons.Filled.Usb,
                                        null,
                                        tint = if (selected) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                                    )
                                },
                                text = {
                                    Column {
                                        Text(v.name, style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            "${formatSize(v.free)} libres sur ${formatSize(v.total)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                },
                                trailingIcon = { if (selected) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) },
                                onClick = {
                                    menu = false
                                    if (selected) onClick(v.path) else onSelectVolume(v)
                                },
                            )
                        }
                        if (volumes.size <= 1) {
                            DropdownMenuItem(
                                enabled = false,
                                text = { Text("Aucune carte SD ni clé USB détectée", style = MaterialTheme.typography.bodySmall) },
                                onClick = {},
                            )
                        }
                    }
                }
            } else {
                Surface(
                    shape = CircleShape,
                    color = chipColor,
                    contentColor = chipContent,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = !last) { onClick(f) },
                ) {
                    Text(
                        f.name,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun PasteBar(clip: Clip, onPaste: () -> Unit, onCancel: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${clip.files.size} ${if (clip.cut) "à déplacer" else "à copier"}",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                )
                Text(
                    clip.files.first().name + if (clip.files.size > 1) "…" else "",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onCancel) { Text("Annuler", color = MaterialTheme.colorScheme.inversePrimary) }
            Button(onClick = onPaste) {
                Icon(Icons.Filled.ContentPaste, null, Modifier.size(18.dp))
                Text(if (clip.cut) "  Déplacer ici" else "  Coller ici")
            }
        }
    }
}

@Composable
private fun EmptyState(text: String, searching: Boolean) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(120.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (searching) Icons.Filled.SearchOff else Icons.Filled.FolderOff,
                null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    }
}
