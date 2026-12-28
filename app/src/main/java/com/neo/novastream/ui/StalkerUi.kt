package com.neo.novastream.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neo.novastream.data.AccountInfo
import com.neo.novastream.data.AdultFilter
import com.neo.novastream.data.Catalog
import com.neo.novastream.data.Category
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Crypto
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.Profile
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.StalkerPortal
import com.neo.novastream.data.StreamItem
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Stalker / Ministra (MAG portal) wiring (audit P2 integration).
 *
 * Credentials: the MAC is stored only AES-GCM encrypted in
 * [Profile.stalkerMacEnc]; the handshake token lives in this
 * in-memory session only — never persisted, never logged, and
 * request descriptors (which carry MAC/token headers) are never
 * logged either. Playable create_link URLs are resolved at play
 * time and never persisted (directUrl stays empty).
 *
 * Integration APIs for AppViewModel (not edited here):
 *  - catalog load: [StalkerIntegration.fetchCatalog]
 *  - play/zap: [StalkerIntegration.resolvePlayRequest] /
 *    [StalkerIntegration.resolveUrl]
 *  - EPG: [StalkerIntegration.shortEpg]
 *  - test/health: [StalkerIntegration.testProfile]
 */
class StalkerException(message: String) : Exception(message)

class StalkerClient(
    private val portalUrl: String,
    mac: String,
) {
    private val mac: String = StalkerPortal.normalizeMac(mac)
        ?: throw StalkerException("Enter a valid MAC address.")
    private val mutex = Mutex()
    // P3: written under mutex, read outside it in call() —
    // volatile so a re-handshake is never read stale/torn.
    @Volatile private var endpoint: String = ""
    @Volatile private var token: String = ""

    // P3: shared client; per-profile clients leaked pools.
    private val http = sharedHttp

    /** Headers playback/capture should send with a created link. */
    fun playHeaders(): Map<String, String> {
        val descriptor = StalkerPortal.handshakeRequest(
            endpoint.ifBlank { "http://portal.invalid" }, mac,
        ) ?: return emptyMap()
        return mapOf(
            "User-Agent" to descriptor.headers.getValue("User-Agent"),
            "X-User-Agent" to
                descriptor.headers.getValue("X-User-Agent"),
        )
    }

    private suspend fun call(
        build: (endpoint: String, token: String) ->
            StalkerPortal.Request?,
    ): kotlinx.serialization.json.JsonObject? {
        ensureSession()
        var result = execute(build(endpoint, token))
        if (result.second == StalkerPortal.PortalError.TOKEN_EXPIRED) {
            // One re-handshake, then the same call once more.
            token = ""
            ensureSession(force = true)
            result = execute(build(endpoint, token))
        }
        return when (result.second) {
            StalkerPortal.PortalError.NONE -> result.first
            StalkerPortal.PortalError.AUTH_FAILED -> throw
                StalkerException(
                    "The portal refused this MAC address.",
                )
            StalkerPortal.PortalError.TOKEN_EXPIRED -> throw
                StalkerException(
                    "The portal session expired. Try again.",
                )
            StalkerPortal.PortalError.BAD_RESPONSE -> throw
                StalkerException(
                    "The portal sent an unexpected reply.",
                )
        }
    }

    private suspend fun ensureSession(force: Boolean = false) {
        if (!force && endpoint.isNotBlank() && token.isNotBlank()) {
            return
        }
        mutex.withLock {
            if (!force && endpoint.isNotBlank() &&
                token.isNotBlank()
            ) {
                return
            }
            val candidates =
                StalkerPortal.endpointCandidates(portalUrl)
            if (candidates.isEmpty()) {
                throw StalkerException(
                    "Enter the portal address starting with " +
                        "http:// or https://",
                )
            }
            var lastError: StalkerPortal.PortalError? = null
            for (candidate in candidates) {
                val (js, error) = execute(
                    StalkerPortal.handshakeRequest(candidate, mac),
                )
                val fresh = StalkerPortal.parseToken(js)
                if (error == StalkerPortal.PortalError.NONE &&
                    fresh.isNotBlank()
                ) {
                    endpoint = candidate
                    token = fresh
                    return
                }
                lastError = error
                if (error ==
                    StalkerPortal.PortalError.AUTH_FAILED
                ) {
                    break
                }
            }
            throw StalkerException(
                if (lastError ==
                    StalkerPortal.PortalError.AUTH_FAILED
                ) {
                    "The portal refused this MAC address."
                } else {
                    "Could not reach the portal. Check the " +
                        "address and try again."
                },
            )
        }
    }

    private suspend fun execute(
        descriptor: StalkerPortal.Request?,
    ): Pair<kotlinx.serialization.json.JsonObject?,
        StalkerPortal.PortalError> {
        if (descriptor == null) {
            return null to StalkerPortal.PortalError.BAD_RESPONSE
        }
        val body = withContext(Dispatchers.IO) {
            val builder = Request.Builder().url(descriptor.url)
            descriptor.headers.forEach { (name, value) ->
                builder.header(name, value)
            }
            val call = http.newCall(builder.build())
            // P3: coroutine cancellation cancels the HTTP call,
            // not just the wait for it.
            val job = kotlinx.coroutines.currentCoroutineContext()[
                kotlinx.coroutines.Job
            ]
            val registration = job?.invokeOnCompletion { cause ->
                if (cause != null) call.cancel()
            }
            try {
                call.execute().use { reply ->
                    val source = reply.body?.source()
                        ?: return@use ""
                    // Bounded read: a portal reply is JSON, never
                    // tens of megabytes of channels we can use.
                    source.request(MAX_BODY_BYTES)
                    if (source.buffer.size > MAX_BODY_BYTES) {
                        throw StalkerException(
                            "The portal reply was too large.",
                        )
                    }
                    source.buffer.readUtf8()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: StalkerException) {
                throw e
            } catch (_: Exception) {
                // No URL/header detail: it carries credentials.
                throw StalkerException(
                    "Could not reach the portal. Check the " +
                        "address and try again.",
                )
            } finally {
                registration?.dispose()
            }
        }
        return StalkerPortal.parseEnvelope(body)
    }

    suspend fun profile(): StalkerPortal.StalkerProfile? =
        StalkerPortal.parseProfile(
            call { ep, tok ->
                StalkerPortal.profileRequest(ep, mac, tok)
            },
        )

    suspend fun catalog(): Catalog {
        val account = runCatching { profile() }
            .recoverCatching {
                if (it is CancellationException) throw it
                null
            }.getOrNull()
        val genres = runCatching {
            StalkerPortal.parseGenres(
                call { ep, tok ->
                    StalkerPortal.genresRequest(ep, mac, tok)
                },
            )
        }.recoverCatching {
            if (it is CancellationException) throw it
            emptyList()
        }.getOrDefault(emptyList())
        val channels = StalkerPortal.parseChannels(
            call { ep, tok ->
                StalkerPortal.channelsRequest(ep, mac, tok)
            },
        )
        if (channels.isEmpty()) {
            throw StalkerException(
                "The portal returned no channels for this MAC.",
            )
        }
        val genreNames = genres.associate { it.id to it.name }
        val categories = channels.map { it.genreId }
            .filter { it.isNotBlank() }
            .distinct()
            .map { id ->
                Category(
                    id = id,
                    name = genreNames[id]?.ifBlank { id } ?: id,
                    type = ContentType.LIVE,
                )
            }
            .sortedBy { com.neo.novastream.data.CatalogQuery.nameSortKey(it.name) }
        val live = channels.map { channel ->
            channel.toStreamItem().copy(
                // cmd rides encrypted at rest via Store; the
                // created link itself is never persisted.
                stalkerCmd = channel.cmd,
                isAdult = AdultFilter.isAdult(channel.name) ||
                    AdultFilter.isAdultCategory(
                        genreNames[channel.genreId].orEmpty(),
                    ),
            )
        }
        return Catalog(
            liveCategories = categories,
            live = live,
            account = account?.let {
                AccountInfo(
                    status = it.status,
                    expDate = it.expiryEpochSec,
                )
            },
            fetchedAt = System.currentTimeMillis(),
        )
    }

    /** Exchange a channel cmd for a playable link, play-time only. */
    suspend fun createLink(cmd: String): String {
        val url = StalkerPortal.parseCreatedLink(
            call { ep, tok ->
                StalkerPortal.createLinkRequest(ep, mac, tok, cmd)
            },
        )
        if (url.isBlank()) {
            throw StalkerException(
                "The portal did not return a playable link.",
            )
        }
        return url
    }

    suspend fun shortEpg(channelId: String): List<EpgProgram> =
        StalkerPortal.parseShortEpg(
            call { ep, tok ->
                StalkerPortal.shortEpgRequest(
                    ep, mac, tok, channelId,
                )
            },
        )

    private companion object {
        const val MAX_BODY_BYTES = 32L * 1024 * 1024
        private val sharedHttp = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}

object StalkerIntegration {

    // In-memory sessions only, keyed by profile; the fingerprint
    // (hash, never the MAC) invalidates a session when the
    // portal/MAC changes. Tokens die with the process.
    private val sessions =
        HashMap<String, Pair<String, StalkerClient>>()

    fun macFor(profile: Profile): String =
        Crypto.decrypt(profile.stalkerMacEnc)

    fun maskedMacFor(profile: Profile): String =
        StalkerPortal.maskedMac(macFor(profile))

    fun clientFor(profile: Profile): StalkerClient {
        val mac = macFor(profile)
        val fingerprint = Crypto.sha256(
            profile.server.trim() + "|" +
                StalkerPortal.normalizeMac(mac).orEmpty(),
        )
        synchronized(sessions) {
            val existing = sessions[profile.id]
            if (existing != null && existing.first == fingerprint) {
                return existing.second
            }
            val client = StalkerClient(profile.server, mac)
            sessions[profile.id] = fingerprint to client
            return client
        }
    }

    fun forgetSession(profileId: String) {
        synchronized(sessions) { sessions.remove(profileId) }
    }

    suspend fun testProfile(
        portalUrl: String,
        mac: String,
    ): StalkerPortal.StalkerProfile? =
        StalkerClient(portalUrl, mac).profile()

    suspend fun fetchCatalog(profile: Profile): Catalog =
        clientFor(profile).catalog()

    suspend fun shortEpg(
        profile: Profile,
        item: StreamItem,
    ): List<EpgProgram> = clientFor(profile).shortEpg(
        item.epgChannelId.ifBlank {
            item.id.removePrefix("stalker:")
        },
    )

    /** Playable URL for [item] via create_link; "" when the item
     *  carries no cmd (catalog needs a refresh). Never persist
     *  the result. */
    suspend fun resolveUrl(
        profile: Profile,
        item: StreamItem,
    ): String {
        if (item.stalkerCmd.isBlank()) return ""
        return clientFor(profile).createLink(item.stalkerCmd)
    }

    suspend fun resolvePlayRequest(
        profile: Profile,
        item: StreamItem,
        siblings: List<StreamItem> = emptyList(),
    ): PlayRequest? {
        val url = resolveUrl(profile, item)
        if (url.isBlank()) return null
        return PlayRequest(
            title = item.name,
            url = url,
            type = ContentType.LIVE,
            itemId = item.id,
            icon = item.icon,
            // The created link is short-lived: directUrl stays
            // empty so Continue/History never persist it.
            directUrl = "",
            liveSiblings = siblings,
            channelNumber = siblings.indexOfFirst {
                it.id == item.id
            } + 1,
            categoryId = item.categoryId,
            isAdult = AdultFilter.isAdult(item),
            httpHeaders = clientFor(profile).playHeaders(),
            canonicalId = item.canonicalId,
        )
    }
}

/**
 * Add / manage Stalker-MAG portal profiles, in the exact
 * existing design (GlassCard rows, GradientButton/GlassButton,
 * novaFieldColors fields — same as the profile editor).
 * Preview owed: Mohammed has not seen this screen yet.
 */
@Composable
fun StalkerScreen(
    vm: AppViewModel,
    state: UiState,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var portal by remember { mutableStateOf("") }
    var mac by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var resultOk by remember { mutableStateOf<Boolean?>(null) }
    val stalkerProfiles = state.profiles.filter {
        it.type == ProfileType.STALKER
    }
    val valid = portal.isNotBlank() &&
        StalkerPortal.isValidMac(mac) &&
        StalkerPortal.endpointCandidates(portal).isNotEmpty()

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = L10n.t("Back"),
                )
            }
            Text(
                L10n.t("MAG Portal"),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold,
            )
        }
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(
                stalkerProfiles, key = { it.id },
                contentType = { "stalkerProfile" },
            ) { profile ->
                val isActive = profile.id == state.activeProfileId
                GlassCard(
                    onClick = {
                        vm.switchProfile(profile.id)
                        onDone()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment =
                                    Alignment.CenterVertically,
                            ) {
                                Text(
                                    profile.name,
                                    style = MaterialTheme.typography
                                        .titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (isActive) {
                                    Spacer(Modifier.width(8.dp))
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription =
                                            L10n.t("Active"),
                                        tint = MaterialTheme
                                            .colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Text(
                                // Masked only: the plain MAC is a
                                // credential and never renders.
                                "${profile.server} · " +
                                    StalkerIntegration
                                        .maskedMacFor(profile),
                                style = MaterialTheme.typography
                                    .bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = {
                            StalkerIntegration
                                .forgetSession(profile.id)
                            vm.deleteProfile(profile.id)
                        }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription =
                                    L10n.t("Delete profile"),
                            )
                        }
                    }
                }
            }
            item(contentType = { "stalkerForm" }) {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                ) {
                    Column(
                        verticalArrangement =
                            Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment =
                                Alignment.CenterVertically,
                        ) {
                            IconTile(Icons.Filled.Tv, size = 44.dp)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    L10n.t("Add MAG portal"),
                                    style = MaterialTheme.typography
                                        .titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    L10n.t(
                                        "Stalker / Ministra portal " +
                                            "with your MAC address.",
                                    ),
                                    style = MaterialTheme.typography
                                        .bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                        }
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text(L10n.t("Profile name")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = novaFieldColors(),
                        )
                        OutlinedTextField(
                            value = portal,
                            onValueChange = { portal = it },
                            label = {
                                Text(L10n.t("Portal address"))
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = novaFieldColors(),
                        )
                        OutlinedTextField(
                            value = mac,
                            onValueChange = { mac = it },
                            label = { Text(L10n.t("MAC address")) },
                            singleLine = true,
                            // Credential field: masked like the
                            // profile editor's password field.
                            visualTransformation =
                                PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = novaFieldColors(),
                        )
                        result?.let { message ->
                            Text(
                                message,
                                style = MaterialTheme.typography
                                    .bodyMedium,
                                color = if (resultOk == true) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                        }
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(10.dp),
                        ) {
                            GlassButton(
                                text = if (testing) {
                                    "Testing…"
                                } else {
                                    "Test"
                                },
                                enabled = valid && !testing,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    testing = true
                                    result = null
                                    scope.launch {
                                        try {
                                            val account =
                                                StalkerIntegration
                                                    .testProfile(
                                                        portal.trim(),
                                                        mac,
                                                    )
                                            resultOk = true
                                            result = account?.let {
                                                "Connected" +
                                                    if (it.status
                                                            .isNotBlank()
                                                    ) {
                                                        " · ${it.status}"
                                                    } else {
                                                        ""
                                                    }
                                            } ?: "Connected"
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            resultOk = false
                                            result = e.message
                                                ?: "Could not connect."
                                        } finally {
                                            testing = false
                                        }
                                    }
                                },
                            )
                            GradientButton(
                                text = "Add profile",
                                icon = Icons.Filled.Add,
                                enabled = valid && !testing,
                                modifier = Modifier.weight(1.15f),
                                onClick = {
                                    val encrypted = Crypto.encrypt(
                                        StalkerPortal
                                            .normalizeMac(mac)
                                            .orEmpty(),
                                    )
                                    if (encrypted == null) {
                                        resultOk = false
                                        result = "Could not save " +
                                            "the MAC securely."
                                        return@GradientButton
                                    }
                                    vm.saveProfile(
                                        Profile(
                                            id = vm.newProfileId(),
                                            name = name.ifBlank {
                                                "MAG Portal"
                                            },
                                            type = ProfileType.STALKER,
                                            server = portal.trim(),
                                            stalkerMacEnc = encrypted,
                                        ),
                                        plainPassword = null,
                                        makeActive = true,
                                    )
                                    mac = ""
                                    NovaToast.makeText(
                                        context,
                                        "MAG portal added",
                                        NovaToast.LENGTH_SHORT,
                                    ).show()
                                    onDone()
                                },
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            L10n.t(
                                "Your MAC is stored encrypted on " +
                                    "this device only and is " +
                                    "never synced.",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
