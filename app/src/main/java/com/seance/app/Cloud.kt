package com.seance.app

import android.accounts.AccountManager
import android.app.PendingIntent
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Synchronisation par un fichier du Google Drive de l'utilisateur. */
object Cloud {
    data class Code(val code: String, val url: String) { val link get() = "$url?user_code=$code" }
    data class State(val linked: Boolean = false, val ask: PendingIntent? = null, val code: Code? = null, val busy: Boolean = false, val last: Long = 0, val error: String? = null, val nothing: Boolean = false)
    val state = MutableStateFlow(State())
    /** Faux sur les appareils sans services Google : l'association passe alors par un code. */
    val services by lazy { GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(Repo.context()) == ConnectionResult.SUCCESS }
    val coded get() = BuildConfig.GOOGLE_ID.isNotEmpty() && BuildConfig.GOOGLE_SECRET.isNotEmpty()
    val ready get() = services || coded
    /** « compte » : services Google ; « g » : association par code. Jamais les deux. */
    private fun known() = ready && (Repo.secret("compte") != null || Repo.secret("g") != null)

    private const val SCOPE = "https://www.googleapis.com/auth/drive.file"
    private const val FILES = "https://www.googleapis.com/drive/v3/files"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
    private const val NAME = "seance-synchro.json"
    /** Un jeton vit une heure. */
    private const val KEEP = 50 * 60_000L
    private val http by lazy { Repo.http.newBuilder().callTimeout(40, TimeUnit.SECONDS).build() }
    private val lock = Mutex()
    private var access: Pair<String, Long>? = null
    private var asking: Job? = null
    private var pushing: Job? = null
    private var pushAt = 0L
    private var loop: Job? = null
    /** Empreinte du dernier fichier fusionné, pour ne rien télécharger quand rien n'a bougé. */
    private var seen = ""
    @Volatile private var dirty = true

    fun init() { state.value = State(linked = known()) }

    private class Refused(val code: Int, val reason: String) : java.io.IOException(tr(R.string.g_error, code))
    private fun call(r: Request): String = http.newCall(r).execute().use { a ->
        val t = a.body?.string().orEmpty()
        if (!a.isSuccessful) throw Refused(a.code, runCatching { JSONObject(t).let { it.optJSONObject("error")?.optString("status") ?: it.optString("error") } }.getOrDefault(""))
        t
    }

    private fun form(url: String, vararg f: Pair<String, String>) = JSONObject(call(Request.Builder().url(url).post(FormBody.Builder().apply { f.forEach { add(it.first, it.second) } }.build()).build()))

    // --- Association : la fenêtre Google de l'appareil. Google reconnaît Séance à son nom et à sa signature.

    private val client by lazy { Identity.getAuthorizationClient(Repo.context()) }
    private suspend fun <T> google(t: () -> Task<T>): T = withContext(Dispatchers.IO) {
        try { Tasks.await(t(), 40, TimeUnit.SECONDS) }
        catch (e: java.util.concurrent.ExecutionException) { throw reason(e.cause ?: e) }
        catch (e: java.util.concurrent.TimeoutException) { throw UserError(tr(R.string.g_slow)) }
    }
    /** Ces services refusent Séance : certaines TV répondent INVALID_SCOPE à toute demande. */
    private class Unfit : Exception()
    private fun reason(e: Throwable): Throwable = if (e !is ApiException) e else if (coded && e.statusCode in listOf(CommonStatusCodes.INTERNAL_ERROR, CommonStatusCodes.DEVELOPER_ERROR)) Unfit() else UserError(when (e.statusCode) {
        CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT -> tr(R.string.g_offline)
        CommonStatusCodes.CANCELED -> tr(R.string.g_cancelled)
        CommonStatusCodes.DEVELOPER_ERROR -> tr(R.string.g_unknown_copy)
        else -> tr(R.string.g_refused, e.statusCode)
    })
    private fun request(mail: String) = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).setAccount(android.accounts.Account(mail, "com.google")).build()

    /** Le compte est choisi avec la fenêtre d'Android : celle de Google échoue sur TV (INVALID_SCOPE sur « profile »). */
    fun chooser(): Intent = AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null)
    private var chosen = ""

    fun connect(mail: String?) {
        if (mail == null || !services || asking?.isActive == true) return
        asking = Repo.scope.launch {
            chosen = mail
            state.value = State(busy = true)
            attempt {
                val r = google { client.authorize(request(mail)) }
                if (r.hasResolution()) state.value = State(busy = true, ask = r.pendingIntent) else link(r)
            }
        }
    }
    /** La fenêtre est affichée : ne pas la rouvrir si l'écran est redessiné. */
    fun shown() { state.value = state.value.copy(ask = null) }
    fun answer(data: Intent?) {
        asking?.cancel()
        asking = Repo.scope.launch {
            state.value = State(busy = true)
            attempt { link(try { client.getAuthorizationResultFromIntent(data) } catch (e: ApiException) { throw reason(e) }) }
        }
    }
    private suspend fun attempt(f: suspend () -> Unit) = try { f() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Unfit) { code() }
        catch (e: Exception) { state.value = State(error = Repo.friendly(e)) }

    fun byCode() { if (coded && asking?.isActive != true) asking = Repo.scope.launch { code() } }
    fun cancel() { asking?.cancel(); state.value = State(linked = known()) }

    /** Secours : un code à saisir sur un autre écran. */
    private suspend fun code() {
        state.value = State(busy = true)
        try {
            val d = withContext(Dispatchers.IO) { form("https://oauth2.googleapis.com/device/code", "client_id" to BuildConfig.GOOGLE_ID, "scope" to SCOPE) }
            state.value = State(code = Code(d.getString("user_code"), d.getString("verification_url")))
            val end = System.currentTimeMillis() + d.getLong("expires_in") * 1000
            var wait = d.optLong("interval", 5)
            while (true) {
                delay(wait * 1000)
                if (System.currentTimeMillis() > end) throw UserError(tr(R.string.g_expired))
                val t = try {
                    withContext(Dispatchers.IO) { form("https://oauth2.googleapis.com/token", "client_id" to BuildConfig.GOOGLE_ID, "client_secret" to BuildConfig.GOOGLE_SECRET, "device_code" to d.getString("device_code"), "grant_type" to "urn:ietf:params:oauth:grant-type:device_code") }
                } catch (e: Refused) {
                    when (e.reason) { "authorization_pending" -> continue; "slow_down" -> { wait += 5; continue }; "access_denied" -> throw UserError(tr(R.string.g_denied)); else -> throw e }
                } catch (e: java.io.IOException) { continue }
                if (SCOPE !in t.optString("scope")) throw UserError(tr(R.string.g_unticked))
                Repo.secret("compte", null); Repo.secret("g", t.getString("refresh_token"))
                linked(t.getString("access_token"), (t.getLong("expires_in") - 60) * 1000)
                return
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { state.value = State(error = Repo.friendly(e)) }
    }
    private suspend fun linked(t: String, life: Long) {
        access = t to System.currentTimeMillis() + life
        seen = ""; dirty = true
        state.value = State(linked = true)
        sync()
    }

    private suspend fun link(r: AuthorizationResult) {
        val t = r.accessToken
        if (t == null || chosen.isEmpty()) throw UserError(tr(R.string.g_no_access))
        if (SCOPE !in r.grantedScopes) throw UserError(tr(R.string.g_not_accepted))
        // Retenu sur l'appareil seulement, pour garder le même compte quand il y en a plusieurs.
        Repo.secret("g", null); Repo.secret("compte", chosen)
        linked(t, KEEP)
    }
    /** N'oublie que cet appareil : les autres restent associés. */
    fun disconnect() { asking?.cancel(); pushing?.cancel(); Repo.secret("compte", null); Repo.secret("g", null); access = null; seen = ""; state.value = State() }

    private suspend fun token(): String {
        access?.let { if (System.currentTimeMillis() < it.second) return it.first }
        Repo.secret("g")?.let { g ->
            val t = try { withContext(Dispatchers.IO) { form("https://oauth2.googleapis.com/token", "client_id" to BuildConfig.GOOGLE_ID, "client_secret" to BuildConfig.GOOGLE_SECRET, "refresh_token" to g, "grant_type" to "refresh_token") } }
            catch (e: Refused) { if (e.reason == "invalid_grant") { Repo.secret("g", null); state.value = State(); throw UserError(tr(R.string.g_withdrawn)) }; throw e }
            access = t.getString("access_token") to System.currentTimeMillis() + (t.getLong("expires_in") - 60) * 1000
            return access!!.first
        }
        val mail = Repo.secret("compte") ?: throw UserError(tr(R.string.g_unlinked))
        val r = try { google { client.authorize(request(mail)) } } catch (e: Unfit) { throw UserError(tr(R.string.g_unfit)) }
        val t = r.accessToken
        if (r.hasResolution() || t == null) { Repo.secret("compte", null); state.value = State(); throw UserError(tr(R.string.g_withdrawn)) }
        access = t to System.currentTimeMillis() + KEEP
        return t
    }
    /** Jeton refusé : Google en garde une copie, qu'il faut lui faire oublier avant d'en redemander un. */
    private suspend fun renew() { access?.let { a -> if (Repo.secret("compte") != null) google { client.clearToken(ClearTokenRequest.builder().setToken(a.first).build()) } }; access = null }

    // --- Échanges

    /** Une modification locale part après quelques secondes ; la position de lecture, au plus une fois par minute. */
    fun changed(k: String) {
        dirty = true
        if (!state.value.linked) return
        val at = System.currentTimeMillis() + if (k.startsWith("p:")) 60_000 else 4_000
        Repo.scope.launch {
            if (pushing?.isActive == true && pushAt <= at) return@launch
            pushing?.cancel(); pushAt = at
            pushing = Repo.scope.launch { delay((at - System.currentTimeMillis()).coerceAtLeast(0)); withContext(NonCancellable) { sync() } }
        }
    }
    fun start() {
        loop?.cancel()
        loop = Repo.scope.launch { while (isActive) { if (state.value.linked) sync(); delay(60_000) } }
    }
    fun stop() { loop?.cancel(); if (dirty && state.value.linked) Repo.scope.launch { sync() } }

    private fun account(a: Account): String {
        val u = a.server.toHttpUrlOrNull()
        val id = if (a.isM3u) a.m3u else "${u?.host}/${a.user}"
        return java.security.MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }

    suspend fun sync() {
        if (!state.value.linked) return
        lock.withLock {
            if (!state.value.linked) return
            state.value = state.value.copy(busy = true)
            try {
                val before = Repo.account.value
                val got = withContext(Dispatchers.IO) { try { exchange() } catch (e: Refused) { if (e.code != 401) throw e; renew(); exchange() } }
                if (got.any { it.startsWith("a:") }) { Addons.forget(); Addons.reload() }
                if (got.any { it.startsWith("h:") }) Repo.catalogChanged()
                if (got.isNotEmpty()) Repo.touch()
                val none = Repo.account.value == null
                if (!none && Repo.account.value != before) { Addons.forget(); Addons.reload(); Repo.sync() }
                state.value = state.value.copy(busy = false, last = System.currentTimeMillis(), error = null, nothing = none)
            } catch (e: kotlinx.coroutines.CancellationException) { state.value = state.value.copy(busy = false); throw e
            } catch (e: Exception) { state.value = state.value.copy(busy = false, error = Repo.friendly(e)) }
        }
    }

    private suspend fun exchange(): Set<String> {
        val auth = "Bearer " + token()
        val before = Repo.account.value
        val l = JSONObject(call(Request.Builder().header("Authorization", auth).url(FILES.toHttpUrl().newBuilder().addQueryParameter("spaces", "drive").addQueryParameter("q", "name='$NAME' and trashed=false").addQueryParameter("orderBy", "createdTime").addQueryParameter("fields", "files(id,md5Checksum)").build()).build())).getJSONArray("files")
        val files = (0 until l.length()).map { l.getJSONObject(it).let { f -> f.getString("id") to f.optString("md5Checksum") } }
        if (before != null && !dirty && files.size == 1 && files[0].second == seen) return emptySet()
        // Un changement fait pendant l'échange repassera au prochain tour.
        dirty = false
        try {
            var remote = Doc()
            // Deux appareils associés au même instant peuvent avoir créé chacun leur fichier.
            for (f in files) remote = Doc.merge(remote, Doc.parse(call(Request.Builder().header("Authorization", auth).url("$FILES/${f.first}?alt=media").build())))
            if (Repo.account.value != before) return emptySet()
            // Sur un appareil neuf, le compte est restauré avant de reprendre ce qui lui est propre.
            Repo.restore(remote.common)
            // Sans compte, rien à reprendre ni à envoyer : la sauvegarde reste telle quelle.
            val a = Repo.account.value ?: return emptySet()
            val h = account(a)
            val local = Repo.io { journal() }.filterKeys { !Settings.mine(it) }
            val mine = Doc(local.filterKeys(Doc::shared) + Repo.settings(), mapOf(h to local.filterKeys { !Doc.shared(it) }))
            val all = Doc.merge(mine, remote)
            val news = (Doc.missing(mine.common, all.common) + Doc.missing(mine.accounts.getValue(h), all.accounts[h].orEmpty())).filterKeys { !Settings.mine(it) }
            if (Repo.account.value != a) return emptySet()
            if (news.isNotEmpty()) Repo.io { apply(news) }
            seen = if (files.size == 1 && all.same(remote)) files[0].second else {
                val body = all.json().toRequestBody("application/json; charset=utf-8".toMediaType())
                val r = if (files.isEmpty()) Request.Builder().url("$UPLOAD?uploadType=multipart&fields=md5Checksum").post(MultipartBody.Builder().setType("multipart/related".toMediaType())
                    .addPart(JSONObject().put("name", NAME).toString().toRequestBody("application/json; charset=utf-8".toMediaType())).addPart(body).build())
                else Request.Builder().url("$UPLOAD/${files[0].first}?uploadType=media&fields=md5Checksum").patch(body)
                val md5 = JSONObject(call(r.header("Authorization", auth).build())).optString("md5Checksum")
                files.drop(1).forEach { f -> runCatching { call(Request.Builder().header("Authorization", auth).url("$FILES/${f.first}").delete().build()) } }
                md5
            }
            return news.keys
        } catch (e: Throwable) { dirty = true; throw e }
    }
}
