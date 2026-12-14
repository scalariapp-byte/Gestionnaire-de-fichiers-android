package com.scalari.fichiers.data

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.util.Base64
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.scalari.fichiers.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant

/**
 * Photos OneDrive affichées directement dans l'appli, via Microsoft Graph.
 *
 * Connexion OAuth 2.0 (code + PKCE, client public, sans secret) dans une page web intégrée à
 * l'appli, qui intercepte le retour sur [REDIRECT_URI]. Tout se passe dans un seul navigateur :
 * pas d'aller-retour entre l'appli et Chrome, qui faisait perdre ses cookies à Microsoft
 * (« contextID … did not have a matching cookie »). Lecture seule (Files.Read).
 * La liste des photos est obtenue par « delta » : un premier parcours complet, puis seulement
 * les changements ; elle est gardée en cache pour s'afficher aussitôt à l'ouverture.
 */
object OneDrive {
    const val REDIRECT_URI = "com.scalari.fichiers://onedrive-auth"
    // « consumers » : comptes Microsoft personnels (là où sont les photos OneDrive). Va directement
    // sur login.live.com, sans rebond par login.microsoftonline.com.
    private const val AUTHORITY = "https://login.microsoftonline.com/consumers/oauth2/v2.0"
    private const val SCOPES = "Files.Read offline_access"
    private const val GRAPH = "https://graph.microsoft.com/v1.0"
    private const val PREFS = "onedrive"
    private const val SELECT = "id,name,size,file,image,photo,deleted,createdDateTime,lastModifiedDateTime,fileSystemInfo"

    data class Photo(
        val id: String,
        val name: String,
        val size: Long,
        /** Date de prise de vue (ou de création), en millisecondes. */
        val date: Long,
        val width: Int = 0,
        val height: Int = 0,
    )

    sealed interface Account {
        /** Aucun identifiant d'application Microsoft : configuration à faire une fois. */
        data object NotConfigured : Account
        data object SignedOut : Account
        data class SignedIn(val name: String) : Account
    }

    data class Sync(val running: Boolean = false, val found: Int = 0, val error: String? = null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tokenLock = Mutex()
    private var syncJob: Job? = null

    private val _account = MutableStateFlow<Account>(Account.SignedOut)
    val account: StateFlow<Account> = _account.asStateFlow()
    private val _photos = MutableStateFlow<List<Photo>?>(null)
    /** null tant que le cache n'est pas lu. */
    val photos: StateFlow<List<Photo>?> = _photos.asStateFlow()
    private val _sync = MutableStateFlow(Sync())
    val sync: StateFlow<Sync> = _sync.asStateFlow()
    private val _token = MutableStateFlow<String?>(null)
    /** Jeton d'accès courant, transmis aux requêtes d'images (vignettes, originaux). */
    val token: StateFlow<String?> = _token.asStateFlow()

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------- Configuration ----------

    fun clientId(c: Context): String =
        prefs(c).getString("client_id", null)?.trim()?.takeIf { it.isNotEmpty() } ?: BuildConfig.ONEDRIVE_CLIENT_ID.trim()

    fun isValidClientId(id: String) = Regex("^[0-9a-fA-F]{8}-([0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}$").matches(id.trim())

    fun setClientId(c: Context, id: String) {
        prefs(c).edit().putString("client_id", id.trim()).apply()
        refreshAccount(c)
    }

    /** Relit l'état du compte et le cache des photos (à l'ouverture de l'écran). */
    fun refreshAccount(c: Context) {
        val p = prefs(c)
        _account.value = when {
            clientId(c).isEmpty() -> Account.NotConfigured
            p.getString("refresh_token", null) == null -> Account.SignedOut
            else -> Account.SignedIn(p.getString("name", null) ?: "OneDrive")
        }
        if (_photos.value == null) scope.launch { _photos.value = loadCache(c) }
    }

    // ---------- Connexion ----------

    private val _connecting = MutableStateFlow(false)
    /** Échange du code de connexion en cours (après la page Microsoft). */
    val connecting: StateFlow<Boolean> = _connecting.asStateFlow()

    /** Adresse de la page de connexion Microsoft (nouveau défi PKCE à chaque appel). */
    fun authorizationUrl(context: Context): String {
        val verifier = randomString(64)
        val state = randomString(24)
        prefs(context).edit().putString("pkce_verifier", verifier).putString("pkce_state", state).apply()
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP,
        )
        val url = Uri.parse("$AUTHORITY/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId(context))
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("response_mode", "query")
            .appendQueryParameter("scope", SCOPES)
            .appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .build()
        return url.toString()
    }

    /** Retour de la page de connexion : échange le code contre les jetons, puis synchronise. */
    fun handleRedirect(context: Context, uri: Uri) {
        val c = context.applicationContext
        val p = prefs(c)
        val error = uri.getQueryParameter("error")
        val code = uri.getQueryParameter("code")
        val verifier = p.getString("pkce_verifier", null)
        if (error != null || code == null || verifier == null || uri.getQueryParameter("state") != p.getString("pkce_state", null)) {
            val reason = uri.getQueryParameter("error_description")?.substringBefore("\r")?.substringBefore("\n")
            if (error != "access_denied") OperationManager.post("Connexion OneDrive impossible" + (reason?.let { " : $it" } ?: ""))
            return
        }
        p.edit().remove("pkce_verifier").remove("pkce_state").apply()
        _connecting.value = true
        scope.launch {
            runCatching {
                saveTokens(c, postForm("$AUTHORITY/token", mapOf(
                    "client_id" to clientId(c),
                    "grant_type" to "authorization_code",
                    "code" to code,
                    "redirect_uri" to REDIRECT_URI,
                    "code_verifier" to verifier,
                    "scope" to SCOPES,
                )))
                val drive = JSONObject(get("$GRAPH/me/drive?\$select=owner", accessToken(c) ?: throw IOException("jeton absent")))
                val name = drive.optJSONObject("owner")?.optJSONObject("user")?.optString("displayName").orEmpty().ifBlank { "OneDrive" }
                p.edit().putString("name", name).apply()
                // Nouveau compte : on repart d'une liste vide.
                clearCache(c)
                _photos.value = emptyList()
                _account.value = Account.SignedIn(name)
                startSync(c)
            }.onFailure { OperationManager.post("Connexion OneDrive impossible : ${it.message ?: it.javaClass.simpleName}") }
            _connecting.value = false
        }
    }

    fun signOut(context: Context) {
        syncJob?.cancel()
        val c = context.applicationContext
        prefs(c).edit().remove("refresh_token").remove("access_token").remove("expires").remove("name").remove("delta").apply()
        clearCache(c)
        _token.value = null
        _photos.value = emptyList()
        _sync.value = Sync()
        _account.value = if (clientId(c).isEmpty()) Account.NotConfigured else Account.SignedOut
        runCatching { thumbnailLoader?.diskCache?.clear(); thumbnailLoader?.memoryCache?.clear() }
    }

    /** Jeton d'accès valide (renouvelé s'il expire dans moins de 5 minutes), ou null si déconnecté. */
    suspend fun accessToken(context: Context, forceRefresh: Boolean = false): String? = tokenLock.withLock {
        val c = context.applicationContext
        val p = prefs(c)
        val current = p.getString("access_token", null)
        if (!forceRefresh && current != null && p.getLong("expires", 0) > System.currentTimeMillis() + 5 * 60_000) {
            _token.value = current
            return current
        }
        val refresh = p.getString("refresh_token", null) ?: return null
        val json = try {
            postForm("$AUTHORITY/token", mapOf(
                "client_id" to clientId(c),
                "grant_type" to "refresh_token",
                "refresh_token" to refresh,
                "scope" to SCOPES,
            ))
        } catch (e: HttpError) {
            // Autorisation révoquée ou expirée : il faut se reconnecter.
            if (e.code == 400 || e.code == 401) {
                p.edit().remove("refresh_token").remove("access_token").apply()
                _account.value = Account.SignedOut
                _token.value = null
                return null
            }
            throw e
        }
        saveTokens(c, json)
        p.getString("access_token", null)
    }

    private fun saveTokens(c: Context, json: JSONObject) {
        val access = json.getString("access_token")
        val editor = prefs(c).edit()
            .putString("access_token", access)
            .putLong("expires", System.currentTimeMillis() + json.optLong("expires_in", 3600) * 1000)
        // Le serveur peut renvoyer un nouveau jeton de renouvellement : on garde toujours le dernier.
        json.optString("refresh_token").takeIf { it.isNotEmpty() }?.let { editor.putString("refresh_token", it) }
        editor.apply()
        _token.value = access
    }

    // ---------- Liste des photos ----------

    /** Met à jour la liste : parcours complet la première fois, puis seulement les changements. */
    fun startSync(context: Context) {
        if (syncJob?.isActive == true) return
        val c = context.applicationContext
        syncJob = scope.launch {
            _sync.value = Sync(running = true, found = _photos.value?.size ?: 0)
            try {
                val known = LinkedHashMap<String, Photo>()
                (_photos.value ?: loadCache(c)).forEach { known[it.id] = it }
                var deltaLink = prefs(c).getString("delta", null)
                if (deltaLink == null) known.clear()
                var url = deltaLink ?: "$GRAPH/me/drive/root/delta?\$select=$SELECT&\$top=500"
                var pages = 0
                while (true) {
                    val body = try {
                        getWithRetry(c, url)
                    } catch (e: HttpError) {
                        if (e.code == 410 && deltaLink != null) {
                            // Le serveur demande une resynchronisation complète.
                            deltaLink = null
                            known.clear()
                            url = "$GRAPH/me/drive/root/delta?\$select=$SELECT&\$top=500"
                            continue
                        }
                        throw e
                    }
                    val json = JSONObject(body)
                    applyDelta(json.optJSONArray("value"), known)
                    pages++
                    _sync.value = Sync(running = true, found = known.size)
                    if (pages % 5 == 0) _photos.value = sorted(known.values)
                    val next = json.optString("@odata.nextLink")
                    if (next.isNotEmpty()) { url = next; continue }
                    val list = sorted(known.values)
                    _photos.value = list
                    saveCache(c, list)
                    json.optString("@odata.deltaLink").takeIf { it.isNotEmpty() }?.let { prefs(c).edit().putString("delta", it).apply() }
                    break
                }
                _sync.value = Sync(running = false, found = known.size)
            } catch (e: kotlinx.coroutines.CancellationException) {
                _sync.value = Sync()
                throw e
            } catch (e: Exception) {
                val msg = when {
                    e is NotSignedIn -> null
                    e is HttpError -> "Erreur OneDrive (${e.code})"
                    e is IOException -> "Pas de connexion à OneDrive"
                    else -> e.message ?: e.javaClass.simpleName
                }
                _sync.value = Sync(running = false, found = _photos.value?.size ?: 0, error = msg)
            }
        }
    }

    internal fun applyDelta(items: JSONArray?, known: MutableMap<String, Photo>) {
        if (items == null) return
        for (i in 0 until items.length()) {
            val o = items.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isEmpty()) continue
            if (o.has("deleted")) { known.remove(id); continue }
            val photo = parsePhoto(o)
            if (photo != null) known[id] = photo else known.remove(id)
        }
    }

    /** Élément Graph → photo, ou null si ce n'est pas une image. */
    internal fun parsePhoto(o: JSONObject): Photo? {
        val file = o.optJSONObject("file") ?: return null
        val mime = file.optString("mimeType")
        val isImage = mime.startsWith("image/") || o.has("image") || o.has("photo")
        if (!isImage) return null
        val image = o.optJSONObject("image")
        val taken = o.optJSONObject("photo")?.optString("takenDateTime")
        val created = o.optJSONObject("fileSystemInfo")?.optString("createdDateTime")
        val date = listOf(taken, created, o.optString("createdDateTime"), o.optString("lastModifiedDateTime"))
            .firstNotNullOfOrNull { s -> s?.takeIf { it.isNotEmpty() }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } }
            ?: 0L
        return Photo(
            id = o.getString("id"),
            name = o.optString("name"),
            size = o.optLong("size"),
            date = date,
            width = image?.optInt("width") ?: 0,
            height = image?.optInt("height") ?: 0,
        )
    }

    private fun sorted(items: Collection<Photo>) = items.sortedWith(compareByDescending<Photo> { it.date }.thenBy { it.name })

    private fun cacheFile(c: Context) = File(c.filesDir, "onedrive/photos.json")

    private fun saveCache(c: Context, list: List<Photo>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONArray().put(p.id).put(p.name).put(p.size).put(p.date).put(p.width).put(p.height))
        }
        val f = cacheFile(c)
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(f)
    }

    private fun loadCache(c: Context): List<Photo> = runCatching {
        val arr = JSONArray(cacheFile(c).readText())
        List(arr.length()) { i ->
            val a = arr.getJSONArray(i)
            Photo(a.getString(0), a.getString(1), a.getLong(2), a.getLong(3), a.optInt(4), a.optInt(5))
        }
    }.getOrDefault(emptyList())

    private fun clearCache(c: Context) {
        cacheFile(c).delete()
        prefs(c).edit().remove("delta").apply()
    }

    // ---------- Images ----------

    /** Vignette : small (~96 px), medium (~176 px) ou large (~800 px). */
    fun thumbnailUrl(id: String, size: String = "medium") = "$GRAPH/me/drive/items/$id/thumbnails/0/$size/content"

    /** Fichier d'origine (redirection vers une adresse de téléchargement temporaire). */
    fun contentUrl(id: String) = "$GRAPH/me/drive/items/$id/content"

    @Volatile private var thumbnailLoader: ImageLoader? = null

    /** Chargeur d'images dédié : les vignettes OneDrive restent en cache même si le serveur dit le contraire. */
    fun imageLoader(context: Context): ImageLoader = thumbnailLoader ?: synchronized(this) {
        thumbnailLoader ?: ImageLoader.Builder(context.applicationContext)
            .respectCacheHeaders(false)
            .memoryCache { MemoryCache.Builder(context.applicationContext).maxSizePercent(0.2).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(context.applicationContext.cacheDir, "onedrive_thumbs"))
                    .maxSizeBytes(300L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()
            .also { thumbnailLoader = it }
    }

    // ---------- Téléchargement ----------

    fun downloadDir(): File = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "OneDrive")

    /** Télécharge les photos dans Images/OneDrive (date d'origine conservée). */
    fun download(context: Context, photos: List<Photo>, dir: File = downloadDir(), onDone: (List<File>) -> Unit = {}) {
        val c = context.applicationContext
        scope.launch {
            OperationManager.post(if (photos.size == 1) "Téléchargement de « ${photos[0].name} »…" else "Téléchargement de ${photos.size} photos…")
            val done = mutableListOf<File>()
            var failed = 0
            for (photo in photos) {
                runCatching { done += downloadOne(c, photo, dir) }.onFailure { failed++ }
            }
            if (done.isNotEmpty()) MediaScannerConnection.scanFile(c, done.map { it.path }.toTypedArray(), null, null)
            OperationManager.notifyChanged()
            OperationManager.post(
                when {
                    failed == 0 && done.size == 1 -> "Enregistrée dans ${dir.name} : ${done[0].name}"
                    failed == 0 -> "${done.size} photos enregistrées dans Images/${dir.name}"
                    else -> "${done.size} enregistrée(s), $failed échec(s)"
                }
            )
            if (done.isNotEmpty()) withContext(Dispatchers.Main) { onDone(done) }
        }
    }

    /** Copie temporaire (cache) d'une photo, pour la partager ou l'ouvrir avec une autre appli. */
    suspend fun downloadToCache(context: Context, photo: Photo): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "onedrive_share").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L }?.forEach { it.delete() }
        val target = File(dir, photo.name.ifBlank { "photo.jpg" })
        if (target.length() == photo.size && photo.size > 0) target else downloadTo(context, photo, target)
    }

    private suspend fun downloadOne(c: Context, photo: Photo, dir: File): File {
        dir.mkdirs()
        val existing = File(dir, photo.name)
        if (existing.isFile && existing.length() == photo.size) return existing
        return downloadTo(c, photo, FileOps.uniqueFile(dir, photo.name.ifBlank { "photo.jpg" }))
    }

    private suspend fun downloadTo(c: Context, photo: Photo, target: File): File {
        val token = accessToken(c) ?: throw NotSignedIn()
        // Graph répond par une redirection vers une adresse pré-authentifiée : on la suit sans le jeton.
        var conn = URL(contentUrl(photo.id)).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.setRequestProperty("Authorization", "Bearer $token")
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        var hops = 0
        while (conn.responseCode in 300..399 && hops++ < 5) {
            val next = conn.getHeaderField("Location") ?: break
            conn.disconnect()
            conn = URL(URL(conn.url, next).toString()).openConnection() as HttpURLConnection
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
        }
        if (conn.responseCode !in 200..299) throw HttpError(conn.responseCode)
        val tmp = File(target.parentFile, ".${target.name}.part")
        try {
            conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it, 64 * 1024) } }
            if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true); tmp.delete() }
        } finally {
            tmp.delete()
            conn.disconnect()
        }
        if (photo.date > 0) target.setLastModified(photo.date)
        return target
    }

    // ---------- HTTP ----------

    class HttpError(val code: Int, message: String? = null) : IOException("HTTP $code" + (message?.let { " : $it" } ?: ""))
    class NotSignedIn : IOException("Non connecté")

    /** GET Graph avec renouvellement du jeton (401) et attente si le serveur limite (429/503). */
    private suspend fun getWithRetry(c: Context, url: String): String {
        var attempt = 0
        var force = false
        while (true) {
            val token = accessToken(c, force) ?: throw NotSignedIn()
            try {
                return get(url, token)
            } catch (e: HttpError) {
                attempt++
                when {
                    e.code == 401 && !force -> force = true
                    (e.code == 429 || e.code >= 500) && attempt < 5 -> delay(2000L * attempt)
                    else -> throw e
                }
            }
        }
    }

    private fun get(url: String, token: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            val code = conn.responseCode
            if (code !in 200..299) throw HttpError(code, conn.errorStream?.bufferedReader()?.use { it.readText() }?.take(300))
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun postForm(url: String, fields: Map<String, String>): JSONObject {
        val body = fields.entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.connectTimeout = 20_000
            conn.readTimeout = 30_000
            conn.outputStream.use { it.write(body.toByteArray()) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }
                val desc = err?.let { runCatching { JSONObject(it).optString("error_description") }.getOrNull() }
                throw HttpError(code, desc?.substringBefore("\r")?.substringBefore("\n"))
            }
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    private fun randomString(bytes: Int): String {
        val b = ByteArray(bytes).also { SecureRandom().nextBytes(it) }
        return Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }
}
