@file:OptIn(ExperimentalMaterial3Api::class)

package com.scalari.fichiers.ui.viewer

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.scalari.fichiers.FileManagerApp
import com.scalari.fichiers.data.docs.DOC_HOST
import com.scalari.fichiers.data.docs.DOC_BASE
import com.scalari.fichiers.data.docs.DocumentConverter
import com.scalari.fichiers.data.docs.DocumentException
import com.scalari.fichiers.data.docs.ImageInspector
import com.scalari.fichiers.data.docs.RenderedDoc
import com.scalari.fichiers.data.vault.VaultManager
import com.scalari.fichiers.ui.FileOpener
import com.scalari.fichiers.ui.vault.SecureWindow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File

sealed interface DocState {
    data object Loading : DocState
    class Html(val doc: RenderedDoc) : DocState
    class Pdf(val pdf: PdfDocument) : DocState
    class Error(val message: String) : DocState
}

class DocumentViewerModel(app: Application, val file: File) : AndroidViewModel(app) {
    private val _state = MutableStateFlow<DocState>(DocState.Loading)
    val state = _state.asStateFlow()

    @Volatile
    private var cleared = false

    companion object {
        init {
            // Décodage réduit (~100-200 px de large) : suffit pour repérer un fond décoratif vide.
            ImageInspector.decoder = { bytes ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 96 && bounds.outHeight / (sample * 2) >= 64) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.let { bmp ->
                    val px = IntArray(bmp.width * bmp.height)
                    bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                    Triple(px, bmp.width, bmp.height).also { bmp.recycle() }
                }
            }
        }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val result = run {
                try {
                    when (DocumentConverter.kind(file)) {
                        DocumentConverter.Kind.PDF -> DocState.Pdf(PdfDocument.open(file))
                        else -> DocState.Html(DocumentConverter.convert(file))
                    }
                } catch (e: DocumentException) {
                    DocState.Error(e.message ?: "Document illisible")
                } catch (e: SecurityException) {
                    DocState.Error("Document protégé par mot de passe")
                } catch (e: OutOfMemoryError) {
                    DocState.Error("Document trop volumineux pour l'aperçu")
                } catch (e: Exception) {
                    DocState.Error("Document illisible ou endommagé")
                }
            }
            _state.value = result
            // Écran quitté pendant la conversion : libère l'archive ou le PDF ouverts.
            if (cleared) release(result)
        }
    }

    override fun onCleared() {
        cleared = true
        release(_state.value)
    }

    private fun release(state: DocState) {
        when (val s = state) {
            is DocState.Html -> runCatching { s.doc.close() }
            is DocState.Pdf -> s.pdf.close()
            else -> Unit
        }
    }
}

/** PDF rendu par le moteur du système (android.graphics.pdf), une page à la fois, avec cache. */
class PdfDocument private constructor(
    private val fd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    /** Rapport hauteur / largeur de chaque page. */
    val ratios: FloatArray,
) {
    private val mutex = Mutex()
    private var closed = false
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    val pageCount: Int get() = ratios.size

    suspend fun render(index: Int, widthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val w = widthPx.coerceIn(200, 2400)
        val key = "$index-$w"
        cache.get(key)?.let { return@withContext it }
        mutex.withLock {
            if (closed) return@withLock null
            cache.get(key)?.let { return@withLock it }
            runCatching {
                renderer.openPage(index).use { page ->
                    val h = (w * page.height.toFloat() / page.width).toInt().coerceIn(1, 6000)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }.getOrNull()?.also { cache.put(key, it) }
        }
    }

    fun close() {
        CoroutineScope(Dispatchers.IO).launch {
            mutex.withLock {
                if (closed) return@withLock
                closed = true
                cache.evictAll()
                runCatching { renderer.close() }
                runCatching { fd.close() }
            }
        }
    }

    companion object {
        fun open(file: File): PdfDocument {
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try {
                PdfRenderer(fd)
            } catch (e: SecurityException) {
                fd.close()
                throw DocumentException("PDF protégé par mot de passe")
            } catch (e: Exception) {
                fd.close()
                throw DocumentException("PDF illisible ou endommagé")
            }
            if (renderer.pageCount == 0) {
                renderer.close(); fd.close()
                throw DocumentException("PDF sans page")
            }
            val ratios = FloatArray(renderer.pageCount) { i ->
                renderer.openPage(i).use { p -> if (p.width > 0) p.height.toFloat() / p.width else 1.414f }
            }
            return PdfDocument(fd, renderer, ratios)
        }
    }
}

@Composable
fun DocumentViewerScreen(path: String, secure: Boolean = false, onBack: () -> Unit) {
    if (secure) SecureWindow()
    val file = remember(path) { File(path) }
    val vm: DocumentViewerModel = viewModel(key = path) { DocumentViewerModel(FileManagerApp.instance, file) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var matches by remember { mutableStateOf(0 to 0) } // (index actif, total)

    fun openExternal() {
        if (secure) VaultManager.externalOpen = true
        if (!FileOpener.openExternal(context, file, forceChooser = true) && secure) VaultManager.externalOpen = false
    }

    fun closeSearch() {
        searching = false
        query = ""
        matches = 0 to 0
        webView?.clearMatches()
    }

    BackHandler(enabled = searching) { closeSearch() }
    BackHandler(enabled = !searching && canGoBack) { webView?.goBack() }

    Scaffold(
        topBar = {
            if (searching) {
                SearchBar(
                    query = query,
                    matches = matches,
                    onQuery = { q ->
                        query = q
                        if (q.isEmpty()) { webView?.clearMatches(); matches = 0 to 0 } else webView?.findAllAsync(q)
                    },
                    onNext = { webView?.findNext(true) },
                    onPrevious = { webView?.findNext(false) },
                    onClose = ::closeSearch,
                )
            } else {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
                    },
                    title = {
                        Column {
                            Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            (state as? DocState.Pdf)?.let {
                                Text("${it.pdf.pageCount} page${if (it.pdf.pageCount > 1) "s" else ""}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    },
                    actions = {
                        if (state is DocState.Html) {
                            IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Rechercher dans le document") }
                        }
                        var menu by remember { mutableStateOf(false) }
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Plus") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Ouvrir avec…") }, onClick = { menu = false; openExternal() })
                            if (!secure) {
                                DropdownMenuItem(text = { Text("Partager") }, onClick = { menu = false; FileOpener.share(context, listOf(file)) })
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .background(Color(0xFFE9EBEF))
        ) {
            when (val s = state) {
                DocState.Loading -> Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator()
                    Text("Ouverture du document…", color = Color(0xFF475467))
                }
                is DocState.Error -> Column(
                    Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(s.message, textAlign = TextAlign.Center, color = Color(0xFF1D2939))
                    Button(onClick = ::openExternal) { Text("Ouvrir avec une autre application") }
                }
                is DocState.Pdf -> PdfViewer(s.pdf)
                is DocState.Html -> DocumentWebView(
                    doc = s.doc,
                    allowExternalLinks = !secure,
                    onCreated = { webView = it },
                    onHistory = { canGoBack = it },
                    onMatches = { active, total -> matches = active to total },
                )
            }
        }
    }
}

@Composable
private fun SearchBar(
    query: String,
    matches: Pair<Int, Int>,
    onQuery: (String) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onClose: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TopAppBar(
        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Fermer la recherche") } },
        title = {
            TextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text("Rechercher") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onNext() }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                suffix = {
                    if (query.isNotEmpty()) {
                        Text(if (matches.second == 0) "0" else "${matches.first + 1}/${matches.second}", style = MaterialTheme.typography.bodySmall)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
            )
        },
        actions = {
            IconButton(onClick = onPrevious, enabled = matches.second > 0) { Icon(Icons.Filled.KeyboardArrowUp, "Précédent") }
            IconButton(onClick = onNext, enabled = matches.second > 0) { Icon(Icons.Filled.KeyboardArrowDown, "Suivant") }
        },
    )
}

/**
 * WebView isolée : JavaScript désactivé, aucun accès aux fichiers, et toutes les requêtes passent par
 * [RenderedDoc.resource] ; les autres hôtes reçoivent une réponse vide (rien ne sort de l'appareil).
 */
@Composable
private fun DocumentWebView(
    doc: RenderedDoc,
    allowExternalLinks: Boolean,
    onCreated: (WebView) -> Unit,
    onHistory: (Boolean) -> Unit,
    onMatches: (Int, Int) -> Unit,
) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(AndroidColor.rgb(0xE9, 0xEB, 0xEF))
                settings.apply {
                    javaScriptEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    builtInZoomControls = true
                    displayZoomControls = false
                    setSupportZoom(true)
                    useWideViewPort = true
                    loadWithOverviewMode = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    safeBrowsingEnabled = false
                    defaultTextEncodingName = "utf-8"
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                        val url = request.url
                        if (url.host != DOC_HOST) return blocked()
                        val path = url.path?.trimStart('/').orEmpty()
                        val res = doc.resource(path) ?: return blocked(404)
                        val textual = res.mime.startsWith("text/") || res.mime.contains("xml")
                        return WebResourceResponse(res.mime, if (textual) "utf-8" else null, ByteArrayInputStream(res.bytes))
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val url = request.url
                        if (url.host == DOC_HOST) return false
                        // Liens externes : ouverts dans le navigateur seulement sur geste explicite.
                        if (allowExternalLinks && url.scheme in setOf("http", "https", "mailto")) {
                            runCatching {
                                view.context.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                        return true
                    }

                    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                        onHistory(view.canGoBack())
                    }
                }
                setFindListener { active, total, _ -> onMatches(active, total) }
                loadUrl(DOC_BASE + doc.startPath)
                onCreated(this)
            }
        },
        onRelease = { it.destroy() },
    )
}

private fun blocked(code: Int = 403) =
    WebResourceResponse("text/plain", "utf-8", code, if (code == 404) "Not Found" else "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))

@Composable
private fun PdfViewer(pdf: PdfDocument) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth
        val viewportWidth = widthPx.toFloat()
        var scale by remember { mutableFloatStateOf(1f) }
        var offsetX by remember { mutableFloatStateOf(0f) }
        val listState = rememberLazyListState()
        // Rendu plus fin quand on zoome (net jusqu'à ×2,5 environ).
        val quality = if (scale > 1.4f) 2 else 1

        fun clampOffset(x: Float) = x.coerceIn(-(scale - 1f) * viewportWidth / 2f, (scale - 1f) * viewportWidth / 2f)

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = {
                        if (scale > 1.05f) { scale = 1f; offsetX = 0f } else scale = 2.5f
                    })
                }
                .pointerInput(Unit) {
                    // Pincement (2 doigts) intercepté avant le défilement ; glissement horizontal quand zoomé.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pressed = event.changes.count { it.pressed }
                            if (pressed >= 2) {
                                scale = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                                offsetX = clampOffset(offsetX + event.calculatePan().x)
                                event.changes.forEach { it.consume() }
                            } else if (scale > 1f) {
                                offsetX = clampOffset(offsetX + event.calculatePan().x)
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offsetX
                    transformOrigin = TransformOrigin(0.5f, 0f)
                },
        ) {
            items(pdf.pageCount) { index ->
                PdfPage(pdf, index, widthPx * quality)
            }
        }
        val page by remember { derivedPage(listState) }
        Surface(
            color = Color(0xCC1D2939),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp),
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 5.dp)) {
                Text("${page + 1} / ${pdf.pageCount}", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private fun derivedPage(state: androidx.compose.foundation.lazy.LazyListState) =
    androidx.compose.runtime.derivedStateOf {
        val info = state.layoutInfo
        // Page dont le centre est le plus proche du milieu de l'écran.
        val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2
        info.visibleItemsInfo.minByOrNull { kotlin.math.abs(it.offset + it.size / 2 - mid) }?.index ?: state.firstVisibleItemIndex
    }

@Composable
private fun PdfPage(pdf: PdfDocument, index: Int, renderWidth: Int) {
    val bitmap by produceState<Bitmap?>(initialValue = null, index, renderWidth) {
        value = pdf.render(index, renderWidth)
    }
    var last by remember { mutableStateOf<Bitmap?>(null) }
    val shown = bitmap ?: last
    LaunchedEffect(bitmap) { if (bitmap != null) last = bitmap }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f / pdf.ratios[index].coerceIn(0.1f, 10f))
            .background(Color.White),
    ) {
        if (shown != null) {
            Image(shown.asImageBitmap(), contentDescription = "Page ${index + 1}", modifier = Modifier.fillMaxSize())
        } else {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
}
