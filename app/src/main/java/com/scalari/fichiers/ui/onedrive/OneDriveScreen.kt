@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.scalari.fichiers.ui.onedrive

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.scalari.fichiers.data.OneDrive
import com.scalari.fichiers.ui.FileOpener
import com.scalari.fichiers.ui.LocalSnackbarHostState
import com.scalari.fichiers.ui.viewer.ZoomableBox
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH)
private val dayFormat = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale.FRENCH)

private fun monthOf(ms: Long): String =
    if (ms <= 0) "Sans date"
    else monthFormat.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())).replaceFirstChar { it.titlecase(Locale.FRENCH) }

/** Garde le jeton d'accès à jour tant que l'écran est visible (il expire au bout d'une heure). */
@Composable
private fun KeepTokenFresh() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { OneDrive.accessToken(context) }
            delay(10 * 60_000L)
        }
    }
}

@Composable
private fun thumbRequest(id: String, size: String, token: String?): ImageRequest {
    val context = LocalContext.current
    return remember(id, size, token) {
        val url = OneDrive.thumbnailUrl(id, size)
        ImageRequest.Builder(context)
            .data(url)
            .memoryCacheKey(url)
            .diskCacheKey(url)
            .apply { token?.let { addHeader("Authorization", "Bearer $it") } }
            .build()
    }
}

// ---------------------------------------------------------------------------------------------
// Galerie
// ---------------------------------------------------------------------------------------------

@Composable
fun OneDrivePhotosScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { OneDrive.refreshAccount(context) }
    val account by OneDrive.account.collectAsStateWithLifecycle()

    var loginUrl by rememberSaveable { mutableStateOf<String?>(null) }
    val url = loginUrl
    when (val a = account) {
        OneDrive.Account.NotConfigured -> SimpleScaffold("Photos OneDrive", onBack) { SetupContent() }
        OneDrive.Account.SignedOut -> if (url != null) {
            LoginWebView(
                url = url,
                onRedirect = { uri -> loginUrl = null; OneDrive.handleRedirect(context, uri) },
                onClose = { loginUrl = null },
            )
        } else {
            SimpleScaffold("Photos OneDrive", onBack) { SignInContent(onSignIn = { loginUrl = OneDrive.authorizationUrl(context) }) }
        }
        is OneDrive.Account.SignedIn -> Gallery(a.name, onBack, onOpen)
    }
}

@Composable
private fun SimpleScaffold(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
            )
        },
        snackbarHost = { SnackbarHost(LocalSnackbarHostState.current) },
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
        ) { content() }
    }
}

/**
 * Page de connexion Microsoft dans l'appli. Le retour (REDIRECT_URI?code=…) est intercepté
 * ici et n'est jamais chargé.
 */
@android.annotation.SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LoginWebView(url: String, onRedirect: (android.net.Uri) -> Unit, onClose: () -> Unit) {
    var loading by remember { mutableStateOf(true) }
    androidx.activity.compose.BackHandler(onBack = onClose)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Connexion Microsoft") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Annuler") } },
            )
        },
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            androidx.compose.ui.viewinterop.AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    android.webkit.WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : android.webkit.WebViewClient() {
                            private fun intercept(u: String): Boolean {
                                if (!u.startsWith(OneDrive.REDIRECT_URI)) return false
                                onRedirect(android.net.Uri.parse(u))
                                return true
                            }
                            override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest) =
                                intercept(request.url.toString())
                            override fun onPageStarted(view: android.webkit.WebView, u: String, favicon: android.graphics.Bitmap?) {
                                if (u.startsWith(OneDrive.REDIRECT_URI)) { view.stopLoading(); intercept(u) } else loading = true
                            }
                            override fun onPageFinished(view: android.webkit.WebView, u: String) { loading = false }
                        }
                        loadUrl(url)
                    }
                },
                onRelease = { it.stopLoading(); it.destroy() },
            )
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SignInContent(onSignIn: () -> Unit) {
    val connecting by OneDrive.connecting.collectAsStateWithLifecycle()
    if (connecting) {
        Column(Modifier.fillMaxWidth().padding(top = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text("Connexion à OneDrive…")
        }
        return
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(32.dp))
        Icon(Icons.Filled.PhotoLibrary, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("Vos photos OneDrive, ici", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "Connectez votre compte Microsoft pour parcourir toutes les photos de votre OneDrive, les agrandir et les enregistrer sur le téléphone.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onSignIn) {
            Icon(Icons.Filled.Cloud, null, Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text("Se connecter à OneDrive")
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Accès en lecture seule : l'appli ne peut ni modifier ni supprimer vos fichiers OneDrive. Les photos ne transitent que entre Microsoft et votre téléphone.",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SetupContent() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var id by rememberSaveable { mutableStateOf("") }
    val valid = OneDrive.isValidClientId(id)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Configuration (une seule fois)", style = MaterialTheme.typography.titleMedium)
        Text(
            "Microsoft demande que chaque appli qui lit OneDrive soit déclarée. C'est gratuit et prend deux minutes :",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "1. Sur un ordinateur, ouvrez portal.azure.com → « Inscriptions d'applications » → « Nouvelle inscription ».\n" +
                "2. Nom : ce que vous voulez. Types de comptes : « comptes Microsoft personnels » (ou « tout annuaire + comptes personnels »).\n" +
                "3. URI de redirection : plateforme « Client public/natif (mobile et bureau) », valeur ci-dessous.\n" +
                "4. Copiez l'« ID d'application (client) » et collez-le ici.",
        )
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small)
                .padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(OneDrive.REDIRECT_URI, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
            IconButton(onClick = { clipboard.setText(AnnotatedString(OneDrive.REDIRECT_URI)) }) {
                Icon(Icons.Filled.ContentCopy, "Copier")
            }
        }
        OutlinedTextField(
            value = id,
            onValueChange = { id = it.trim() },
            label = { Text("ID d'application (client)") },
            placeholder = { Text("00000000-0000-0000-0000-000000000000") },
            singleLine = true,
            isError = id.isNotEmpty() && !valid,
            supportingText = { if (id.isNotEmpty() && !valid) Text("Format attendu : 8-4-4-4-12 caractères hexadécimaux") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { OneDrive.setClientId(context, id) }, enabled = valid, modifier = Modifier.align(Alignment.End)) {
            Text("Enregistrer")
        }
    }
}

private sealed interface Cell {
    data class Header(val label: String) : Cell
    data class Item(val photo: OneDrive.Photo) : Cell
}

@Composable
private fun Gallery(accountName: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    KeepTokenFresh()
    val photos by OneDrive.photos.collectAsStateWithLifecycle()
    val sync by OneDrive.sync.collectAsStateWithLifecycle()
    val token by OneDrive.token.collectAsStateWithLifecycle()
    // Mise à jour à chaque ouverture : rapide après la première fois (seulement les changements).
    LaunchedEffect(Unit) { OneDrive.startSync(context) }

    var selection by remember { mutableStateOf(setOf<String>()) }
    var menu by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    val list = photos.orEmpty()
    val cells = remember(list) {
        buildList {
            var month: String? = null
            for (p in list) {
                val m = monthOf(p.date)
                if (m != month) { add(Cell.Header(m)); month = m }
                add(Cell.Item(p))
            }
        }
    }
    val loader = remember { OneDrive.imageLoader(context) }

    Scaffold(
        topBar = {
            if (selection.isNotEmpty()) {
                TopAppBar(
                    title = { Text("${selection.size} sélectionnée${if (selection.size > 1) "s" else ""}") },
                    navigationIcon = { IconButton(onClick = { selection = emptySet() }) { Icon(Icons.Filled.Close, "Annuler") } },
                    actions = {
                        IconButton(onClick = { selection = list.map { it.id }.toSet() }) { Icon(Icons.Filled.SelectAll, "Tout sélectionner") }
                        IconButton(onClick = {
                            OneDrive.download(context, list.filter { it.id in selection })
                            selection = emptySet()
                        }) { Icon(Icons.Filled.Download, "Enregistrer sur le téléphone") }
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text("Photos OneDrive", maxLines = 1)
                            Text(
                                if (photos == null) accountName else "$accountName · ${list.size} photo${if (list.size > 1) "s" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
                    actions = {
                        IconButton(onClick = { OneDrive.startSync(context) }, enabled = !sync.running) { Icon(Icons.Filled.Refresh, "Actualiser") }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Plus") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Se déconnecter") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.Logout, null) },
                                    onClick = { menu = false; confirmSignOut = true },
                                )
                            }
                        }
                    },
                )
            }
        },
        snackbarHost = { SnackbarHost(LocalSnackbarHostState.current) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            if (sync.running) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            sync.error?.let { err ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(start = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(err, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                    TextButton(onClick = { OneDrive.startSync(context) }) { Text("Réessayer") }
                }
            }
            when {
                photos == null || (list.isEmpty() && sync.running) -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(16.dp))
                        Text("Recherche de vos photos…")
                        if (sync.found > 0) Text("${sync.found} trouvées", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "La première fois, tout OneDrive est parcouru : cela peut prendre une minute.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 32.dp),
                        )
                    }
                }
                list.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Aucune photo dans ce OneDrive", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(100.dp),
                    state = rememberLazyGridState(),
                    contentPadding = PaddingValues(start = 2.dp, end = 2.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                ) {
                    items(
                        count = cells.size,
                        key = { i -> when (val c = cells[i]) { is Cell.Header -> "h:" + c.label; is Cell.Item -> c.photo.id } },
                        span = { i -> if (cells[i] is Cell.Header) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                        contentType = { i -> if (cells[i] is Cell.Header) 0 else 1 },
                    ) { i ->
                        when (val c = cells[i]) {
                            is Cell.Header -> Text(
                                c.label,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(start = 12.dp, top = 16.dp, bottom = 6.dp),
                            )
                            is Cell.Item -> {
                                val id = c.photo.id
                                val selected = id in selection
                                Box(
                                    Modifier
                                        .aspectRatio(1f)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .combinedClickable(
                                            onClick = {
                                                if (selection.isEmpty()) onOpen(id)
                                                else selection = if (selected) selection - id else selection + id
                                            },
                                            onLongClick = { selection = if (selected) selection - id else selection + id },
                                        )
                                ) {
                                    AsyncImage(
                                        model = thumbRequest(id, "medium", token),
                                        imageLoader = loader,
                                        contentDescription = c.photo.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(if (selected) Modifier.padding(10.dp) else Modifier),
                                    )
                                    if (selected) {
                                        Icon(
                                            Icons.Filled.CheckCircle,
                                            "Sélectionnée",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(4.dp)
                                                .background(MaterialTheme.colorScheme.surface, CircleShape),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmSignOut) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Se déconnecter de OneDrive ?") },
            text = { Text("Les photos restent sur OneDrive ; seules la liste et les vignettes gardées sur ce téléphone sont effacées. Les photos déjà enregistrées dans Images/OneDrive sont conservées.") },
            confirmButton = { TextButton(onClick = { confirmSignOut = false; OneDrive.signOut(context) }) { Text("Se déconnecter") } },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Annuler") } },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Visionneuse
// ---------------------------------------------------------------------------------------------

@Composable
fun OneDrivePhotoViewer(id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    KeepTokenFresh()
    val photos by OneDrive.photos.collectAsStateWithLifecycle()
    val token by OneDrive.token.collectAsStateWithLifecycle()
    val list = photos
    if (list == null) {
        LaunchedEffect(Unit) { OneDrive.refreshAccount(context) }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
        return
    }
    val start = remember(id) { list.indexOfFirst { it.id == id }.coerceAtLeast(0) }
    if (list.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val scope = rememberCoroutineScope()
    val loader = remember { OneDrive.imageLoader(context) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val pager = rememberPagerState(initialPage = start) { list.size }
        var chrome by remember { mutableStateOf(true) }
        var zoomed by remember { mutableStateOf(false) }
        HorizontalPager(
            state = pager,
            userScrollEnabled = !zoomed,
            beyondViewportPageCount = 1,
            key = { list[it].id },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val photo = list[page]
            ZoomableBox(
                key = photo.id,
                active = page == pager.currentPage,
                onTap = { chrome = !chrome },
                onZoomChanged = { if (page == pager.currentPage) zoomed = it },
            ) {
                // Grande vignette d'abord (rapide, en cache), puis l'original par-dessus une fois chargé.
                AsyncImage(
                    model = thumbRequest(photo.id, "large", token),
                    imageLoader = loader,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                val original = remember(photo.id, token) {
                    val url = OneDrive.contentUrl(photo.id)
                    ImageRequest.Builder(context)
                        .data(url)
                        .memoryCacheKey(url)
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .crossfade(true)
                        .apply { token?.let { addHeader("Authorization", "Bearer $it") } }
                        .build()
                }
                if (token != null) {
                    AsyncImage(
                        model = original,
                        imageLoader = context.imageLoader,
                        contentDescription = photo.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        val current = list.getOrNull(pager.currentPage) ?: list.last()
        AnimatedVisibility(visible = chrome, enter = fadeIn(), exit = fadeOut()) {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.55f),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
                title = {
                    Column {
                        Text(current.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val date = if (current.date > 0) dayFormat.format(Instant.ofEpochMilli(current.date).atZone(ZoneId.systemDefault())) else ""
                        Text(
                            listOf("${pager.currentPage + 1} / ${list.size}", date).filter { it.isNotEmpty() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            runCatching { OneDrive.downloadToCache(context, current) }
                                .onSuccess { FileOpener.share(context, listOf(it)) }
                                .onFailure { com.scalari.fichiers.data.OperationManager.post("Impossible de récupérer la photo") }
                        }
                    }) { Icon(Icons.Filled.Share, "Partager") }
                    IconButton(onClick = { OneDrive.download(context, listOf(current)) }) {
                        Icon(Icons.Filled.Download, "Enregistrer sur le téléphone")
                    }
                },
            )
        }
        SnackbarHost(
            LocalSnackbarHostState.current,
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
        )
    }
}
