package com.neo.novastream.ui

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.material.icons.filled.Description
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neo.novastream.R
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.MediaDownloads
import com.neo.novastream.data.BackupPreview
import com.neo.novastream.data.DownloadStorage
import com.neo.novastream.data.NetworkGate
import com.neo.novastream.data.CastMember
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.Catchup
import com.neo.novastream.data.Visibility
import com.neo.novastream.data.BufferProfile
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.DownloadGroups
import com.neo.novastream.data.Episode
import com.neo.novastream.data.EpisodeTitles
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.Profile
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.SeriesPlay
import com.neo.novastream.data.StartSection
import com.neo.novastream.data.StreamFormat
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.LoginDiagnostic
import com.neo.novastream.data.LoginDiagnostics
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.MediumLater
import com.neo.novastream.data.Taste
import com.neo.novastream.data.LoginHtmlException
import com.neo.novastream.data.TmdbCast
import com.neo.novastream.data.TmdbRatings
import com.neo.novastream.data.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- Detail

// Import size caps (stability pass): both file imports used to
// readText() the picked document unbounded, so picking a huge
// or wrong file (a video, a multi-GB playlist) OOM-killed the
// app instead of failing. Caps are generous for real files —
// a 64 MiB M3U is hundreds of thousands of entries, a 16 MiB
// backup is far beyond profiles/settings/history — and an
// over-cap file throws into each import's existing failure UI.
private const val MAX_M3U_IMPORT_BYTES = 64 * 1024 * 1024
private const val MAX_BACKUP_IMPORT_BYTES = 16 * 1024 * 1024

/**
 * Read [input] as UTF-8 text, aborting as soon as it exceeds
 * [maxBytes] instead of buffering the whole document first.
 * Null stream reads as empty, matching the old readText path.
 */
private fun readImportTextCapped(
    input: java.io.InputStream?,
    maxBytes: Int,
): String {
    if (input == null) return ""
    input.use { stream ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) error("import file too large")
            out.write(buffer, 0, read)
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}

/**
 * First name for the character pill when the full character name is
 * too long for one row: "Dr. Meredith Grey" falls back to
 * "Meredith" instead of wrapping into an ugly two-row pill.
 */
internal fun characterFirstName(character: String): String {
    val primaryRole = character
        .substringBefore('/')
        .substringBefore('•')
        .substringBefore('|')
        .trim()
    val tokens = primaryRole
        .split(Regex("\\s+"))
        .map { it.trim(' ', ',', ';', ':', '(', ')', '[', ']', '{', '}') }
        .filter { it.isNotBlank() }
    if (tokens.isEmpty()) return ""

    val honorifics = setOf(
        "dr", "doctor", "mr", "mrs", "ms", "miss", "mx", "prof",
        "professor", "sir", "madam", "madame", "dame", "lord", "lady",
        "prince", "princess", "king", "queen", "captain", "capt",
        "lieutenant", "lt", "colonel", "col", "general", "gen",
        "sergeant", "sgt", "officer", "detective", "inspector", "agent",
        "father", "sister", "brother", "rabbi", "imam", "sheikh",
        "دكتور", "الدكتور", "أستاذ", "الأستاذ",
    )
    fun cleaned(token: String): String =
        token.trim('"', '\'', '“', '”', '‘', '’', ',', ';', ':', '(', ')')
    fun normalized(token: String): String =
        cleaned(token).lowercase().trimEnd('.')

    val first = tokens.firstOrNull { token ->
        val value = normalized(token)
        value.isNotBlank() &&
            value !in honorifics &&
            value != "the" &&
            !(value.length == 1 && tokens.size > 1)
    } ?: tokens.lastOrNull { normalized(it) != "the" } ?: tokens.first()
    return cleaned(first).trimEnd(',')
}

/**
 * Pill label rule: keep the FULL character name when it fits on one
 * row; only when it is too long (and would wrap to two rows) fall
 * back to the first name.
 */
internal fun characterPillName(
    character: String,
    fitsOneRow: (String) -> Boolean,
): String {
    val full = character.trim()
    return if (full.isNotBlank() && fitsOneRow(full)) {
        full
    } else {
        characterFirstName(full)
    }
}

/**
 * Character-name pill, always one row: full name when it fits the
 * fixed cast card, otherwise first name only. A very long first
 * name scales down to fit instead of wrapping or widening the card.
 */
@Composable
private fun CharacterPill(character: String) {
    val baseStyle = MaterialTheme.typography.bodySmall
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Widest pill we want in the cast row; text area excludes the
    // 8dp horizontal padding on each side.
    val maxTextWidthPx = with(density) { 86.dp.toPx() }
    val (displayName, fontSize) = remember(character, baseStyle, density) {
        fun measuredWidth(text: String): Float = measurer.measure(
            text = text,
            style = baseStyle,
            maxLines = 1,
            softWrap = false,
        ).size.width.toFloat()

        val display = characterPillName(character) { full ->
            measuredWidth(full) <= maxTextWidthPx
        }
        val measured = measuredWidth(display)
        val base = baseStyle.fontSize.value
        val size = if (measured <= maxTextWidthPx || measured == 0f) {
            baseStyle.fontSize
        } else {
            // Only a very long first name reaches here: scale down
            // just enough to fit one row; floor keeps it readable.
            (base * maxTextWidthPx / measured).coerceAtLeast(7.5f).sp
        }
        display to size
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
            )
            .border(
                0.5.dp,
                Brush.horizontalGradient(
                    listOf(
                        Color(0xFFFF416C).copy(alpha = 0.55f),
                        Color(0xFF38BDF8).copy(alpha = 0.55f),
                    ),
                ),
                RoundedCornerShape(50),
            )
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            displayName,
            style = baseStyle.copy(fontSize = fontSize),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 86.dp),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/**
 * Actor/director display name: at most two names, so
 * "James Pickens Jr." shows as "James Pickens" on one row instead
 * of wrapping "Jr." onto a second row. Surname particles stay with
 * the surname ("Jean-Claude Van Damme" -> "Jean-Claude Van Damme"
 * is two name units), and a middle initial is dropped when a real
 * surname follows ("Samuel L. Jackson" -> "Samuel Jackson").
 */
internal fun personDisplayName(name: String): String {
    val tokens = name.trim()
        .split(Regex("\\s+"))
        .map { it.trim(',', ';', ':') }
        .filter { it.isNotBlank() }
    if (tokens.size <= 2) return tokens.joinToString(" ")

    val particles = setOf(
        "van", "von", "de", "der", "den", "del", "della", "di", "da",
        "dos", "das", "do", "al", "el", "bin", "ibn", "ben", "bar",
        "بن", "ابن", "آل",
    )
    val units = mutableListOf<String>()
    var index = 0
    while (index < tokens.size && units.size < 2) {
        val token = tokens[index]
        val isMiddleInitial = units.isNotEmpty() &&
            token.trimEnd('.').length == 1 &&
            index + 1 < tokens.size
        if (isMiddleInitial) {
            index++
            continue
        }
        if (units.isNotEmpty() &&
            token.lowercase() in particles &&
            index + 1 < tokens.size
        ) {
            units += "$token ${tokens[index + 1]}"
            index += 2
        } else {
            units += token
            index++
        }
    }
    return units.joinToString(" ")
}

/**
 * Smart-trimmed episode description for the compact card
 * (Mohammed, 2026-12-17): the full plot made episode cards huge,
 * so the card shows only the first COMPLETE sentences that fit
 * about four lines — ending cleanly at a sentence end, never
 * mid-word and never mid-sentence. Tapping the description opens
 * the full text in a stylish sheet. Pure string work, computed
 * once per episode (remembered), so scrolling never re-trims.
 */
internal data class EpisodeSummary(val text: String, val trimmed: Boolean)

// Bounded summary cache (v1.2.135): the sentence scan re-ran on
// every lazy re-entry of an episode card during scroll.
private val episodeSummaryCache: MutableMap<String, EpisodeSummary> =
    java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, EpisodeSummary>(64, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, EpisodeSummary>?,
            ): Boolean = size > 300
        }
    )

internal fun episodeSummary(plot: String, maxChars: Int = 195): EpisodeSummary {
    val key = "$maxChars\n$plot"
    episodeSummaryCache[key]?.let { return it }
    val computed = computeEpisodeSummary(plot, maxChars)
    episodeSummaryCache[key] = computed
    return computed
}

private fun computeEpisodeSummary(plot: String, maxChars: Int): EpisodeSummary {
    val full = plot.trim().replace(Regex("\\s+"), " ")
    if (full.length <= maxChars) return EpisodeSummary(full, trimmed = false)

    // Dots that do not end a sentence: abbreviations and initials.
    val abbreviations = setOf(
        "dr", "mr", "mrs", "ms", "prof", "st", "sr", "jr", "vs",
        "etc", "approx", "e.g", "i.e", "u.s", "u.k",
    )
    val sentenceEnds = mutableListOf<Int>()
    var i = 0
    while (i < full.length) {
        val c = full[i]
        if (c == '.' || c == '!' || c == '?' || c == '؟' || c == '…') {
            // Collapse a run of dots ("...") into one ending.
            var end = i
            while (end + 1 < full.length && full[end + 1] == '.') end++
            // Include closing quotes/brackets after the punctuation.
            var after = end + 1
            while (after < full.length &&
                full[after] in charArrayOf('"', '\'', '”', '’', ')', ']')
            ) after++
            val atBoundary = after >= full.length || full[after] == ' '
            val wordBefore = full.substring(0, i)
                .takeLastWhile { it.isLetter() || it == '.' }
                .trimEnd('.').lowercase()
            val isAbbreviation = c == '.' && end == i &&
                (wordBefore in abbreviations || wordBefore.length == 1)
            // Decimal numbers ("3.5") never reach here: the next
            // char is a digit, not a boundary.
            if (atBoundary && !isAbbreviation) sentenceEnds += after
            i = end + 1
        } else {
            i++
        }
    }

    // Longest run of complete sentences that fits the budget.
    val fit = sentenceEnds.lastOrNull { it <= maxChars }
    if (fit != null && fit >= 40) {
        return EpisodeSummary(full.substring(0, fit).trim(), trimmed = true)
    }
    // Even the first sentence is too long: cut at a word boundary
    // (never mid-word) and mark it with an ellipsis.
    val cut = full.lastIndexOf(' ', maxChars)
    val head = full.substring(0, if (cut > 40) cut else maxChars)
        .trimEnd(' ', ',', ';', ':', '-')
    return EpisodeSummary("$head…", trimmed = true)
}

/**
 * Stylish gradient person name, always one row: at most two names,
 * font scaled down when needed so it fits the fixed card width
 * instead of wrapping.
 */
@Composable
private fun PersonDisplayName(name: String, maxWidth: androidx.compose.ui.unit.Dp) {
    val displayName = remember(name) {
        personDisplayName(CatalogQuery.canonicalPersonName(name))
    }
    // Remembered style (v1.2.133 stutter fix): a fresh copy() every
    // recomposition invalidated the measure remember below, so every
    // cast/director name re-measured on every state update (photo
    // resolutions land one by one during entry).
    val bodyMedium = MaterialTheme.typography.bodyMedium
    val baseStyle = remember(bodyMedium) {
        bodyMedium.copy(fontWeight = FontWeight.Bold)
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val maxWidthPx = with(density) { maxWidth.toPx() }
    val fontSize = remember(displayName, baseStyle, density, maxWidth) {
        val measured = measurer.measure(
            text = displayName,
            style = baseStyle,
            maxLines = 1,
            softWrap = false,
        ).size.width.toFloat()
        val base = baseStyle.fontSize.value
        if (measured <= maxWidthPx || measured == 0f) {
            baseStyle.fontSize
        } else {
            (base * maxWidthPx / measured).coerceAtLeast(9f).sp
        }
    }
    Text(
        displayName,
        modifier = Modifier.widthIn(max = maxWidth),
        style = baseStyle.copy(
            fontSize = fontSize,
            brush = Brush.horizontalGradient(
                listOf(
                    MaterialTheme.colorScheme.onSurface,
                    Color(0xFFFFB3C7),
                    Color(0xFF9BE7FF),
                ),
            ),
        ),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

/**
 * Detail header (v1.2.26, approved preview): small centered poster
 * at its natural aspect — full art, no cropping, no bars — with
 * title/meta below the poster (readable, not overlaid on art) and
 * the action buttons beneath (next item in the detail list).
 * Rollback: previous full-width hero is commit ecb50b0 (v1.2.25).
 */
/**
 * Merged genre, computed once per title/genre inputs (v1.2.133
 * stutter fix): mergedGenre() splits/decodes/dedupes across three
 * sources and was re-run unremembered on every recomposition of
 * the hero and the genre chips while photos/ratings landed.
 * Reading the cached genre lists here subscribes to exactly this
 * title's entries, so the value still updates when they resolve.
 */
@Composable
private fun rememberMergedGenre(detail: StreamItem): String {
    // Cache key remembered (v1.2.135): genresFor() re-normalized
    // the title (cacheKey) on every recomposition, twice (hero +
    // body). Read this title's entries directly by the one key.
    val ratingKey = remember(detail.type, detail.name) {
        com.neo.novastream.data.ImdbRatings.cacheKey(detail)
    }
    val imdbRaw = com.neo.novastream.data.ImdbRatings.resolved[ratingKey]
    val tmdbRaw = TmdbRatings.resolved[ratingKey]
    val imdbGenres = remember(imdbRaw) {
        imdbRaw?.split('|')?.getOrNull(2)
            ?.split('/')?.map { it.trim() }?.filter { it.isNotBlank() }
            .orEmpty()
    }
    val tmdbGenres = remember(tmdbRaw) {
        TmdbRatings.genresFromCacheValue(tmdbRaw)
    }
    return remember(detail.type, detail.id, detail.genre, imdbGenres, tmdbGenres) {
        com.neo.novastream.data.ImdbRatings
            .mergeGenres(detail.genre, imdbGenres + tmdbGenres)
    }
}

@Composable
private fun DetailHero(detail: StreamItem, onBack: () -> Unit) {
    // Wide-only detail art (v1.2.172, Mohammed-approved
    // preview): a landscape backdrop fallback with no portrait
    // poster becomes a full-width banner below the back button
    // instead of a small wide rectangle in the 52% poster box.
    // Predicted on the first frame (cached backdrop / known
    // aspect / fetch-pending reserve) so nothing jumps, then
    // corrected by the art actually showing (broken poster
    // advancing to a backdrop, or a wide server "poster").
    // Portrait titles keep the small centred poster exactly.
    val fetchedArt = com.neo.novastream.data.BackdropArt.artFor(detail)
    var actualWideArt by remember(detail.id, detail.type) {
        mutableStateOf<Boolean?>(null)
    }
    val predictedWideBanner = detail.type != ContentType.LIVE &&
        detailHeroPredictedWideBanner(
            icon = detail.icon,
            backdrop = detail.backdrop,
            fetchedPoster = fetchedArt.poster,
            fetchedBackdrop = fetchedArt.backdrop,
            fetchPending = detail.icon.isBlank() &&
                com.neo.novastream.data.BackdropArt.needsResolve(detail),
            knownAspects = PosterAspects.byUrl,
        )
    val wideBanner = actualWideArt ?: predictedWideBanner
    val mergedGenre = rememberMergedGenre(detail)
    val meta = remember(detail.releaseDate, mergedGenre, detail.durationSecs) {
        listOf(
            detail.releaseDate.take(4),
            mergedGenre,
            formatDuration(detail.durationSecs),
        ).filter { it.isNotBlank() }.joinToString(" · ")
    }
    // No solid background here (v1.2.27): the ambient backdrop behind
    // the Scaffold shows through, so the top of the detail page is one
    // uniform color instead of a violet band above a black hero.
    Column(modifier = Modifier.fillMaxWidth()) {
        // Plain back arrow, no aurora circle (chosen reference).
        // statusBarsPadding is a no-op inside the Scaffold (its insets
        // are consumed there) and only applies when the detail page is
        // shown standalone (kids mode) — no double top spacing pushing
        // the poster down (v1.2.27).
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .statusBarsPadding()
                .padding(start = 8.dp)
                .then(
                    if (DesignPrefs.aurora) {
                        Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, NovaColors.auroraRim, CircleShape)
                    } else Modifier
                ),
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(26.dp),
            )
        }
        // Wide banner only: clean gap so the banner never
        // overlaps/touches the back button (Mohammed rejected
        // the overlapping preview). Portrait layout unchanged.
        if (wideBanner) Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .popEntrance(),
            contentAlignment = Alignment.Center,
        ) {
            if (detail.type == ContentType.LIVE) {
                PosterImage(
                    url = detail.icon,
                    type = detail.type,
                    title = detail.name,
                    fitLogo = true,
                    modifier = Modifier
                        .fillMaxWidth(0.52f)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(18.dp)),
                )
            } else {
                // Small poster, container follows art aspect:
                // full art, no crop, no bars.
                // Clean small poster (v1.2.58): 52% in every
                // theme, NO purple glow frame, NO rim border —
                // the v1.2.57 radial glow read as a thick purple
                // frame around the art on device.
                // Wide-only art (v1.2.172): full-width banner
                // aligned with the cards/buttons below (16dp
                // side padding), natural ratio, rounded.
                WideArtImage(
                    item = detail,
                    posterFirst = true,
                    onWideArtChanged = { actualWideArt = it },
                    modifier = if (wideBanner) {
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(18.dp))
                    } else {
                        Modifier
                            .fillMaxWidth(0.52f)
                            .clip(RoundedCornerShape(18.dp))
                    },
                )
            }
        }
        // Arabic titles (v1.2.82): provider names can contain
        // newlines/double spaces that split a short title over
        // two lines, and the LTR column left-aligned RTL text.
        // Normalize whitespace, align RTL titles right-to-left,
        // and use the Arabic-safe style (no letter-spacing,
        // taller line box). English layout is unchanged.
        val displayName = remember(detail.name) {
            detail.name.replace(Regex("\\s+"), " ").trim()
        }
        val titleRtl = displayName.isRtlText()
        CompositionLocalProvider(
            LocalLayoutDirection provides
                if (titleRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .bouncyEntrance(1)
                .padding(start = 16.dp, end = 16.dp, top = 16.dp),
        ) {
            Text(
                displayName,
                style = MaterialTheme.typography.headlineLarge
                    .rtlSafe(displayName),
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = androidx.compose.ui.text.style.TextAlign.Start,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.heightIn(min = 22.dp),
            ) {
                ImdbRatingBadge(detail)
                Spacer(Modifier.width(8.dp))
                if (meta.isNotBlank()) {
                    // One row only, font shrinks to fit: full
                    // genre list, no wrap, no cutoff (v1.2.121).
                    OneRowShrinkText(
                        meta,
                        color = MaterialTheme.colorScheme.onBackground
                            .copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        }
    }
}


/**
 * One labelled cell of the detail glass action bar (v1.2.164,
 * Mohammed-approved preview): his exact icon over its word,
 * centred, equal share of the bar, existing press bounce only.
 */
@Composable
private fun DetailGlassAction(
    label: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .heightIn(min = 64.dp)
            .pressBounce(interaction, 0.92f)
            .semantics {
                role = Role.Button
                contentDescription = description
            }
            .clickable(interactionSource = interaction, indication = null) {
                onClick()
            }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        icon()
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@androidx.media3.common.util.UnstableApi
@Composable
fun ItemDetailScreen(
    vm: AppViewModel,
    state: UiState,
    item: StreamItem,
    siblings: List<StreamItem>,
    onBack: () -> Unit,
    onPlay: (PlayRequest) -> Unit,
    onSearch: (String) -> Unit = {},
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit = { _, _ -> },
    onOpenActor: (CastMember) -> Unit = {},
) {
    val context = LocalContext.current
    // Stable card callbacks (v1.2.135): fresh lambdas per episode/
    // cast/similar card made them non-skippable, so every
    // enrichment state update (photos, cast, episodes landing)
    // recomposed every visible card mid-scroll.
    val onPlayState = androidx.compose.runtime.rememberUpdatedState(onPlay)
    val onOpenActorState =
        androidx.compose.runtime.rememberUpdatedState(onOpenActor)
    val onOpenItemState =
        androidx.compose.runtime.rememberUpdatedState(onOpenItem)
    // Profile+type+id: numeric ids collide across VOD/SERIES and
    // profiles; id-only remembers reused stale detail/episodes.
    val detailStateKey = "${state.activeProfileId}_${item.type}_${item.id}"
    // Instant description: cached detail (prefetched / previously
    // opened) or catalog plot shows on first frame, no "Loading".
    var detail by remember(detailStateKey) { mutableStateOf(vm.cachedDetail(item) ?: item) }
    var seriesDetail by remember(detailStateKey) { mutableStateOf(vm.cachedSeriesDetail(item)) }
    var seriesError by remember(detailStateKey) { mutableStateOf<String?>(null) }
    var loadingDetail by remember(detailStateKey) {
        mutableStateOf(
            item.type != ContentType.LIVE && detail.plot.isBlank() &&
                vm.cachedSeriesDetail(item) == null
        )
    }
    var similar by remember(detailStateKey) {
        mutableStateOf(vm.cachedSimilar(detail))
    }
    // Cached episodes paint on the first frame, season included
    // (v1.2.133): no waiting for the fetch to pick a season.
    var selectedSeason by remember(detailStateKey) {
        mutableStateOf(seriesDetail?.seasons?.firstOrNull())
    }
    var playPending by remember(detailStateKey) { mutableStateOf(false) }
    val detailScope = rememberCoroutineScope()
    var shortEpg by remember(detailStateKey) { mutableStateOf<List<EpgProgram>>(emptyList()) }
    var fullEpg by remember(detailStateKey) { mutableStateOf<List<EpgProgram>?>(null) }
    var loadingGuide by remember(detailStateKey) { mutableStateOf(false) }
    val isFavorite = vm.isFavorite(detail)
    var showGroups by remember { mutableStateOf(false) }
    var showMoreActions by remember(detailStateKey) { mutableStateOf(false) }
    var showVersions by remember(detailStateKey) { mutableStateOf(false) }
    var showTrailer by remember(detailStateKey) { mutableStateOf(false) }
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    // Batch C: recompute only when taste signals change (a tap on
    // Like/Not for me/Hide), never on enrichment landing.
    LaunchedEffect(detailStateKey, state.tasteByKey) {
        // More Like This computes ONCE per title (v1.2.133 stutter
        // fix): keying on detail.genre/cast re-ran the matcher over
        // the whole series pool the moment enrichment landed, mid
        // entrance, and swapped the row under the user's scroll.
        // The catalog copy already carries genre/cast for matching.
        // Instant on entry: warmed on card press + idle
        // precompute for Home-visible titles; cache miss computes
        // off-main immediately (never visibly deferred).
        similar = vm.similarFor(detail)
    }
    // NEW EP poster badge clears on entering the detail; exact
    // episode badges inside stay until played.
    LaunchedEffect(detailStateKey) {
        vm.acknowledgeNewEpisodePoster(item)
    }
    LaunchedEffect(item.id) {
        // Description fetch starts immediately (v1.2.34) — no
        // entrance delay. Only cast/preconnect wait for the
        // entrance to settle (v1.2.33 hiccup fix).
        // Preconnect immediately (async HEAD to origin only);
        // cast still waits for the entrance to settle.
        vm.preconnectPlayback(item)
        launch { delay(420); vm.loadTmdbCast(item) }
        // Warm official trailer in background (v1.2.102), but
        // only once entry/scroll/posters settle (v1.2.135): it
        // downloads ~4 MiB of segments and starting 150ms after
        // open competed with episodes/cast/posters for network
        // and CPU during the entrance. Tapping Trailer earlier
        // still resolves on demand exactly as before.
        launch {
            delay(2_500)
            while (ScrollGate.scrolling ||
                com.neo.novastream.data.PosterLoads.shouldYieldNow()
            ) delay(200)
            vm.preloadTrailer(item)
        }
        when (item.type) {
            ContentType.VOD -> {
                detail = vm.fetchVodDetail(item)
                loadingDetail = false
            }
            ContentType.SERIES -> {
                // Instant cached detail first; refreshed/enriched
                // detail swaps in behind it when it lands.
                vm.fetchSeriesDetail(item, onRefreshed = { refreshed ->
                    seriesDetail = refreshed
                    detail = refreshed.item
                    if (selectedSeason == null ||
                        selectedSeason !in refreshed.seasons
                    ) {
                        selectedSeason = refreshed.seasons.firstOrNull()
                    }
                })
                    .onSuccess {
                        seriesDetail = it
                        detail = it.item
                        if (selectedSeason == null ||
                            selectedSeason !in it.seasons
                        ) {
                            selectedSeason = it.seasons.firstOrNull()
                        }
                    }
                    .onFailure {
                        if (seriesDetail == null) {
                            seriesError =
                                it.message ?: "Could not load series"
                        }
                    }
                loadingDetail = false
            }
            ContentType.LIVE -> {
                shortEpg = vm.fetchShortEpg(item.id)
            }
        }
    }

    // Memoized derivations (v1.2.52): recomputing cast/director
    // merges on every recomposition fed detail scroll jank.
    // Hot metadata slice collected at this leaf only.
    val metadata by vm.metadataState.collectAsStateWithLifecycle()
    val progress by vm.progressState.collectAsStateWithLifecycle()
    val tmdbCast = metadata.tmdbCast["${detail.type}_${detail.id}"].orEmpty()
    val castMembers = remember(detail.castMembers, detail.cast, tmdbCast) {
        TmdbCast.mergeCast(
            CatalogQuery.mergeCastMembers(
                detail.castMembers,
                CatalogQuery.parseCastNames(detail.cast).map { CastMember(it) },
            ),
            tmdbCast,
        )
    }
    val directors = remember(detail.director) {
        CatalogQuery.parseCastNames(detail.director)
    }
    // Photo lookups precomputed once per change (v1.2.58):
    // personKey() + a linear castIndex scan ran per cast/
    // director item on every recomposition while scrolling.
    val castPhotoByKey = remember(castMembers, metadata.personPhotos) {
        castMembers.associate { member ->
            val key = CatalogQuery.personKey(member.name)
            key to member.photoUrl.ifBlank {
                metadata.personPhotos[key]
                    ?.takeUnless { it.startsWith("!") || it.startsWith("~") }.orEmpty()
            }
        }
    }
    // Index photos scanned only when the cast index itself changes
    // (v1.2.133 stutter fix): this filter+associate over the whole
    // index used to re-run on EVERY person-photo resolution.
    // Only the directors on screen are needed, computed off-main
    // (v1.2.135): filtering+associating the whole 6,000-entry
    // cast index ran in composition on every index change.
    val directorKeys = remember(directors) {
        directors.map { CatalogQuery.personKey(it) }.toSet()
    }
    val indexPhotos by androidx.compose.runtime.produceState(
        initialValue = emptyMap<String, String>(),
        metadata.castIndex, directorKeys,
    ) {
        value = if (directorKeys.isEmpty()) emptyMap()
        else kotlinx.coroutines.withContext(
            kotlinx.coroutines.Dispatchers.Default,
        ) {
            val out = HashMap<String, String>()
            for (entry in metadata.castIndex) {
                if (entry.personKey in directorKeys &&
                    entry.photoUrl.isNotBlank() &&
                    entry.personKey !in out
                ) out[entry.personKey] = entry.photoUrl
            }
            out
        }
    }
    val directorPhotoByKey = remember(directors, tmdbCast, metadata.personPhotos, indexPhotos) {
        directors.associate { director ->
            val key = CatalogQuery.personKey(director)
            key to TmdbCast.photoFor(director, tmdbCast).ifBlank {
                metadata.personPhotos[key]
                    ?.takeUnless { it.startsWith("!") || it.startsWith("~") }.orEmpty()
                    .ifBlank { indexPhotos[key].orEmpty() }
            }
        }
    }
    // Resolve missing photos once per cast/director list, not
    // from inside LazyColumn items (effects there relaunched
    // every time the row scrolled back into composition).
    LaunchedEffect(castMembers) {
        castMembers.filter { it.photoUrl.isBlank() }
            .forEach { vm.resolvePersonPhoto(it.name) }
    }
    LaunchedEffect(directors) {
        directors.forEach { vm.resolvePersonPhoto(it) }
    }

    // Plot text inputs memoized (audit v1.2.83): rtlSafe/isRtlText
    // rescanned the whole plot and rebuilt the style on every
    // recomposition, including the frame the enriched plot landed.
    val plotRtl = remember(detail.plot) { detail.plot.isRtlText() }
    val plotBaseStyle = MaterialTheme.typography.bodyMedium
    // Reserved plot height: five lines at the (font-scaled) plot
    // line height, so the slot is stable at any font scale.
    val plotReserve = remember(plotBaseStyle) {
        (plotBaseStyle.fontSize.value * 1.45f * 5f).dp
    }
    val plotStyle = remember(plotBaseStyle, plotRtl) {
        // Same result as bodyMedium.copy(lineHeight=1.45x).rtlSafe(plot)
        // without rescanning the plot text.
        plotBaseStyle.copy(
            lineHeight = plotBaseStyle.fontSize * 1.45f,
            letterSpacing = if (plotRtl) {
                0.sp
            } else {
                plotBaseStyle.letterSpacing
            },
        )
    }

    // Derivations computed once per input change, NOT inside the
    // LazyColumn content lambda (v1.2.133 stutter fix): that lambda
    // re-executes on every recomposition, so genre merging and
    // episode grouping/filtering over the full episode list ran on
    // the main thread for every photo/rating state update.
    val mergedGenre = rememberMergedGenre(detail)
    val episodeCounts = remember(seriesDetail) {
        seriesDetail?.episodes?.groupingBy { it.season }?.eachCount()
            .orEmpty()
    }
    val seasonEpisodes = remember(seriesDetail, selectedSeason) {
        seriesDetail?.episodes?.filter { it.season == selectedSeason }
            .orEmpty()
    }
    val watchedEpisodeSet = remember(
        progress.history, state.activeProfileId, detail.id,
    ) {
        MediumLater.watchedEpisodes(
            progress.history, state.activeProfileId, detail.id,
        )
    }
    // Batch C NEW episode badges: exact ids from detail refresh;
    // for a stamp-updated series with no exact set yet, badge the
    // latest episode only.
    val newEpisodeIdSet = remember(
        state.newEpisodeIds, state.catalogDiff, state.activeProfileId,
        detail.id, seriesDetail,
    ) {
        val exact = state.newEpisodeIds[
            "${state.activeProfileId}_${detail.type}_${detail.id}"
        ].orEmpty()
        if (exact.isNotEmpty()) {
            exact
        } else if (Taste.itemKey(detail) in
            state.catalogDiff.newEpisodeSeriesKeys
        ) {
            seriesDetail?.episodes
                ?.maxWithOrNull(
                    compareBy<Episode> { it.season }
                        .thenBy { it.episodeNum },
                )
                ?.let { setOf(it.id) } ?: emptySet()
        } else {
            emptySet()
        }
    }

    // Franchise row (v1.2.143): complete same-franchise titles
    // from the whole catalog (it used to filter only the similar
    // list, so Fast X showed one entry). Cached rows paint on
    // the first frame; a miss computes once off-main. Re-runs
    // when cast lands, since cast confirms siblings like F9.
    var franchise by remember(detailStateKey) {
        mutableStateOf(vm.cachedFranchise(detail) ?: emptyList())
    }
    LaunchedEffect(item.id, detail.cast.isNotBlank()) {
        val cached = vm.cachedFranchise(detail)
        if (cached != null) {
            franchise = cached
        } else {
            franchise = vm.franchiseFor(detail)
        }
    }

    // Report detail scrolling to the same gate browse/Home use
    // (v1.2.135), so rating/trailer/dwell background work yields
    // while title details scroll too, not only poster grids.
    val detailListState =
        androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(detailListState) {
        androidx.compose.runtime.snapshotFlow {
            detailListState.isScrollInProgress
        }.collect { ScrollGate.scrolling = it }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { ScrollGate.scrolling = false }
    }
    LazyColumn(state = detailListState, modifier = Modifier.fillMaxSize()) {
        item(key = "hero", contentType = "hero") {
            DetailHero(detail = detail, onBack = onBack)
        }

        item(key = "actions", contentType = "actions") {
            // Glass action layout (v1.2.164, Mohammed-approved
            // preview on his Home Alone screenshot): Play keeps
            // its CURRENT shape/icon/colours exactly (only the
            // label becomes Resume when resuming) beside the
            // original Trailer pill; Favorite / Download /
            // Together / More sit in ONE labelled glass bar
            // below instead of seven separate buttons crowding
            // two rows. Mark watched + Add to group live inside
            // More. Live adjusts: Watch live takes the row and
            // the bar drops Download (no Trailer either).
            val seriesTarget = if (detail.type == ContentType.SERIES) {
                remember(
                    seriesDetail, detail.id, state.activeProfileId,
                    progress.continueWatching, progress.history,
                ) {
                    seriesDetail?.let { sd ->
                        SeriesPlay.target(
                            seriesId = detail.id,
                            profileId = state.activeProfileId,
                            episodes = sd.episodes,
                            continueWatching = progress.continueWatching,
                            history = progress.history,
                        )
                    }
                }
            } else {
                null
            }
            // Movie Resume label: same continue-watching row
            // playRequestFor resumes from, so the word always
            // matches what tapping actually does.
            val movieResuming = detail.type == ContentType.VOD &&
                progress.continueWatching.any {
                    it.profileId == state.activeProfileId &&
                        it.type == detail.type &&
                        it.itemId == detail.id &&
                        it.positionMs > 0L
                }
            val playSeries: (Boolean) -> Unit = { watchTogether ->
                val sd = seriesDetail
                val target = seriesTarget
                if (target != null && sd != null) {
                    val request = vm.playRequestForEpisode(
                        detail, target.episode, sd.episodes,
                        target.resumePositionMs,
                    )
                    onPlay(
                        if (watchTogether) {
                            request.copy(openWatchTogether = true)
                        } else {
                            request
                        }
                    )
                } else if (!playPending) {
                    // Play is ALWAYS full-colour and tappable
                    // (v1.2.133): tapping before episodes land
                    // queues playback the moment they arrive.
                    playPending = true
                    detailScope.launch {
                        val loaded = vm.fetchSeriesDetail(item).getOrNull()
                        playPending = false
                        val loadedTarget = loaded?.let {
                            SeriesPlay.target(
                                seriesId = detail.id,
                                profileId = state.activeProfileId,
                                episodes = it.episodes,
                                continueWatching = progress.continueWatching,
                                history = progress.history,
                            )
                        }
                        if (loaded != null && loadedTarget != null) {
                            seriesDetail = loaded
                            val request = vm.playRequestForEpisode(
                                detail, loadedTarget.episode,
                                loaded.episodes,
                                loadedTarget.resumePositionMs,
                            )
                            onPlay(
                                if (watchTogether) {
                                    request.copy(openWatchTogether = true)
                                } else {
                                    request
                                }
                            )
                        } else {
                            NovaToast.makeText(
                                context,
                                "Episodes still loading\u2026",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .bouncyEntrance(2)
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (detail.type == ContentType.SERIES) {
                        GradientButton(
                            text = seriesTarget?.label() ?: "Play",
                            onClick = { playSeries(false) },
                            icon = Icons.Filled.PlayArrow,
                            enabled = true,
                            fitText = true,
                            glowingIcon = true,
                            deepGradient = true,
                            modifier = Modifier.weight(1.3f),
                        )
                    } else {
                        GradientButton(
                            text = when {
                                detail.type == ContentType.LIVE -> "Watch live"
                                movieResuming -> "Resume"
                                else -> "Play"
                            },
                            onClick = {
                                onPlay(vm.playRequestFor(detail, siblings))
                            },
                            icon = Icons.Filled.PlayArrow,
                            fitText = true,
                            glowingIcon = true,
                            deepGradient = true,
                            modifier = Modifier.weight(1.3f),
                        )
                    }
                    if (detail.type != ContentType.LIVE) {
                        // Trailer as it was: original translucent
                        // glass pill, neon glow, white word.
                        GlassButton(
                            text = "Trailer",
                            onClick = { showTrailer = true },
                            neonGlow = true,
                            horizontalPadding = 10.dp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(26.dp))
                        .background(Color(0xFF14132E).copy(alpha = 0.72f))
                        .border(1.dp, NovaColors.auroraRim, RoundedCornerShape(26.dp))
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DetailGlassAction(
                        label = "Favorite",
                        description = if (isFavorite) {
                            "Remove from favorites"
                        } else {
                            "Add to favorites"
                        },
                        onClick = { vm.toggleFavorite(detail) },
                        modifier = Modifier.weight(1f),
                    ) {
                        FavoriteHeart(isFavorite, modifier = Modifier.size(26.dp))
                    }
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(38.dp)
                            .background(Color.White.copy(alpha = 0.16f))
                    )
                    if (detail.type != ContentType.LIVE) {
                        DetailGlassAction(
                            label = "Download",
                            description = "Download",
                            onClick = {
                                val sd = seriesDetail
                                val message = when {
                                    detail.type == ContentType.VOD ->
                                        if (vm.download(vm.playRequestFor(detail))) {
                                            "Download started"
                                        } else {
                                            "This stream can't be downloaded"
                                        }
                                    sd == null -> "Episodes still loading\u2026"
                                    else -> {
                                        val season = selectedSeason
                                            ?: sd.seasons.firstOrNull()
                                        val episodes = sd.episodes.filter {
                                            it.season == season
                                        }
                                        val started = vm.downloadSeason(
                                            episodes.map { episode ->
                                                vm.playRequestForEpisode(
                                                    detail, episode, sd.episodes,
                                                )
                                            },
                                        )
                                        if (started > 0) {
                                            "Downloading $started episodes one at a time"
                                        } else {
                                            "Season already downloaded or can't be downloaded"
                                        }
                                    }
                                }
                                NovaToast.makeText(
                                    context, message, NovaToast.LENGTH_SHORT,
                                ).show()
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                Icons.Filled.Download,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Box(
                            Modifier
                                .width(1.dp)
                                .height(38.dp)
                                .background(Color.White.copy(alpha = 0.16f))
                        )
                    }
                    DetailGlassAction(
                        label = "Together",
                        description = "Watch Together",
                        onClick = {
                            if (detail.type == ContentType.SERIES) {
                                playSeries(true)
                            } else {
                                onPlay(
                                    vm.playRequestFor(detail, siblings)
                                        .copy(openWatchTogether = true)
                                )
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            Icons.Filled.Groups,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(38.dp)
                            .background(Color.White.copy(alpha = 0.16f))
                    )
                    DetailGlassAction(
                        label = "More",
                        description = "More actions",
                        onClick = { showMoreActions = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            Icons.Filled.MoreHoriz,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }
        }

        // Batch C taste signals + Versions. Movies/Series only;
        // Live keeps its exact current layout.
        if (detail.type != ContentType.LIVE) {
            item(key = "taste", contentType = "actions") {
                Column(
                    modifier = Modifier.padding(
                        start = 16.dp, end = 16.dp, top = 10.dp,
                    ),
                ) {
                    TasteSignalRow(
                        current = state.tasteByKey[Taste.itemKey(detail)],
                        onSignal = { signal ->
                            vm.setTasteSignal(detail, signal)
                        },
                    )
                    val versions = state.versionsByItemKey[
                        Taste.itemKey(detail)
                    ].orEmpty()
                    if (versions.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        QualityPickerButton(
                            currentQuality =
                                Discovery.qualityLabel(detail),
                            copies = versions.size,
                            onClick = { showVersions = true },
                        )
                    }
                }
            }
        }

        // Description slot: dynamic height (v1.2.107, short plot =
        // short box) but NO layout animation (v1.2.108 stutter fix,
        // see plotAlpha below). Originally (v1.2.83) ONE stable item whose
        // height is reserved from the first frame. Before, a 52dp
        // "Loading details…" row was swapped for a variable-height
        // plot card when enrichment landed, shoving genres/cast/
        // episodes down in a visible pop (worst on the first,
        // uncached title; titles with no description never grew,
        // so they felt smooth). Now the slot reserves five plot
        // lines with a static skeleton while loading, the plot
        // fills the same space (short plots keep the reserved
        // height, long ones grow only by the excess), and a title
        // with no description keeps the slot with a muted note
        // instead of collapsing. No animation added or changed.
        if (detail.type != ContentType.LIVE) {
            item(key = "plot", contentType = "plot") {
                // v1.2.108 stutter fix: NO layout animation here.
                // animateContentSize (v1.2.107) re-measured/re-laid
                // out every LazyColumn item below the plot on every
                // frame for 300ms during entry = the stutter.
                // Height is dynamic but set instantly in ONE frame;
                // only the text fades, via graphicsLayer alpha
                // (draw phase, zero relayout). Cached plot = alpha
                // starts at 1, no fade, no height change at all.
                val plotAlpha = remember(detailStateKey) {
                    Animatable(if (detail.plot.isNotBlank()) 1f else 0f)
                }
                LaunchedEffect(detail.plot.isNotBlank()) {
                    if (detail.plot.isNotBlank()) {
                        plotAlpha.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
                    }
                }
                val plotContent: @Composable () -> Unit = {
                    when {
                        detail.plot.isNotBlank() -> Text(
                            detail.plot,
                            style = plotStyle,
                            textAlign = if (plotRtl) {
                                androidx.compose.ui.text.style.TextAlign.Right
                            } else {
                                androidx.compose.ui.text.style.TextAlign.Start
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { alpha = plotAlpha.value },
                        )
                        loadingDetail -> Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = plotReserve * 0.6f),
                            verticalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            // Static skeleton bars (no shimmer):
                            // five lines at plot line-height.
                            listOf(0.96f, 0.92f, 0.55f)
                                .forEach { fraction ->
                                    Box(
                                        Modifier
                                            .fillMaxWidth(fraction)
                                            .height(13.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                MaterialTheme.colorScheme
                                                    .onSurface
                                                    .copy(alpha = 0.08f)
                                            )
                                    )
                                }
                        }
                        else -> Text(
                            "No description available for this title.",
                            style = plotStyle,
                            color = MaterialTheme.colorScheme.onSurface
                                .copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (DesignPrefs.aurora) {
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 14.dp),
                        cornerRadius = 20.dp,
                    ) { plotContent() }
                } else {
                    Box(
                        Modifier.padding(
                            start = 16.dp, end = 16.dp, top = 14.dp,
                        )
                    ) { plotContent() }
                }
            }
        }
        if (mergedGenre.isNotBlank()) {
            item(key = "genres", contentType = "genres") {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    remember(mergedGenre) {
                        com.neo.novastream.data.CatalogQuery
                            .splitGenres(mergedGenre).take(6)
                    }.forEach { genre ->
                            NovaChip(genre, false, neonGlow = true) { onSearch(genre) }
                        }
                }
            }
        }
        // Facts card: type/year/runtime/genre/director/seasons/
        // rating/category/quality/added — only known values show.
        if (detail.type != ContentType.LIVE) {
            item(key = "facts", contentType = "facts") {
                val categoryName = remember(
                    state.catalog, detail.categoryId, detail.type,
                ) {
                    val catalog = state.catalog
                    val categories = when (detail.type) {
                        ContentType.VOD -> catalog?.vodCategories
                        ContentType.SERIES -> catalog?.seriesCategories
                        ContentType.LIVE -> catalog?.liveCategories
                    }.orEmpty()
                    categories.firstOrNull {
                        it.id == detail.categoryId
                    }?.name.orEmpty()
                }
                val facts = remember(
                    detail, mergedGenre, categoryName, seriesDetail,
                ) {
                    MediumLater.detailFacts(
                        item = detail,
                        genre = mergedGenre,
                        categoryName = categoryName,
                        seasonCount = seriesDetail?.seasons?.size ?: 0,
                        episodeCount = seriesDetail?.episodes?.size ?: 0,
                        ratingLabel = ImdbRatings.ratingFor(detail)
                            ?.let {
                                "IMDb %.1f".format(
                                    java.util.Locale.US, it,
                                )
                            } ?: TmdbRatings.ratingFor(detail)?.let {
                                "TMDB %.1f".format(
                                    java.util.Locale.US, it,
                                )
                            } ?: "",
                    )
                }
                if (facts.isNotEmpty()) {
                    // Stylish collapsible Facts (v1.2.140 compact;
                    // v1.2.144 Mohammed: more stylish, NO words cut
                    // off). Collapsed: aurora tick + Facts + a
                    // summary that wraps instead of ellipsizing.
                    // Expanded: two-column cells with the label
                    // above the value, so long genre / director /
                    // category values wrap in full — never "…".
                    // Same spring as the season picker; animation
                    // v2 definitions untouched.
                    var factsExpanded by remember(detail.id) {
                        mutableStateOf(false)
                    }
                    val factsChevron by animateFloatAsState(
                        targetValue = if (factsExpanded) 180f else 0f,
                        animationSpec = spring(
                            dampingRatio = 0.72f, stiffness = 400f,
                        ),
                        label = "factsChevron",
                    )
                    val factsSummary = remember(facts) {
                        listOf("Year", "Runtime", "Seasons", "Genre")
                            .mapNotNull { label ->
                                facts.firstOrNull {
                                    it.first == label
                                }?.second?.let { value ->
                                    if (label == "Seasons") {
                                        "$value seasons"
                                    } else {
                                        value
                                    }
                                }
                            }
                            .take(3)
                            .joinToString(" · ")
                    }
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp),
                        cornerRadius = 20.dp,
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .clickable {
                                        factsExpanded = !factsExpanded
                                    }
                                    .padding(
                                        horizontal = 16.dp,
                                        vertical = 10.dp,
                                    ),
                                verticalAlignment =
                                    Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .width(4.dp)
                                        .height(24.dp)
                                        .clip(RoundedCornerShape(50))
                                        // Shared token: every
                                        // section tick matches
                                        // this Facts line.
                                        .background(
                                            NovaColors.accentGradientVertical,
                                        ),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "Facts",
                                    style = MaterialTheme.typography
                                        .titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme
                                        .onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                if (!factsExpanded &&
                                    factsSummary.isNotBlank()
                                ) {
                                    Text(
                                        factsSummary,
                                        style = MaterialTheme.typography
                                            .bodyMedium,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(start = 14.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                } else {
                                    Spacer(Modifier.weight(1f))
                                }
                                Box(
                                    Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(
                                            MaterialTheme.colorScheme
                                                .onSurface
                                                .copy(alpha = 0.07f),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.KeyboardArrowDown,
                                        contentDescription = if (factsExpanded) {
                                            "Collapse facts"
                                        } else {
                                            "Expand facts"
                                        },
                                        tint = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .graphicsLayer {
                                                rotationZ = factsChevron
                                            },
                                    )
                                }
                            }
                            AnimatedVisibility(
                                visible = factsExpanded,
                                enter = expandVertically(
                                    spring(
                                        dampingRatio = 0.85f,
                                        stiffness = 380f,
                                    ),
                                ) + fadeIn(tween(160)),
                                exit = shrinkVertically(
                                    spring(
                                        dampingRatio = 0.9f,
                                        stiffness = 420f,
                                    ),
                                ) + fadeOut(tween(120)),
                            ) {
                                Column(
                                    modifier = Modifier.padding(
                                        start = 14.dp, end = 14.dp,
                                        bottom = 14.dp,
                                    ),
                                    verticalArrangement =
                                        Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(1.dp)
                                            .background(
                                                Brush.horizontalGradient(
                                                    listOf(
                                                        NovaColors.Violet
                                                            .copy(alpha = 0.55f),
                                                        NovaColors.Magenta
                                                            .copy(alpha = 0.4f),
                                                        NovaColors.Cyan
                                                            .copy(alpha = 0.55f),
                                                    ),
                                                ),
                                            ),
                                    )
                                    // Smart stack (Mohammed: no wasted
                                    // space, no cutoff): two masonry
                                    // columns balanced by estimated
                                    // cell height, each cell natural
                                    // height — a short fact (Year)
                                    // never leaves a tall empty gap
                                    // beside a long one (Genre /
                                    // Category), and values wrap in
                                    // full, never ellipsized.
                                    val factColumns = remember(facts) {
                                        val columns = listOf(
                                            ArrayList<Pair<String, String>>(),
                                            ArrayList<Pair<String, String>>(),
                                        )
                                        val heights = intArrayOf(0, 0)
                                        for (fact in facts) {
                                            // ~17 chars/line at half
                                            // width; label + padding
                                            // count as 2 units.
                                            val lines = maxOf(
                                                1,
                                                (fact.second.length + 16) / 17,
                                            )
                                            val target =
                                                if (heights[0] <= heights[1]) {
                                                    0
                                                } else {
                                                    1
                                                }
                                            columns[target] += fact
                                            heights[target] += lines + 2
                                        }
                                        columns
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement =
                                            Arrangement.spacedBy(8.dp),
                                        verticalAlignment =
                                            Alignment.Top,
                                    ) {
                                        factColumns.forEach { columnFacts ->
                                            Column(
                                                modifier =
                                                    Modifier.weight(1f),
                                                verticalArrangement =
                                                    Arrangement.spacedBy(8.dp),
                                            ) {
                                                columnFacts.forEach {
                                                    (label, value) ->
                                                    Column(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(
                                                                RoundedCornerShape(
                                                                    14.dp,
                                                                ),
                                                            )
                                                            .background(
                                                                MaterialTheme
                                                                    .colorScheme
                                                                    .onSurface
                                                                    .copy(
                                                                        alpha =
                                                                            0.045f,
                                                                    ),
                                                            )
                                                            .border(
                                                                0.75.dp,
                                                                MaterialTheme
                                                                    .colorScheme
                                                                    .outlineVariant
                                                                    .copy(
                                                                        alpha =
                                                                            0.45f,
                                                                    ),
                                                                RoundedCornerShape(
                                                                    14.dp,
                                                                ),
                                                            )
                                                            .padding(
                                                                horizontal =
                                                                    12.dp,
                                                                vertical =
                                                                    9.dp,
                                                            ),
                                                    ) {
                                                        Text(
                                                            label.uppercase(),
                                                            style =
                                                                MaterialTheme
                                                                    .typography
                                                                    .labelSmall,
                                                            fontWeight =
                                                                FontWeight
                                                                    .Bold,
                                                            color = NovaColors
                                                                .Magenta
                                                                .copy(
                                                                    alpha =
                                                                        0.9f,
                                                                ),
                                                            letterSpacing =
                                                                0.8.sp,
                                                        )
                                                        Spacer(
                                                            Modifier
                                                                .height(3.dp),
                                                        )
                                                        Text(
                                                            value,
                                                            style =
                                                                MaterialTheme
                                                                    .typography
                                                                    .bodyMedium,
                                                            fontWeight =
                                                                FontWeight
                                                                    .SemiBold,
                                                            color =
                                                                MaterialTheme
                                                                    .colorScheme
                                                                    .onSurface,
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
                }
            }
        }
        // Cast row: photo (or initial avatar), name, character. Tap a
        // person to see their other titles on this server.
        // TMDB cast photos: one request per title (IMDb-ID meta, else
        // TMDB title search). Server photos win; per-person fallback
        // (TVmaze/Wikidata/Openverse) fills the rest.
        if (castMembers.isNotEmpty()) {
            item(key = "castHeader", contentType = "header") {
                SectionHeader("Cast")
            }
            item(key = "castRow", contentType = "row") {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(castMembers, key = { CatalogQuery.personKey(it.name) }, contentType = { "cast" }) { member ->
                        Column(
                            modifier = Modifier
                                // Every cast card is the SAME width so
                                // avatar spacing stays consistent; the
                                // character pill is one row — full name
                                // when it fits, first name only when
                                // the full name would wrap.
                                .width(102.dp)
                                .clickable { onOpenActorState.value(member) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            PersonAvatar(
                                name = CatalogQuery.canonicalPersonName(member.name),
                                photoUrl = castPhotoByKey[
                                    CatalogQuery.personKey(member.name)
                                ].orEmpty(),
                                size = 76.dp,
                            )
                            Spacer(Modifier.height(8.dp))
                            // Fixed TOTAL text height: actor name is
                            // max two names on one row and the
                            // character pill is one row directly
                            // under it, so the row height never
                            // changes and Director is never pushed.
                            Column(
                                modifier = Modifier.height(46.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                PersonDisplayName(member.name, maxWidth = 102.dp)
                                if (member.character.isNotBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    CharacterPill(member.character)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (directors.isNotEmpty()) {
            item(key = "directorHeader", contentType = "header") {
                // Cast and Director are one people block: keep them
                // close when Cast is present. The cast row above has
                // a fixed height, so this cannot move with cast names.
                SectionHeader(
                    "Director",
                    topPadding = if (castMembers.isNotEmpty()) 2.dp else 18.dp,
                )
            }
            item(key = "directorRow", contentType = "row") {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(directors, key = { CatalogQuery.personKey(it) }, contentType = { "cast" }) { director ->
                        val knownPhoto = directorPhotoByKey[
                            CatalogQuery.personKey(director)
                        ].orEmpty()
                        Column(
                            modifier = Modifier
                                .width(92.dp)
                                .clickable {
                                    onOpenActorState.value(
                                        CastMember(director, photoUrl = knownPhoto)
                                    )
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            PersonAvatar(
                                name = CatalogQuery.canonicalPersonName(director),
                                photoUrl = knownPhoto,
                                size = 64.dp,
                            )
                            Spacer(Modifier.height(8.dp))
                            // Max two names, one row, fixed-height
                            // slot so the section below never moves.
                            Box(modifier = Modifier.height(24.dp), contentAlignment = Alignment.TopCenter) {
                                PersonDisplayName(director, maxWidth = 92.dp)
                            }
                        }
                    }
                }
            }
        }

        // Live EPG
        if (detail.type == ContentType.LIVE) {
            if (shortEpg.isNotEmpty()) {
                item(key = "epgHeader", contentType = "header") { SectionHeader("Now & next") }
                items(shortEpg.take(4), key = { "epg_${it.start}_${it.title}" }, contentType = { "epg" }) { program ->
                    EpgRow(
                        program = program,
                        canCatchup = Catchup.canBuildUrl(detail) &&
                            Catchup.programmeState(
                                detail, program,
                                System.currentTimeMillis() / 1000,
                            ) in setOf(
                                Catchup.ProgrammeState.PAST_PLAYABLE,
                                Catchup.ProgrammeState.NOW,
                            ),
                        onCatchup = {
                            vm.catchupRequest(detail, program)?.let(onPlay)
                        },
                        onRemind = if (program.start > System.currentTimeMillis() / 1000) {
                            {
                                if (android.os.Build.VERSION.SDK_INT < 33) {
                            NovaToast.makeText(
                                context,
                                "App language needs Android 13+",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        }
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                                    notifPermission.launch(
                                        android.Manifest.permission.POST_NOTIFICATIONS
                                    )
                                }
                                val ok = vm.addReminder(detail, program)
                                NovaToast.makeText(
                                    context,
                                    if (ok) "Reminder set for ${program.title}"
                                    else "Too late for a reminder",
                                    NovaToast.LENGTH_SHORT,
                                ).show()
                            }
                        } else null,
                    )
                }
            } else {
                item {
                    Text(
                        "No programme guide available for this channel.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            item {
                val scope = rememberCoroutineScope()
                GlassButton(
                    text = if (fullEpg == null) {
                        "Full programme guide"
                    } else {
                        "Hide guide"
                    },
                    onClick = {
                        if (fullEpg == null) {
                            loadingGuide = true
                            scope.launch {
                                fullEpg = vm.fetchFullEpg(detail.id)
                                loadingGuide = false
                            }
                        } else {
                            fullEpg = null
                        }
                    },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                if (loadingGuide) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    )
                }
            }
            fullEpg?.let { guide ->
                if (guide.isEmpty()) {
                    item {
                        Text(
                            "The full guide is empty for this channel.",
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                } else {
                    items(guide, key = { "guide_${it.start}_${it.title}" }, contentType = { "epg" }) { program ->
                        EpgRow(
                            program = program,
                            canCatchup = Catchup.canBuildUrl(detail) &&
                                Catchup.programmeState(
                                    detail, program,
                                    System.currentTimeMillis() / 1000,
                                ) in setOf(
                                    Catchup.ProgrammeState.PAST_PLAYABLE,
                                    Catchup.ProgrammeState.NOW,
                                ),
                            onCatchup = {
                                vm.catchupRequest(detail, program)?.let(onPlay)
                            },
                        )
                    }
                }
            }
        }

        // Series seasons & episodes
        if (detail.type == ContentType.SERIES) {
            seriesError?.let { error ->
                item {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(error, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            seriesDetail?.let { sd ->
                item {
                    // Connected expand/collapse season picker (Mohammed,
                    // 2026-12-14): header + season list are ONE box.
                    SeasonPicker(
                        seasons = sd.seasons,
                        selectedSeason = selectedSeason,
                        episodeCounts = episodeCounts,
                        onSelect = { selectedSeason = it },
                    )
                }
                val episodes = seasonEpisodes
                if (episodes.isNotEmpty()) {
                    item {
                        GlassButton(
                            text = "Download Season $selectedSeason " +
                                "(${episodes.size} episodes)",
                            icon = Icons.Filled.Download,
                            onClick = {
                                val started = vm.downloadSeason(
                                    episodes.map { episode ->
                                        vm.playRequestForEpisode(
                                            detail, episode, sd.episodes,
                                        )
                                    },
                                )
                                NovaToast.makeText(
                                    context,
                                    when {
                                        started > 0 ->
                                            "Downloading $started episodes " +
                                                "one at a time"
                                        else ->
                                            "Season already downloaded " +
                                                "or can't be downloaded"
                                    },
                                    NovaToast.LENGTH_SHORT,
                                ).show()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        )
                    }
                }
                if (episodes.isEmpty() && !loadingDetail) {
                    item {
                        Text(
                            "No episodes found for this season.",
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                itemsIndexed(
                    episodes,
                    key = { _, episode -> episode.id },
                    contentType = { _, _ -> "episode" },
                ) { index, episode ->
                    val detailState =
                        androidx.compose.runtime.rememberUpdatedState(detail)
                    val episodesState =
                        androidx.compose.runtime.rememberUpdatedState(sd.episodes)
                    EpisodeRow(
                        episode = episode,
                        index = index,
                        onPlay = remember(episode.id) {
                            {
                                onPlayState.value(
                                    vm.playRequestForEpisode(
                                        detailState.value, episode,
                                        episodesState.value,
                                    )
                                )
                            }
                        },
                        onDownload = remember(episode.id) {
                            {
                                val ok = vm.download(
                                    vm.playRequestForEpisode(
                                        detailState.value, episode,
                                        episodesState.value,
                                    )
                                )
                                NovaToast.makeText(
                                    context,
                                    if (ok) "Download started" else "This stream can't be downloaded",
                                    NovaToast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        watched = (episode.season to episode.episodeNum) in
                            watchedEpisodeSet,
                        onToggleWatched = remember(episode.id) {
                            {
                                vm.toggleEpisodeWatched(
                                    detailState.value, episode,
                                )
                            }
                        },
                        isNew = episode.id in newEpisodeIdSet,
                    )
                }
            }
        }

        // Franchise: complete sequels/prequels/spin-offs from
        // the whole catalog, in release order (v1.2.143).
        if (detail.type != ContentType.LIVE && franchise.isNotEmpty()) {
            item(key = "franchiseHeader", contentType = "header") {
                SectionHeader("Franchise")
            }
            item(key = "franchiseRow", contentType = "row") {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(
                        franchise,
                        key = { "fr_${it.type}_${it.id}" },
                        contentType = { "card" },
                    ) { entry ->
                        val entryKey = "${entry.type}_${entry.id}"
                        ItemGridCard(
                            item = entry,
                            isFavorite = entryKey in state.favoriteKeys,
                            onClick = {
                                onOpenItemState.value(entry, franchise)
                            },
                            onToggleFavorite = { vm.toggleFavorite(entry) },
                            modifier = Modifier.width(130.dp),
                            watched = entryKey in state.watchedKeys,
                            badgeLabel = browseBadgeLabel(state, entry),
                        )
                    }
                }
            }
        }

        // More Like This (v1.2.52, revived Batch C): computed once
        // at open off-main and cached in the VM, with fallbacks so
        // it fills and a reason under every card; this row only
        // renders the result, never triggers work on scroll.
        if (detail.type != ContentType.LIVE) {
            item(key = "similarHeader", contentType = "header") { SectionHeader("More Like This") }
            item(key = "similarRow", contentType = "row") {
                val similarList = similar
                if (similarList == null) {
                    Box(Modifier.heightIn(min = 240.dp)) {
                        Text(
                            "Finding similar titles…",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                } else if (similarList.isEmpty()) {
                    Box(Modifier.heightIn(min = 240.dp)) {
                        Text(
                            "No similar titles found on your server.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                } else {
                    androidx.compose.foundation.lazy.LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(similarList, key = { "sim_${it.item.type}_${it.item.id}" }, contentType = { "card" }) { explained ->
                            val sim = explained.item
                            val simKey = "${sim.type}_${sim.id}"
                            val similarState =
                                androidx.compose.runtime.rememberUpdatedState(similarList)
                            Column(modifier = Modifier.width(130.dp)) {
                                ItemGridCard(
                                    item = sim,
                                    isFavorite = simKey in state.favoriteKeys,
                                    onClick = remember(simKey) {
                                        {
                                            onOpenItemState.value(
                                                sim,
                                                similarState.value
                                                    .map { it.item },
                                            )
                                        }
                                    },
                                    onToggleFavorite = remember(simKey) {
                                        { vm.toggleFavorite(sim) }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    watched = simKey in state.watchedKeys,
                                    badgeLabel = browseBadgeLabel(state, sim),
                                    versionsCount = state
                                        .versionsByItemKey[simKey]?.size ?: 0,
                                )
                                ReasonText(explained.reason)
                            }
                        }
                    }
                }
            }
        }

        item(key = "bottomSpacer", contentType = "spacer") { Spacer(Modifier.height(32.dp)) }
    }
    if (showMoreActions) {
        // Mark watched + Add to group moved here from the old
        // second chip row (v1.2.164 glass action layout).
        NovaDialog(
            onDismissRequest = { showMoreActions = false },
            icon = Icons.Filled.MoreHoriz,
            title = "More actions",
            subtitle = detail.name,
            buttons = {
                GlassButton(
                    text = "Close",
                    onClick = { showMoreActions = false },
                    modifier = Modifier.weight(1f),
                )
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(
                    text = if (vm.isWatched(detail)) {
                        "Watched \u2713"
                    } else {
                        "Mark watched"
                    },
                    icon = Icons.Filled.Check,
                    neonGlow = true,
                    onClick = {
                        vm.toggleWatched(detail)
                        showMoreActions = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                GlassButton(
                    text = "Add to group",
                    icon = Icons.Filled.Add,
                    neonGlow = true,
                    onClick = {
                        showMoreActions = false
                        showGroups = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    if (showGroups) {
        FavGroupsDialog(vm, state, item = detail, onDismiss = { showGroups = false })
    }
    if (showVersions) {
        val versions = state.versionsByItemKey[
            Taste.itemKey(detail)
        ].orEmpty().ifEmpty { listOf(detail) }
        VersionsDialog(
            title = detail.name,
            versions = versions,
            currentItemId = detail.id,
            onWarm = { vm.warmVersions(detail, versions) },
            categoryNames = remember(state.catalog, detail.type) {
                val cats = when (detail.type) {
                    ContentType.VOD -> state.catalog?.vodCategories
                    ContentType.SERIES -> state.catalog?.seriesCategories
                    ContentType.LIVE -> state.catalog?.liveCategories
                }.orEmpty()
                cats.associate { it.id to it.name }
            },
            onPick = { version ->
                showVersions = false
                if (version.id != detail.id) {
                    onOpenItemState.value(version, versions)
                }
            },
            onDismiss = { showVersions = false },
        )
    }
    if (showTrailer) {
        Box(modifier = Modifier.fillMaxSize()) {
            TrailerScreen(vm = vm, item = detail, onBack = { showTrailer = false })
        }
    }
}

@Composable
private fun EpgRow(
    program: EpgProgram,
    canCatchup: Boolean,
    onCatchup: () -> Unit,
    onRemind: (() -> Unit)? = null,
) {
    val now = System.currentTimeMillis() / 1000
    val isNow = program.start <= now && now < program.end
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        cornerRadius = 18.dp,
        onClick = if (canCatchup) onCatchup else null,
        contentPadding = PaddingValues(14.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${formatEpochTime(program.start)} – ${formatEpochTime(program.end)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (isNow) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "ON NOW",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (canCatchup) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (isNow) "Tap to start over" else "Tap to watch catch-up",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    program.title,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                if (onRemind != null) {
                    IconButton(onClick = onRemind, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.Filled.Notifications,
                            contentDescription = "Remind me 5 minutes before",
                        )
                    }
                }
            }
            if (program.description.isNotBlank()) {
                Text(
                    program.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isNow && program.end > program.start) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = {
                        ((now - program.start).toFloat() /
                            (program.end - program.start).toFloat()).coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun SeasonPicker(
    seasons: List<Int>,
    selectedSeason: Int?,
    episodeCounts: Map<Int, Int>,
    onSelect: (Int) -> Unit,
) {
    var expanded by remember(seasons) { mutableStateOf(false) }
    val chevron by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f),
        label = "seasonChevron",
    )
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
        cornerRadius = 20.dp,
        contentPadding = PaddingValues(0.dp),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    // No number badge beside the label (Mohammed,
                    // 2026-12-17): the circle repeated the season
                    // number already in "Season 4". The label uses
                    // the cast-name gradient (white -> pink -> cyan).
                    Text(
                        "Season ${selectedSeason ?: seasons.firstOrNull() ?: ""}",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            brush = Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.onSurface,
                                    Color(0xFFFFB3C7),
                                    Color(0xFF9BE7FF),
                                ),
                            ),
                        ),
                    )
                    val count = episodeCounts[selectedSeason] ?: 0
                    Text(
                        "$count episodes · tap to ${if (expanded) "collapse" else "expand"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) "Collapse seasons" else "Expand seasons",
                    modifier = Modifier.graphicsLayer { rotationZ = chevron },
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 380f)) + fadeIn(tween(160)),
                exit = shrinkVertically(spring(dampingRatio = 0.9f, stiffness = 420f)) + fadeOut(tween(120)),
            ) {
                Column(modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
                    Box(
                        Modifier.fillMaxWidth().height(1.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    )
                    seasons.forEach { season ->
                        val selected = season == selectedSeason
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .then(
                                    if (selected) Modifier.background(NovaColors.accentGradient)
                                    else Modifier
                                )
                                .clickable {
                                    onSelect(season)
                                    expanded = false
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Same duplicate-number removal as the
                            // header: no circle badge, gradient label
                            // like cast names (white on the selected
                            // gradient row for contrast).
                            Text(
                                "Season $season",
                                style = if (selected) {
                                    MaterialTheme.typography.bodyLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                    )
                                } else {
                                    MaterialTheme.typography.bodyLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        brush = Brush.horizontalGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.onSurface,
                                                Color(0xFFFFB3C7),
                                                Color(0xFF9BE7FF),
                                            ),
                                        ),
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = "Selected season",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                "${episodeCounts[season] ?: 0} eps",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!selected && season != seasons.lastOrNull()) {
                            Box(
                                Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp).height(1.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Episode title with the E badge beside its first line and any
 * following lines flowing full width UNDER the badge (Mohammed,
 * 2026-12-17): never cut off, never stacked narrow, never behind
 * Play. Plain Row/Column of normal Texts only -- no inline
 * placeholders -- so layout height is always real and nothing can
 * overlap. Split/scale measured once per title/width and
 * remembered.
 *
 * Long dotted filename titles ("The.Lord.of.the.Rings...") are one
 * unbreakable token: the old word-split forced the whole token onto
 * the first line with softWrap off, so it ran cut off behind the
 * Play button (2026-12-18 screenshot). Now separators become spaces
 * for display and any still-too-long token is split by measured
 * characters, so every line provably fits its width.
 */
@Composable
private fun EpisodeTitleText(title: String, episodeNum: Int) {
    // Remembered style (v1.2.133 stutter fix): a fresh copy() +
    // brush every recomposition invalidated the measured-layout
    // remember below, so EVERY visible episode card re-ran its
    // multi-scale text measurement on every state update during
    // entry/scroll. Animation untouched; layout identical.
    val bodyLarge = MaterialTheme.typography.bodyLarge
    val baseStyle = remember(bodyLarge) {
        bodyLarge.copy(
            fontSize = 15.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Bold,
            brush = Brush.horizontalGradient(
                listOf(
                    Color(0xFFFF5CA8),
                    Color(0xFFB388FF),
                    Color(0xFF4DD8FF),
                ),
            ),
        )
    }
    val badgeLabel = "E$episodeNum"
    val badgeWidth = 34 + (badgeLabel.length - 2).coerceAtLeast(0) * 8
    val display = remember(title) { EpisodeTitles.displayTitle(title) }
    androidx.compose.foundation.layout.BoxWithConstraints {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val fullPx = with(density) { maxWidth.toPx() }.toInt()
        val firstPx = (fullPx -
            with(density) { (badgeWidth + 6).dp.toPx() }.toInt())
            .coerceAtLeast(1)
        // (scale, lines): first line beside the badge, the rest
        // full width under it. Prefer the largest scale that keeps
        // the title to two lines; a freak-long title wraps to more
        // lines at the smallest scale instead of cutting off.
        val layout = remember(display, baseStyle, fullPx, density.fontScale) {
            val words = display.split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .ifEmpty { listOf(display) }
            var chosen: Pair<Float, List<String>> =
                0.68f to listOf(display)
            for (candidate in listOf(1f, 0.93f, 0.86f, 0.79f, 0.72f, 0.68f)) {
                val style = baseStyle.copy(
                    fontSize = baseStyle.fontSize * candidate,
                    lineHeight = baseStyle.lineHeight * candidate,
                )
                fun fits(text: String, widthPx: Int): Boolean =
                    text.isEmpty() || !measurer.measure(
                        text = text,
                        style = style,
                        maxLines = 1,
                        constraints = Constraints(maxWidth = widthPx),
                    ).hasVisualOverflow
                // Longest prefix of [word] that fits [widthPx]
                // (at least one character, so progress is certain).
                fun splitWord(word: String, widthPx: Int): Pair<String, String> {
                    if (fits(word, widthPx)) return word to ""
                    var lo = 1
                    var hi = word.length
                    while (lo < hi) {
                        val mid = (lo + hi + 1) / 2
                        if (fits(word.substring(0, mid), widthPx)) lo = mid
                        else hi = mid - 1
                    }
                    return word.substring(0, lo) to word.substring(lo)
                }
                // Greedy measured lines: first beside the badge,
                // then full width under it. A token wider than its
                // line is character-split, never overflowed.
                val queue = ArrayDeque(words)
                val lines = mutableListOf<String>()
                var widthPx = firstPx
                while (queue.isNotEmpty()) {
                    var line = ""
                    while (queue.isNotEmpty()) {
                        val word = queue.first()
                        val joined =
                            if (line.isEmpty()) word else "$line $word"
                        when {
                            fits(joined, widthPx) -> {
                                line = joined
                                queue.removeFirst()
                            }
                            line.isEmpty() -> {
                                val (head, tail) = splitWord(word, widthPx)
                                line = head
                                queue.removeFirst()
                                if (tail.isNotEmpty()) queue.addFirst(tail)
                                break
                            }
                            else -> break
                        }
                    }
                    if (line.isNotEmpty()) lines.add(line)
                    widthPx = fullPx.coerceAtLeast(1)
                }
                chosen = candidate to lines.ifEmpty { listOf(display) }
                if (lines.size <= 2) break
            }
            chosen
        }
        val (scale, lines) = layout
        val style = baseStyle.copy(
            fontSize = baseStyle.fontSize * scale,
            lineHeight = baseStyle.lineHeight * scale,
        )
        Column {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .height(22.dp)
                        .width(badgeWidth.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(NovaColors.accentGradientDiagonal),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        badgeLabel,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                        ),
                        maxLines = 1,
                        softWrap = false,
                        textAlign =
                            androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    lines.first(),
                    style = style,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.weight(1f),
                )
            }
            lines.drop(1).forEach { line ->
                Text(
                    line,
                    style = style,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    }
}
@Composable
private fun EpisodeRow(
    episode: Episode,
    index: Int,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    watched: Boolean = false,
    onToggleWatched: () -> Unit = {},
    isNew: Boolean = false,
) {
    // Approved episode preview (Mohammed, 2026-12-17): thumbnail
    // left; E badge beside the full flowing gradient title; the
    // time/date in a centred gradient pill below the title (no
    // clock icon, clear gap, never overlapping); Play stacked
    // above download with a small balanced gap; then the smaller
    // complete-sentence description with gradient Read more.
    // Static layout only, summary/title scale remembered, so
    // episode scrolling stays stutter-free.
    GlassCard(
        onClick = onPlay,
        pressScale = 0.955f,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .bouncyEntrance(index),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(10.dp),
    ) {
        Column {
        Row(
            verticalAlignment = Alignment.Top,
        ) {
            Box {
                PosterImage(
                    url = episode.icon,
                    type = ContentType.SERIES,
                    thumb = true,
                    modifier = Modifier
                        .size(width = 104.dp, height = 64.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
                // Watched toggle on the thumbnail corner: same card
                // height/layout as the approved episode design.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(
                            if (watched) {
                                NovaColors.accentGradient
                            } else {
                                Brush.linearGradient(
                                    listOf(
                                        Color.Black.copy(alpha = 0.55f),
                                        Color.Black.copy(alpha = 0.55f),
                                    )
                                )
                            }
                        )
                        .clickable { onToggleWatched() }
                        .semantics {
                            contentDescription = if (watched) {
                                "Watched. Tap to mark unwatched"
                            } else {
                                "Mark episode watched"
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = Color.White.copy(
                            alpha = if (watched) 1f else 0.65f
                        ),
                        modifier = Modifier.size(16.dp),
                    )
                }
                if (isNew) {
                    NewBadge(
                        "NEW",
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(4.dp),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                    EpisodeTitleText(episode.title, episode.episodeNum)
                    val meta = remember(
                        episode.durationSecs, episode.releaseDate,
                    ) {
                        listOf(
                            formatDuration(episode.durationSecs),
                            episode.releaseDate.take(10),
                        ).filter { it.isNotBlank() }.joinToString(" · ")
                    }
                    if (meta.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .wrapContentWidth()
                                .clip(RoundedCornerShape(50))
                                .border(
                                    width = 1.dp,
                                    brush = Brush.horizontalGradient(
                                        listOf(
                                            Color(0xFFFF5CA8),
                                            Color(0xFFB388FF),
                                            Color(0xFF4DD8FF),
                                        ),
                                    ),
                                    shape = RoundedCornerShape(50),
                                )
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                meta,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    brush = Brush.horizontalGradient(
                                        listOf(
                                            Color(0xFFFF5CA8),
                                            Color(0xFFB388FF),
                                            Color(0xFF4DD8FF),
                                        ),
                                    ),
                                ),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Visible,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
            }
            Spacer(Modifier.width(8.dp))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(NovaColors.accentGradientDiagonal),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = "Play episode",
                        tint = Color.White,
                    )
                }
                Spacer(Modifier.height(4.dp))
                IconButton(
                    onClick = onDownload,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        Icons.Filled.Download,
                        contentDescription = "Download episode",
                    )
                }
            }
        }
        if (episode.plot.isNotBlank()) {
            val summary = remember(episode.id, episode.plot) {
                episodeSummary(episode.plot)
            }
            var showFullPlot by remember(episode.id) { mutableStateOf(false) }
            val plotInteraction = remember(episode.id) {
                MutableInteractionSource()
            }
            val plotText = remember(summary) {
                if (!summary.trimmed) {
                    AnnotatedString(summary.text)
                } else {
                    buildAnnotatedString {
                        append(summary.text)
                        append("  ")
                        withStyle(
                            SpanStyle(
                                brush = Brush.horizontalGradient(
                                    listOf(
                                        Color(0xFFFF5CA8),
                                        Color(0xFFB388FF),
                                        Color(0xFF4DD8FF),
                                    ),
                                ),
                                fontWeight = FontWeight.Bold,
                            ),
                        ) { append("Read more") }
                    }
                }
            }
            Text(
                plotText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // Compact card: at most four lines, static height
                // from the first frame (no layout animation).
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .then(
                        if (summary.trimmed) {
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(
                                    interactionSource = plotInteraction,
                                    indication = null,
                                ) { showFullPlot = true }
                                .semantics {
                                    contentDescription =
                                        "Read full episode description"
                                }
                        } else {
                            Modifier
                        },
                    ),
            )
            if (showFullPlot) {
                val meta = listOf(
                    "E${episode.episodeNum}",
                    formatDuration(episode.durationSecs),
                    episode.releaseDate.take(10),
                ).filter { it.isNotBlank() }.joinToString(" · ")
                NovaDialog(
                    onDismissRequest = { showFullPlot = false },
                    icon = Icons.Filled.Description,
                    title = episode.title,
                    subtitle = meta,
                    buttons = {
                        GlassButton(
                            text = "Close",
                            onClick = { showFullPlot = false },
                            modifier = Modifier.weight(1f), compact = true,
                        )
                        GradientButton(
                            text = "Play", fitText = true,
                            modifier = Modifier.weight(1.15f),
                            onClick = {
                                showFullPlot = false
                                onPlay()
                            },
                        )
                    },
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        NovaDialogText(episode.plot.trim())
                    }
                }
            }
        }
        }
    }
}

// ---------------------------------------------------------------- Profiles

/** System back / swipe-back on Manage profiles returns to the
 *  underlying section (Settings or Home) instead of quitting the
 *  app. Disabled while a dialog is open — dialogs handle their
 *  own back — and on first run (no profiles yet, nowhere to go). */
internal fun profilesBackEnabled(
    canGoBack: Boolean,
    showEditor: Boolean,
    confirmDelete: Boolean,
): Boolean = canGoBack && !showEditor && !confirmDelete

@Composable
fun ProfilesScreen(
    vm: AppViewModel,
    state: UiState,
    canGoBack: Boolean,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    var editing by remember { mutableStateOf<Profile?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Profile?>(null) }

    BackHandler(
        enabled = profilesBackEnabled(canGoBack, showEditor, confirmDelete != null),
    ) { onBack() }

    Box(modifier = Modifier.fillMaxSize()) {
        AmbientBackdrop(modifier = Modifier.fillMaxSize())
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canGoBack) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
            NovaLogo(size = 52.dp)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Streamora",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    "Player only — add your own Xtream Codes account or M3U playlist. " +
                        "No content or servers are included.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            itemsIndexed(state.profiles, key = { _, it -> it.id }, contentType = { _, _ -> "profile" }) { profileIndex, profile ->
                val isActive = profile.id == state.activeProfileId
                GlassCard(
                    onClick = {
                        vm.switchProfile(profile.id)
                        onDone()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    profile.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                if (isActive) {
                                    Spacer(Modifier.width(8.dp))
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = "Active",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Text(
                                if (profile.type == ProfileType.XTREAM) {
                                    "${profile.server} · ${profile.username}"
                                } else {
                                    "M3U playlist"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // Reorder: persisted list order is the
                        // display/switch order everywhere.
                        IconButton(
                            onClick = { vm.moveProfile(profile.id, -1) },
                            enabled = profileIndex > 0,
                        ) {
                            Text("↑", style = MaterialTheme.typography.titleMedium)
                        }
                        IconButton(
                            onClick = { vm.moveProfile(profile.id, 1) },
                            enabled = profileIndex < state.profiles.lastIndex,
                        ) {
                            Text("↓", style = MaterialTheme.typography.titleMedium)
                        }
                        IconButton(onClick = {
                            editing = profile
                            showEditor = true
                        }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit profile")
                        }
                        IconButton(onClick = { confirmDelete = profile }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete profile")
                        }
                    }
                }
            }
            item {
                GradientButton(
                    text = "Add profile",
                    onClick = {
                        editing = null
                        showEditor = true
                    },
                    icon = Icons.Filled.Add,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        }
    }

    if (showEditor) {
        ProfileEditorDialog(
            vm = vm,
            existing = editing,
            onDismiss = { showEditor = false },
            onSaved = {
                showEditor = false
                onDone()
            },
        )
    }

    confirmDelete?.let { profile ->
        NovaDialog(
            onDismissRequest = { confirmDelete = null },
            icon = Icons.Filled.Delete,
            title = "Delete profile?",
            subtitle = "Profile",
            danger = true,
            buttons = {
                GlassButton(
                    text = "Cancel",
                    onClick = { confirmDelete = null },
                    modifier = Modifier.weight(1f), compact = true,
                )
                DangerButton(
                    text = "Delete",
                    icon = Icons.Filled.Delete,
                    onClick = {
                        vm.deleteProfile(profile.id)
                        confirmDelete = null
                    },
                    modifier = Modifier.weight(1.15f),
                )
            },
        ) {
            NovaDialogText(
                "\"${profile.name}\" and its saved login will be removed."
            )
        }
    }
}

@Composable
private fun ProfileEditorDialog(
    vm: AppViewModel,
    existing: Profile?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var type by remember { mutableStateOf(existing?.type ?: ProfileType.XTREAM) }
    var server by remember { mutableStateOf(existing?.server ?: "") }
    var username by remember { mutableStateOf(existing?.username ?: "") }
    var password by remember {
        mutableStateOf(existing?.let { vm.passwordFor(it) } ?: "")
    }
    var m3uUrl by remember { mutableStateOf(existing?.m3uUrl ?: "") }
    var backupServer by remember { mutableStateOf(existing?.backupServer ?: "") }
    var showPassword by remember(existing?.id) { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testOk by remember { mutableStateOf<Boolean?>(null) }
    var testDiagnostic by remember { mutableStateOf<LoginDiagnostic?>(null) }
    var alternatePreset by remember { mutableStateOf<String?>(null) }
    var workedPreset by remember { mutableStateOf<String?>(null) }
    var accountLink by remember { mutableStateOf("") }
    var linkMessage by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    fun applyAccountLink(raw: String) {
        val parsed = MediumLater.parseAccountLink(raw)
        if (parsed == null) {
            linkMessage = "That link was not recognised. Paste an " +
                "Xtream get.php link, an M3U playlist URL, or " +
                "\"server username password\"."
            return
        }
        type = parsed.type
        if (parsed.type == ProfileType.XTREAM) {
            server = parsed.server
            username = parsed.username
            if (parsed.password.isNotBlank()) password = parsed.password
        } else {
            m3uUrl = parsed.m3uUrl
        }
        if (name.isBlank() && parsed.name.isNotBlank()) {
            name = parsed.name
        }
        linkMessage = "Link applied — check the fields, then Save."
    }

    // QR scan via an installed scanner app (ZXing intent). No
    // camera permission or scanner library is bundled; without a
    // scanner app the paste field above takes the QR payload text.
    val qrLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val scanned = result.data?.getStringExtra("SCAN_RESULT")
        if (!scanned.isNullOrBlank()) {
            accountLink = scanned
            applyAccountLink(scanned)
        }
    }
    // M3U file import: copy into app storage so the profile keeps
    // working after the picked file moves; validate by parsing.
    val m3uFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = readImportTextCapped(
                            context.contentResolver
                                .openInputStream(uri),
                            MAX_M3U_IMPORT_BYTES,
                        )
                        val catalog = com.neo.novastream.data.XtreamApi(
                            AppSettings.DEFAULT_UA
                        ).parseM3u(text)
                        val dir = java.io.File(context.filesDir, "m3u")
                            .apply { mkdirs() }
                        val file = java.io.File(
                            dir,
                            "playlist_" + System.currentTimeMillis() +
                                ".m3u",
                        )
                        file.writeText(text)
                        val count = catalog.live.size +
                            catalog.vod.size + catalog.series.size
                        "file://${file.absolutePath}" to count
                    }
                }
                outcome.onSuccess { (fileUrl, count) ->
                    type = ProfileType.M3U
                    m3uUrl = fileUrl
                    if (name.isBlank()) name = "Imported playlist"
                    linkMessage = "Playlist file imported " +
                        "($count entries). Tap Save."
                }.onFailure {
                    linkMessage = "That file is not a readable " +
                        "M3U playlist."
                }
            }
        }
    }

    fun buildProfile(): Profile = Profile(
        id = existing?.id ?: vm.newProfileId(),
        name = name.ifBlank { "My profile" },
        type = type,
        server = server.trim(),
        username = username.trim(),
        passwordEnc = existing?.passwordEnc ?: "",
        m3uUrl = m3uUrl.trim(),
        backupServer = backupServer.trim(),
    )

    val valid = when (type) {
        ProfileType.XTREAM -> server.isNotBlank() && username.isNotBlank() && password.isNotBlank()
        ProfileType.M3U -> m3uUrl.isNotBlank()
    }

    NovaDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Filled.Person,
        title = if (existing == null) "Add profile" else "Edit profile",
        subtitle = "Your server login",
        buttons = {
            GlassButton(
                text = "Cancel", onClick = onDismiss,
                modifier = Modifier.weight(1f), compact = true,
            )
            GradientButton(
                text = if (existing == null) "Add profile" else "Save changes", fitText = true,
                modifier = Modifier.weight(1.15f),
                enabled = valid,
                onClick = {
                    vm.saveProfile(buildProfile(), password, makeActive = true)
                    onSaved()
                },
            )
        },
    ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // Cap the form, not the whole dialog: without this
                    // the tall editor pushed Cancel/Add below the
                    // screen, so a successful test looked like there
                    // was no way to save the new server.
                    .heightIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NovaChip(label = "Xtream Codes", selected = type == ProfileType.XTREAM, onClick = { type = ProfileType.XTREAM })
                    NovaChip(label = "M3U playlist", selected = type == ProfileType.M3U, onClick = { type = ProfileType.M3U })
                }
                // Paste an account link / QR payload, scan a QR with
                // an installed scanner, or import an M3U file.
                OutlinedTextField(
                    value = accountLink,
                    onValueChange = { accountLink = it },
                    label = { Text("Paste account link or QR text") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = novaFieldColors(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(
                        text = "Apply link", small = true, compact = true,
                        enabled = accountLink.isNotBlank(),
                        onClick = { applyAccountLink(accountLink) },
                    )
                    GlassButton(
                        text = "Scan QR", small = true, compact = true,
                        onClick = {
                            val intent = Intent(
                                "com.google.zxing.client.android.SCAN"
                            ).apply {
                                putExtra("SCAN_MODE", "QR_CODE_MODE")
                            }
                            runCatching { qrLauncher.launch(intent) }
                                .onFailure {
                                    linkMessage = "No QR scanner app " +
                                        "found — paste the QR text " +
                                        "above instead."
                                }
                        },
                    )
                    GlassButton(
                        text = "Import M3U file", small = true,
                        compact = true,
                        onClick = {
                            runCatching {
                                m3uFileLauncher.launch(arrayOf("*/*"))
                            }
                        },
                    )
                }
                linkMessage?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Profile name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = novaFieldColors(),
                )
                if (type == ProfileType.XTREAM) {
                    OutlinedTextField(
                        value = server,
                        onValueChange = { server = it },
                        label = { Text("Server (http://host:port)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                    )
                    if (server.trim().startsWith("http://", ignoreCase = true)) {
                        Text(
                            "HTTP server: login details travel unencrypted. Use HTTPS if your provider offers it.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                        ),
                        visualTransformation = if (showPassword) VisualTransformation.None
                        else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Filled.VisibilityOff
                                    else Icons.Filled.Visibility,
                                    contentDescription = if (showPassword) "Hide password" else "Show password",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                    )
                    LoginDiagnostics.passwordWhitespaceWarning(password)?.let { warning ->
                        Text(
                            warning,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    OutlinedTextField(
                        value = backupServer,
                        onValueChange = { backupServer = it },
                        label = { Text("Backup server (optional, auto-failover)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                    )
                } else {
                    OutlinedTextField(
                        value = if (m3uUrl.startsWith("file://")) {
                            "Imported playlist file"
                        } else m3uUrl,
                        onValueChange = { m3uUrl = it },
                        label = { Text("M3U playlist URL or imported file") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                    )
                }
                fun runTest(alternate: String? = null) {
                    testing = true
                    testResult = null
                    testDiagnostic = null
                    workedPreset = null
                    scope.launch {
                        vm.testProfile(buildProfile(), password, alternate)
                            .onSuccess { result ->
                                testOk = true
                                alternatePreset = null
                                if (alternate != null) workedPreset = alternate
                                val account = result.account
                                testResult = buildString {
                                    if (account != null) {
                                        append("Connected")
                                        if (result.viaBackup) append(" via backup server")
                                        append(". Status: ").append(account.status)
                                        if (account.expDate > 0) {
                                            append(", expires ")
                                            append(formatEpochDate(account.expDate))
                                        }
                                        append('.')
                                    } else {
                                        append("Playlist loaded successfully.")
                                    }
                                    if (alternate != null) {
                                        append(" The ").append(alternate)
                                        append(" user-agent worked on the same server.")
                                    }
                                    if (result.viaBackup && result.primaryErrorMessage != null) {
                                        append(" Primary failed: ")
                                        append(result.primaryErrorMessage)
                                    }
                                }
                            }
                            .onFailure { error ->
                                testOk = false
                                testResult = error.message ?: "Connection failed"
                                val htmlError = generateSequence(error) { it.cause }
                                    .filterIsInstance<LoginHtmlException>()
                                    .firstOrNull()
                                testDiagnostic = htmlError?.diagnostic
                                alternatePreset = if (htmlError != null && type == ProfileType.XTREAM) {
                                    LoginDiagnostics.alternatePreset(
                                        alternate ?: vm.currentUserAgentPreset()
                                    )
                                } else null
                            }
                        testing = false
                    }
                }
                GlassButton(
                    text = if (testing) "Testing…" else "Test connection",
                    onClick = { runTest() },
                    enabled = valid && !testing,
                    modifier = Modifier.fillMaxWidth(),
                )
                testResult?.let { result ->
                    Text(
                        result,
                        color = if (testOk == true) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                alternatePreset?.let { preset ->
                    GlassButton(
                        text = "Retry with $preset user agent",
                        onClick = { runTest(preset) },
                        enabled = valid && !testing,
                        modifier = Modifier.fillMaxWidth(),
                        compact = true,
                    )
                }
                workedPreset?.let { preset ->
                    GlassButton(
                        text = "Use $preset user agent",
                        onClick = {
                            vm.applyUserAgentPreset(preset)
                            NovaToast.makeText(
                                context,
                                "$preset user agent saved",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        compact = true,
                    )
                }
                testDiagnostic?.let { diagnostic ->
                    GlassButton(
                        text = "Copy error details",
                        onClick = {
                            val version = runCatching {
                                context.packageManager
                                    .getPackageInfo(context.packageName, 0)
                                    .versionName
                            }.getOrNull().orEmpty()
                            clipboard.setText(
                                AnnotatedString(
                                    diagnostic.copyableDetails(
                                        appVersion = version,
                                        userAgentPreset = vm.currentUserAgentPreset(),
                                    )
                                )
                            )
                            NovaToast.makeText(
                                context,
                                "Error details copied (no credentials)",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        compact = true,
                    )
                }
                // The action Mohammed asked for, right where the
                // test result lands: no hunting for a footer that
                // used to sit below the screen. Same save path as
                // the dialog footer.
                GradientButton(
                    text = if (existing == null) "Add profile"
                    else "Save changes",
                    icon = Icons.Filled.Check,
                    onClick = {
                        vm.saveProfile(
                            buildProfile(), password,
                            makeActive = true,
                        )
                        onSaved()
                    },
                    enabled = valid && !testing,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!valid) {
                    Text(
                        if (type == ProfileType.XTREAM) {
                            "Fill server, username and password to add it."
                        } else {
                            "Add a playlist URL or file to add it."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
    }
}

// ---------------------------------------------------------------- Downloads

/**
 * Stylish bulk download actions (v1.2.100): gradient Stop-all
 * pill beside a destructive magenta Delete-all pill. Either can
 * be hidden by passing a null label (e.g. nothing downloading).
 *
 * v1.2.169 (Mohammed-approved preview): on the Downloads page
 * the orphan Clean up pill joins this row inside the storage
 * card — every present pill takes an equal weight(1f) slot so
 * the row fills the card width with no empty side gaps, at the
 * approved low 36dp height. A single remaining pill fills the
 * whole row. The title-page caller keeps the default 50dp.
 */
@Composable
private fun DownloadBulkActions(
    stopLabel: String?,
    deleteLabel: String?,
    onStopAll: () -> Unit,
    onDeleteAll: () -> Unit,
    modifier: Modifier = Modifier,
    cleanupLabel: String? = null,
    onCleanup: () -> Unit = {},
    lowHeight: Boolean = false,
) {
    if (cleanupLabel == null && stopLabel == null &&
        deleteLabel == null
    ) {
        return
    }
    val pillHeight = if (lowHeight) 36.dp else 50.dp
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(
            if (lowHeight) 7.dp else 10.dp,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (cleanupLabel != null) {
            GradientButton(
                text = cleanupLabel,
                onClick = onCleanup,
                icon = Icons.Filled.Delete,
                fitText = true,
                minHeight = pillHeight,
                modifier = Modifier.weight(1f),
            )
        }
        if (stopLabel != null) {
            GradientButton(
                text = stopLabel,
                onClick = onStopAll,
                icon = Icons.Filled.Stop,
                fitText = true,
                minHeight = pillHeight,
                modifier = Modifier.weight(1f),
            )
        }
        if (deleteLabel != null) {
            val interaction = remember { MutableInteractionSource() }
            val shape = RoundedCornerShape(50)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .pressBounce(interaction, 0.96f)
                    .clip(shape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF8E2DE2), Color(0xFFFF416C)),
                        ),
                    )
                    .border(
                        0.75.dp,
                        Brush.horizontalGradient(
                            listOf(
                                Color(0xFFFFB3C7).copy(alpha = 0.8f),
                                Color(0xFFFF416C).copy(alpha = 0.45f),
                                Color(0xFFFFB3C7).copy(alpha = 0.8f),
                            ),
                        ),
                        shape,
                    )
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                    ) { onDeleteAll() }
                    .heightIn(min = pillHeight)
                    .padding(
                        horizontal = 10.dp,
                        vertical = if (lowHeight) 4.dp else 8.dp,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                // Shrink-to-fit like GradientButton's fitText:
                // with Clean up + Stop all + Delete all sharing
                // the row, the label scales down instead of
                // clipping at the pill edge.
                androidx.compose.foundation.layout.BoxWithConstraints(
                    contentAlignment = Alignment.Center,
                ) {
                    val measurer = rememberTextMeasurer()
                    val density = LocalDensity.current
                    val baseStyle =
                        MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                        )
                    val iconSpace = if (lowHeight) 24.dp else 26.dp
                    val availablePx = with(density) {
                        (maxWidth - iconSpace).toPx()
                    }
                    val measuredPx = remember(
                        deleteLabel, baseStyle, density.fontScale,
                    ) {
                        measurer.measure(
                            deleteLabel, baseStyle,
                            maxLines = 1, softWrap = false,
                        ).size.width
                    }
                    val scale = if (measuredPx > 0 &&
                        availablePx > 0
                    ) {
                        (availablePx * 0.98f / measuredPx)
                            .coerceIn(0.50f, 1f)
                    } else {
                        1f
                    }
                    Row(
                        verticalAlignment =
                            Alignment.CenterVertically,
                        horizontalArrangement =
                            Arrangement.Center,
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(
                                if (lowHeight) 17.dp else 19.dp,
                            ),
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            deleteLabel,
                            color = Color.White,
                            style = baseStyle.copy(
                                fontSize =
                                    baseStyle.fontSize * scale,
                            ),
                            textAlign = androidx.compose.ui.text
                                .style.TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Downloaded episode card, variant A "Play circle only"
 * (Mohammed approved 2026-12-20): same pieces as the detail
 * EpisodeRow — 104x64 thumb, E badge + full gradient title,
 * gradient meta pill, description slot — with a Play circle
 * only on the right (no download icon) and Share / Export /
 * Delete pills below. Watched check shows only when the episode
 * is really watched. States: downloading progress + Pause,
 * paused Resume, failed Retry, missing file Delete only.
 */
@Composable
private fun DownloadedEpisodeCard(
    entry: DownloadEntry,
    fallbackPoster: String,
    cachedEpisode: Episode?,
    watched: Boolean,
    status: Int,
    progress: Int,
    detail: String,
    playable: Boolean,
    missing: Boolean,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
) {
    val (season, episodeNum) = DownloadGroups.seasonEpisode(entry)
    val downloading = status == DownloadManager.STATUS_RUNNING ||
        status == DownloadManager.STATUS_PENDING
    val paused = status == DownloadManager.STATUS_PAUSED
    val failed = status == DownloadManager.STATUS_FAILED
    val meta = remember(
        season, status, progress, detail, entry.createdAt, missing,
    ) {
        listOf(
            if (season > 0) "S$season" else "",
            when {
                missing -> "File missing"
                playable -> "Downloaded"
                downloading -> "Downloading $progress%"
                paused -> "Paused"
                failed -> "Failed"
                else -> "Download"
            },
            detail,
            if (entry.createdAt > 0) {
                java.text.SimpleDateFormat(
                    "dd MMM yyyy", java.util.Locale.US,
                ).format(java.util.Date(entry.createdAt))
            } else "",
        ).filter { it.isNotBlank() }.joinToString(" · ")
    }
    GlassCard(
        onClick = if (playable) onPlay else null,
        pressScale = 0.955f,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(10.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.Top) {
                Box {
                    PosterImage(
                        url = cachedEpisode?.icon?.ifBlank { null }
                            ?: entry.poster.ifBlank { fallbackPoster },
                        type = ContentType.SERIES,
                        thumb = true,
                        modifier = Modifier
                            .size(width = 104.dp, height = 64.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                    if (watched) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(4.dp)
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(NovaColors.accentGradient)
                                .semantics {
                                    contentDescription = "Watched"
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    if (episodeNum > 0) {
                        EpisodeTitleText(
                            DownloadGroups.episodeName(entry),
                            episodeNum,
                        )
                    } else {
                        Text(
                            DownloadGroups.episodeName(entry),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .wrapContentWidth()
                            .clip(RoundedCornerShape(50))
                            .border(
                                width = 1.dp,
                                brush = Brush.horizontalGradient(
                                    listOf(
                                        Color(0xFFFF5CA8),
                                        Color(0xFFB388FF),
                                        Color(0xFF4DD8FF),
                                    ),
                                ),
                                shape = RoundedCornerShape(50),
                            )
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            meta,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                brush = Brush.horizontalGradient(
                                    listOf(
                                        Color(0xFFFF5CA8),
                                        Color(0xFFB388FF),
                                        Color(0xFF4DD8FF),
                                    ),
                                ),
                            ),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Visible,
                            textAlign = androidx.compose.ui.text
                                .style.TextAlign.Center,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                when {
                    playable -> Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                NovaColors.accentGradientDiagonal,
                            )
                            .clickable { onPlay() }
                            .semantics {
                                contentDescription = "Play episode"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                        )
                    }
                    downloading -> Box(
                        modifier = Modifier.size(40.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            progress = { progress / 100f },
                            modifier = Modifier.size(40.dp),
                            color = NovaColors.Magenta,
                            trackColor = NovaColors.Magenta
                                .copy(alpha = 0.2f),
                        )
                        Text(
                            "$progress%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    paused -> Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                NovaColors.accentGradientDiagonal,
                            )
                            .clickable { onResume() }
                            .semantics {
                                contentDescription = "Resume download"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                        )
                    }
                    failed -> Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                NovaColors.accentGradientDiagonal,
                            )
                            .clickable { onRetry() }
                            .semantics {
                                contentDescription = "Retry download"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = null,
                            tint = Color.White,
                        )
                    }
                }
            }
            if (downloading) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = NovaColors.Magenta,
                )
            }
            val plot = cachedEpisode?.plot.orEmpty()
            Text(
                if (plot.isNotBlank()) {
                    remember(cachedEpisode?.id, plot) {
                        episodeSummary(plot).text
                    }
                } else if (missing) {
                    "This file is missing from your device. " +
                        "Delete it to remove this entry."
                } else {
                    "Saved on your device and ready to play " +
                        "offline, even without a connection."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    missing -> GlassButton(
                        text = "Delete",
                        icon = Icons.Filled.Delete,
                        small = true,
                        onClick = onDelete,
                        modifier = Modifier.weight(1f),
                    )
                    playable -> {
                        GlassButton(
                            text = "Share",
                            icon = Icons.Filled.Share,
                            small = true,
                            onClick = onShare,
                            modifier = Modifier.weight(1f),
                        )
                        GlassButton(
                            text = "Export",
                            icon = Icons.Filled.Folder,
                            small = true,
                            onClick = onExport,
                            modifier = Modifier.weight(1f),
                        )
                        GlassButton(
                            text = "Delete",
                            icon = Icons.Filled.Delete,
                            small = true,
                            onClick = onDelete,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    downloading -> {
                        GlassButton(
                            text = "Pause",
                            icon = Icons.Filled.Pause,
                            small = true,
                            onClick = onPause,
                            modifier = Modifier.weight(1f),
                        )
                        GlassButton(
                            text = "Delete",
                            icon = Icons.Filled.Delete,
                            small = true,
                            onClick = onDelete,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    paused -> {
                        GlassButton(
                            text = "Resume",
                            icon = Icons.Filled.PlayArrow,
                            small = true,
                            onClick = onResume,
                            modifier = Modifier.weight(1f),
                        )
                        GlassButton(
                            text = "Delete",
                            icon = Icons.Filled.Delete,
                            small = true,
                            onClick = onDelete,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    failed -> {
                        GlassButton(
                            text = "Retry",
                            icon = Icons.Filled.Refresh,
                            small = true,
                            onClick = onRetry,
                            modifier = Modifier.weight(1f),
                        )
                        GlassButton(
                            text = "Delete",
                            icon = Icons.Filled.Delete,
                            small = true,
                            onClick = onDelete,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    else -> GlassButton(
                        text = "Delete",
                        icon = Icons.Filled.Delete,
                        small = true,
                        onClick = onDelete,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
fun DownloadsScreen(vm: AppViewModel, state: UiState, filterType: ContentType? = null, onPlay: (PlayRequest) -> Unit = {}) {
    val context = LocalContext.current
    // Hot downloads slice collected at this leaf only.
    val downloadsState by vm.downloadsState.collectAsStateWithLifecycle()
    val progressState by vm.progressState.collectAsStateWithLifecycle()
    // downloadId -> (status, progress%, speedText)
    var statuses by remember {
        mutableStateOf<Map<Long, Triple<Int, Int, String>>>(emptyMap())
    }
    val prevSamples = remember { mutableMapOf<Long, Pair<Long, Long>>() }
    // Status polling runs only while a download is active (see
    // below); tapping Retry on a failed entry reuses its id, so
    // visibleDownloads may not change when it restarts. This
    // deadline wakes the poller and keeps it polling briefly
    // until the restarted download registers as active (the
    // retry first re-fetches the title/episode async).
    var retryPollUntil by remember { mutableStateOf(0L) }
    var pendingDelete by remember { mutableStateOf<DownloadEntry?>(null) }
    // Bulk actions awaiting confirmation: entries + scope label.
    var pendingStopAll by remember {
        mutableStateOf<Pair<List<DownloadEntry>, String>?>(null)
    }
    var pendingDeleteAll by remember {
        mutableStateOf<Pair<List<DownloadEntry>, String>?>(null)
    }
    val visibleDownloads = remember(
        downloadsState.downloads, state.activeProfileId, state.itemIndex,
        state.settings.parentalEnabled, state.adultUnlocked,
        state.hiddenCategories, state.activeViewerId,
        state.viewerProfiles, filterType,
    ) {
        Visibility.visibleDownloads(
            downloadsState.downloads, state.activeProfileId, state.itemIndex,
            adultHidden(state), hiddenKeys(state),
        ).filter { filterType == null || it.type == filterType }
    }
    // Batch D storage summary (total / free / orphans), scanned
    // off-main whenever the download list changes.
    val downloadsScope = rememberCoroutineScope()
    var storageSummary by remember {
        mutableStateOf<DownloadStorage.StorageSummary?>(null)
    }
    LaunchedEffect(downloadsState.downloads) {
        storageSummary = vm.downloadStorageSummary()
    }
    var pendingExport by remember { mutableStateOf<DownloadEntry?>(null) }
    val exportDownloadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("video/*")
    ) { uri ->
        val entry = pendingExport
        pendingExport = null
        if (uri != null && entry != null) {
            downloadsScope.launch {
                val ok = vm.exportDownload(entry, uri)
                NovaToast.makeText(
                    context,
                    if (ok) "Download exported" else "Export failed",
                    NovaToast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    LaunchedEffect(visibleDownloads, retryPollUntil) {
        while (true) {
            val polled = withContext(Dispatchers.IO) {
                val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                visibleDownloads.associate { entry ->
                    if (entry.downloadId < 0) {
                        // In-app segmented download (negative id).
                        val own = MediaDownloads.progress.value[entry.downloadId]
                        val file = vm.downloadFile(entry)
                        // SAF-folder downloads have no app file;
                        // their known size proves completion.
                        val knownSize = vm.downloadSizeBytes(entry)
                        val status = when {
                            own?.state == "paused" ->
                                DownloadManager.STATUS_PAUSED
                            own?.state == "queued" ||
                                own?.state == "waiting" ->
                                DownloadManager.STATUS_PENDING
                            own?.state == "running" ->
                                DownloadManager.STATUS_RUNNING
                            own?.state == "done" || file != null ||
                                (entry.storageUri.isNotBlank() &&
                                    knownSize > 0) ->
                                DownloadManager.STATUS_SUCCESSFUL
                            // "stopped" (Stop all) and "failed" both
                            // surface as failed so Retry shows.
                            else -> DownloadManager.STATUS_FAILED
                        }
                        val total = own?.totalBytes?.takeIf { it > 0 }
                            ?: knownSize
                        val doneBytes = own?.doneBytes?.takeIf { it > 0 }
                            ?: knownSize
                        val progress = if (total > 0) {
                            ((doneBytes * 100) / total).toInt()
                        } else 0
                        val now = System.currentTimeMillis()
                        val prev = prevSamples[entry.downloadId]
                        val speed = if (prev != null) {
                            CatalogQuery.downloadSpeedBps(
                                prev.first, prev.second, doneBytes, now,
                            )
                        } else 0L
                        prevSamples[entry.downloadId] = doneBytes to now
                        fun mb(bytes: Long) = "%.1f MB".format(
                            java.util.Locale.US, bytes / 1_048_576.0
                        )
                        val detail = when {
                            status == DownloadManager.STATUS_RUNNING &&
                                total > 0 ->
                                "${mb(doneBytes)} / ${mb(total)}" +
                                    if (speed > 0) {
                                        " · %.1f MB/s".format(
                                            java.util.Locale.US,
                                            speed / 1_048_576.0,
                                        )
                                    } else ""
                            status == DownloadManager.STATUS_SUCCESSFUL &&
                                total > 0 -> mb(total)
                            else -> ""
                        }
                        return@associate entry.downloadId to
                            Triple(status, progress, detail)
                    }
                    val cursor = dm.query(
                        DownloadManager.Query().setFilterById(entry.downloadId)
                    )
                    var status = -1
                    var progress = 0
                    var detail = ""
                    if (cursor.moveToFirst()) {
                        status = cursor.getInt(
                            cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                        )
                        val total = cursor.getLong(
                            cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                        )
                        val done = cursor.getLong(
                            cursor.getColumnIndexOrThrow(
                                DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR
                            )
                        )
                        progress = if (total > 0) ((done * 100) / total).toInt() else 0
                        val now = System.currentTimeMillis()
                        val prev = prevSamples[entry.downloadId]
                        val speed = if (prev != null) {
                            CatalogQuery.downloadSpeedBps(prev.first, prev.second, done, now)
                        } else 0L
                        prevSamples[entry.downloadId] = done to now
                        fun mb(bytes: Long) = "%.1f MB".format(
                            java.util.Locale.US, bytes / 1_048_576.0
                        )
                        detail = when {
                            status == DownloadManager.STATUS_RUNNING && total > 0 ->
                                "${mb(done)} / ${mb(total)}" +
                                    if (speed > 0) {
                                        " · %.1f MB/s".format(
                                            java.util.Locale.US, speed / 1_048_576.0
                                        )
                                    } else ""
                            status == DownloadManager.STATUS_SUCCESSFUL && total > 0 ->
                                mb(total)
                            else -> ""
                        }
                    }
                    cursor.close()
                    entry.downloadId to Triple(status, progress, detail)
                }
            }
            statuses = polled
            // Poll only while something is actually downloading
            // (perf pass): this loop used to query DownloadManager
            // + stat files every 1.5s for as long as the screen
            // was open, even with every download finished/failed
            // or none at all. One poll always runs on entry (and
            // whenever the entry list changes, e.g. a new or
            // completed download), then it stops until the list
            // changes or Retry wakes it. Paused counts as active
            // so Resume — here or from the notification — is
            // picked up without leaving the screen.
            val anyActive = polled.values.any { (status, _, _) ->
                status == DownloadManager.STATUS_RUNNING ||
                    status == DownloadManager.STATUS_PENDING ||
                    status == DownloadManager.STATUS_PAUSED
            } || visibleDownloads.any { entry ->
                entry.downloadId < 0 &&
                    MediaDownloads.isActive(entry.downloadId)
            }
            if (!anyActive &&
                System.currentTimeMillis() >= retryPollUntil
            ) {
                break
            }
            delay(1500)
        }
    }

    // Grouped by title (v1.2.23): poster cards like Movies/Series;
    // tap opens a title-details style page to pick an episode.
    val groups = remember(visibleDownloads, state.itemIndex) {
        DownloadGroups.group(visibleDownloads) { entry ->
            state.itemIndex["${entry.type}_${entry.itemId}"]?.icon.orEmpty()
        }
    }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    val selected = groups.firstOrNull { it.key == selectedKey }
    BackHandler(enabled = selected != null) { selectedKey = null }

    fun statusText(entry: DownloadEntry): String {
        val (status, progress, detail) =
            statuses[entry.downloadId] ?: Triple(-1, 0, "")
        val missing = status == DownloadManager.STATUS_SUCCESSFUL &&
            entry.storageUri.isBlank() &&
            vm.downloadFile(entry) == null
        val ownMessage = MediaDownloads.progress.value[entry.downloadId]
            ?.message?.ifBlank { null }
        return when (status) {
            DownloadManager.STATUS_SUCCESSFUL ->
                (if (missing) "File missing — delete to remove"
                else "Downloaded — tap to play offline") +
                    if (detail.isNotBlank()) " · $detail" else ""
            DownloadManager.STATUS_RUNNING ->
                "Downloading… $progress%" +
                    if (detail.isNotBlank()) " · $detail" else ""
            DownloadManager.STATUS_PENDING ->
                ownMessage ?: "Waiting…"
            DownloadManager.STATUS_PAUSED ->
                ownMessage ?: "Paused"
            DownloadManager.STATUS_FAILED ->
                MediaDownloads.progress.value[entry.downloadId]
                    ?.message?.ifBlank { null }
                    ?: "Failed — tap Retry to resume"
            else -> "Unknown status"
        }
    }

    // Queued/active entries in a scope, for Stop-all counts.
    // MediaDownloads is checked directly so the button is right
    // even before the first status poll lands.
    fun activeEntries(entries: List<DownloadEntry>): List<DownloadEntry> =
        entries.filter { entry ->
            if (entry.downloadId < 0) {
                MediaDownloads.isActive(entry.downloadId)
            } else {
                statuses[entry.downloadId]?.first in setOf(
                    DownloadManager.STATUS_PENDING,
                    DownloadManager.STATUS_RUNNING,
                    DownloadManager.STATUS_PAUSED,
                )
            }
        }

    if (selected != null) {
        val catalogItem = state.itemIndex["${selected.type}_${selected.itemId}"]
        val heroItem = catalogItem ?: StreamItem(
            id = selected.itemId,
            name = selected.title,
            type = selected.type,
            icon = selected.poster,
        )
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            item { DetailHero(detail = heroItem, onBack = { selectedKey = null }) }
            item {
                Text(
                    if (selected.type == ContentType.SERIES) {
                        "${selected.entries.size} downloaded episode" +
                            if (selected.entries.size == 1) "" else "s"
                    } else {
                        "Downloaded movie"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            item {
                val active = activeEntries(selected.entries)
                val isSeries = selected.type == ContentType.SERIES
                DownloadBulkActions(
                    stopLabel = if (active.isNotEmpty()) {
                        if (isSeries) {
                            "Stop all eps (${active.size})"
                        } else {
                            "Stop download"
                        }
                    } else {
                        null
                    },
                    deleteLabel = if (selected.entries.isNotEmpty()) {
                        if (isSeries) {
                            "Delete all eps (${selected.entries.size})"
                        } else {
                            "Delete download"
                        }
                    } else {
                        null
                    },
                    onStopAll = {
                        pendingStopAll = active to
                            if (isSeries) {
                                "${active.size} episode download" +
                                    if (active.size == 1) "" else "s"
                            } else {
                                "this download"
                            }
                    },
                    onDeleteAll = {
                        pendingDeleteAll = selected.entries to
                            if (isSeries) {
                                "all ${selected.entries.size} downloaded " +
                                    "episode" +
                                    if (selected.entries.size == 1) "" else "s"
                            } else {
                                "this downloaded movie"
                            }
                    },
                    modifier = Modifier.padding(
                        horizontal = 16.dp, vertical = 8.dp,
                    ),
                )
            }
            items(selected.entries, key = { it.downloadId }, contentType = { "download" }) { entry ->
                val (status, progress, detail) =
                    statuses[entry.downloadId] ?: Triple(-1, 0, "")
                val playable = status == DownloadManager.STATUS_SUCCESSFUL &&
                    (entry.storageUri.isNotBlank() ||
                        vm.downloadFile(entry) != null)
                if (selected.type == ContentType.SERIES) {
                    val cachedEpisode = remember(
                        entry.downloadId, heroItem.id,
                    ) {
                        vm.cachedSeriesDetail(heroItem)?.episodes
                            ?.firstOrNull { ep ->
                                (entry.episodeId.isNotBlank() &&
                                    ep.id == entry.episodeId) ||
                                    (ep.season to ep.episodeNum) ==
                                    DownloadGroups.seasonEpisode(entry)
                            }
                    }
                    val watched = remember(
                        progressState.history, state.activeProfileId,
                        selected.itemId, entry.downloadId,
                    ) {
                        DownloadGroups.seasonEpisode(entry) in
                            MediumLater.watchedEpisodes(
                                progressState.history,
                                state.activeProfileId,
                                selected.itemId,
                            )
                    }
                    DownloadedEpisodeCard(
                        entry = entry,
                        fallbackPoster = selected.poster,
                        cachedEpisode = cachedEpisode,
                        watched = watched,
                        status = status,
                        progress = progress,
                        detail = detail,
                        playable = playable,
                        missing = status ==
                            DownloadManager.STATUS_SUCCESSFUL &&
                            !playable,
                        onPlay = {
                            vm.downloadPlayRequest(
                                entry, selected.entries,
                            )?.let(onPlay)
                        },
                        onShare = {
                            if (!vm.shareDownload(entry)) {
                                NovaToast.makeText(
                                    context,
                                    "Couldn't share this download",
                                    NovaToast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        onExport = {
                            pendingExport = entry
                            exportDownloadLauncher.launch(entry.fileName)
                        },
                        onDelete = { pendingDelete = entry },
                        onPause = { vm.pauseDownload(entry) },
                        onResume = { vm.resumeDownload(entry) },
                        onRetry = {
                            retryPollUntil =
                                System.currentTimeMillis() + 30_000
                            vm.retryDownload(entry) { started ->
                                NovaToast.makeText(
                                    context,
                                    if (started) {
                                        "Resuming download…"
                                    } else {
                                        "Couldn't resume — title " +
                                            "not in your catalog"
                                    },
                                    NovaToast.LENGTH_LONG,
                                ).show()
                            }
                        },
                    )
                } else GlassCard(
                    onClick = {
                        if (playable) vm.downloadPlayRequest(entry, selected.entries)?.let(onPlay)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    cornerRadius = 20.dp,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PosterImage(
                            url = entry.poster.ifBlank { selected.poster },
                            type = entry.type,
                            title = entry.title,
                            naturalAspect = entry.type != ContentType.LIVE,
                            fallbackArt = entry.type != ContentType.LIVE,
                            fallbackItem = heroItem,
                            modifier = Modifier
                                .width(64.dp)
                                .clip(RoundedCornerShape(14.dp)),
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                listOfNotNull(
                                    DownloadGroups.episodeLabel(entry),
                                    DownloadGroups.episodeName(entry),
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                statusText(entry),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (entry.createdAt > 0) {
                                Text(
                                    java.text.SimpleDateFormat(
                                        "dd MMM yyyy", java.util.Locale.US,
                                    ).format(java.util.Date(entry.createdAt)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (status == DownloadManager.STATUS_RUNNING) {
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { progress / 100f },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        if (status == DownloadManager.STATUS_FAILED) {
                            GlassButton(text = "Retry", small = true, compact = true, onClick = {
                                retryPollUntil =
                                    System.currentTimeMillis() + 30_000
                                vm.retryDownload(entry) { started ->
                                    NovaToast.makeText(
                                        context,
                                        if (started) {
                                            "Resuming download…"
                                        } else {
                                            "Couldn't resume — title " +
                                                "not in your catalog"
                                        },
                                        NovaToast.LENGTH_LONG,
                                    ).show()
                                }
                            })
                        }
                        // Batch D: pause/resume in place; share /
                        // export finished files.
                        if (entry.downloadId < 0 &&
                            (status == DownloadManager.STATUS_RUNNING ||
                                status == DownloadManager.STATUS_PENDING ||
                                status == DownloadManager.STATUS_PAUSED)
                        ) {
                            val paused =
                                status == DownloadManager.STATUS_PAUSED
                            IconButton(onClick = {
                                if (paused) {
                                    vm.resumeDownload(entry)
                                } else {
                                    vm.pauseDownload(entry)
                                }
                            }) {
                                Icon(
                                    if (paused) {
                                        Icons.Filled.PlayArrow
                                    } else {
                                        Icons.Filled.Pause
                                    },
                                    contentDescription = if (paused) {
                                        "Resume download"
                                    } else {
                                        "Pause download"
                                    },
                                )
                            }
                        }
                        if (playable) {
                            IconButton(onClick = {
                                if (!vm.shareDownload(entry)) {
                                    NovaToast.makeText(
                                        context, "Couldn't share this download",
                                        NovaToast.LENGTH_SHORT,
                                    ).show()
                                }
                            }) {
                                Icon(
                                    Icons.Filled.Share,
                                    contentDescription = "Share download",
                                )
                            }
                            IconButton(onClick = {
                                pendingExport = entry
                                exportDownloadLauncher.launch(entry.fileName)
                            }) {
                                Icon(
                                    Icons.Filled.Folder,
                                    contentDescription = "Export download",
                                )
                            }
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = "Play",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(onClick = { pendingDelete = entry }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete download")
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                when (filterType) {
                    ContentType.VOD -> "Movie downloads"
                    ContentType.SERIES -> "Series downloads"
                    else -> "Downloads"
                },
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp),
            )
            // Batch D storage total: finished + partial, free
            // space, chosen folder, orphan cleanup.
            storageSummary?.let { summary ->
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    cornerRadius = 20.dp,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Storage · " +
                                DownloadStorage.formatBytes(summary.totalBytes) +
                                " used by " + summary.downloadCount +
                                if (summary.downloadCount == 1) {
                                    " download"
                                } else {
                                    " downloads"
                                },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        // Storage bar: downloads vs free space.
                        if (summary.freeBytes > 0) {
                            val usedFraction = (
                                summary.totalBytes.toFloat() /
                                    (summary.totalBytes +
                                        summary.freeBytes)
                                        .coerceAtLeast(1L)
                                ).coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        NovaColors.InkCardSoft,
                                    ),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(
                                            usedFraction
                                                .coerceAtLeast(0.02f),
                                        )
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            NovaColors.accentGradient,
                                        ),
                                )
                            }
                        }
                        Text(
                            buildString {
                                append(
                                    DownloadStorage.formatBytes(
                                        summary.finishedBytes,
                                    ) + " finished",
                                )
                                if (summary.partialBytes > 0) {
                                    append(
                                        " · " + DownloadStorage
                                            .formatBytes(
                                                summary.partialBytes,
                                            ) + " partial",
                                    )
                                }
                                if (summary.freeBytes >= 0) {
                                    append(
                                        " · " + DownloadStorage
                                            .formatBytes(summary.freeBytes) +
                                            " free",
                                    )
                                }
                                append(
                                    " · " + state.settings
                                        .downloadFolderName
                                        .ifBlank { "App folder" },
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                        // Approved preview (v1.2.169): Clean up
                        // and Delete all side by side inside the
                        // storage card as low full-row pills —
                        // no giant standalone Delete all bar, no
                        // empty side gaps. Stop all takes the
                        // same equal slot while downloads are
                        // active; a single pill fills the row.
                        val active = activeEntries(visibleDownloads)
                        DownloadBulkActions(
                            cleanupLabel =
                                if (summary.orphanCount > 0) {
                                    "Clean up " +
                                        summary.orphanCount +
                                        " file" +
                                        if (summary.orphanCount == 1) {
                                            ""
                                        } else {
                                            "s"
                                        }
                                } else {
                                    null
                                },
                            onCleanup = {
                                downloadsScope.launch {
                                    val freed = vm.cleanUpOrphans()
                                    storageSummary =
                                        vm.downloadStorageSummary()
                                    NovaToast.makeText(
                                        context,
                                        "Freed " + DownloadStorage
                                            .formatBytes(freed),
                                        NovaToast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            stopLabel = if (active.isNotEmpty()) {
                                "Stop all (${active.size})"
                            } else {
                                null
                            },
                            deleteLabel =
                                if (visibleDownloads.isNotEmpty()) {
                                    "Delete all " +
                                        "(${visibleDownloads.size})"
                                } else {
                                    null
                                },
                            onStopAll = {
                                pendingStopAll = active to
                                    "${active.size} download" +
                                    if (active.size == 1) {
                                        ""
                                    } else {
                                        "s"
                                    }
                            },
                            onDeleteAll = {
                                pendingDeleteAll =
                                    visibleDownloads to
                                        "all ${visibleDownloads.size} " +
                                        "download" +
                                        if (visibleDownloads.size == 1) {
                                            ""
                                        } else {
                                            "s"
                                        }
                            },
                            lowHeight = true,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
            // Storage summary still loading: keep Stop/Delete
            // reachable in the same low row until the card (and
            // its integrated row) appears.
            if (storageSummary == null &&
                visibleDownloads.isNotEmpty()
            ) {
                val active = activeEntries(visibleDownloads)
                DownloadBulkActions(
                    stopLabel = if (active.isNotEmpty()) {
                        "Stop all (${active.size})"
                    } else {
                        null
                    },
                    deleteLabel = "Delete all (${visibleDownloads.size})",
                    onStopAll = {
                        pendingStopAll = active to
                            "${active.size} download" +
                            if (active.size == 1) "" else "s"
                    },
                    onDeleteAll = {
                        pendingDeleteAll = visibleDownloads to
                            "all ${visibleDownloads.size} download" +
                            if (visibleDownloads.size == 1) "" else "s"
                    },
                    lowHeight = true,
                    modifier = Modifier.padding(
                        horizontal = 16.dp, vertical = 4.dp,
                    ),
                )
            }
            if (groups.isEmpty()) {
                EmptyState(
                    "No downloads yet. Use the download button on a movie or episode."
                )
            } else {
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(
                        state.settings.gridColumns.coerceIn(2, 6)
                    ),
                    contentPadding = PaddingValues(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalItemSpacing = 14.dp,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    staggeredItems(groups, key = { it.key }, contentType = { "card" }) { group ->
                        val catalogItem =
                            state.itemIndex["${group.type}_${group.itemId}"]
                        val cardItem = catalogItem ?: StreamItem(
                            id = group.itemId,
                            name = group.title,
                            type = group.type,
                            icon = group.poster,
                        )
                        val downloading = group.entries.any {
                            statuses[it.downloadId]?.first ==
                                DownloadManager.STATUS_RUNNING
                        }
                        Box {
                            ItemGridCard(
                                item = remember(group.key, group.title, group.poster, cardItem) {
                                    cardItem.copy(
                                        name = group.title,
                                        icon = group.poster.ifBlank { cardItem.icon },
                                    )
                                },
                                isFavorite = false,
                                onClick = { selectedKey = group.key },
                                onToggleFavorite = { selectedKey = group.key },
                                naturalAspect = true,
                            )
                            Text(
                                when {
                                    downloading -> "Downloading…"
                                    group.type == ContentType.SERIES ->
                                        "${group.entries.size} ep" +
                                            if (group.entries.size == 1) "" else "s"
                                    else -> "Movie"
                                },
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    pendingDelete?.let { entry ->
        NovaDialog(
            onDismissRequest = { pendingDelete = null },
            icon = Icons.Filled.Delete,
            title = "Delete download?",
            subtitle = "Downloads",
            danger = true,
            buttons = {
                GlassButton(
                    text = "Cancel",
                    onClick = { pendingDelete = null },
                    modifier = Modifier.weight(1f), compact = true,
                )
                DangerButton(
                    text = "Delete",
                    icon = Icons.Filled.Delete,
                    onClick = {
                        vm.removeDownload(entry)
                        pendingDelete = null
                    },
                    modifier = Modifier.weight(1.15f),
                )
            },
        ) {
            NovaDialogText(
                "\"${entry.title}\" will be deleted from this device" +
                    " and its space freed."
            )
        }
    }
    pendingStopAll?.let { (entries, scopeLabel) ->
        NovaDialog(
            onDismissRequest = { pendingStopAll = null },
            icon = Icons.Filled.Stop,
            title = "Stop all downloads?",
            subtitle = "Downloads",
            buttons = {
                GlassButton(
                    text = "Keep downloading",
                    onClick = { pendingStopAll = null },
                    modifier = Modifier.weight(1.25f), compact = true,
                )
                GradientButton(
                    text = "Stop all",
                    icon = Icons.Filled.Stop,
                    fitText = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val stopped = vm.stopDownloads(entries)
                        pendingStopAll = null
                        NovaToast.makeText(
                            context,
                            if (stopped > 0) {
                                "Stopped $stopped download" +
                                    if (stopped == 1) "" else "s"
                            } else {
                                "Nothing was downloading"
                            },
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
            },
        ) {
            NovaDialogText(
                "This stops $scopeLabel, including episodes " +
                    "still waiting in the queue. Completed " +
                    "downloads stay, and stopped ones keep " +
                    "their progress — tap Retry to resume."
            )
        }
    }
    pendingDeleteAll?.let { (entries, scopeLabel) ->
        NovaDialog(
            onDismissRequest = { pendingDeleteAll = null },
            icon = Icons.Filled.Delete,
            title = "Delete all downloads?",
            subtitle = "Downloads · frees space",
            danger = true,
            buttons = {
                GlassButton(
                    text = "Cancel",
                    onClick = { pendingDeleteAll = null },
                    modifier = Modifier.weight(1f), compact = true,
                )
                DangerButton(
                    text = "Delete all",
                    icon = Icons.Filled.Delete,
                    modifier = Modifier.weight(1.15f),
                    onClick = {
                        val deleted = vm.deleteDownloads(entries)
                        pendingDeleteAll = null
                        NovaToast.makeText(
                            context,
                            "Deleted $deleted download" +
                                if (deleted == 1) "" else "s",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
            },
        ) {
            NovaDialogText(
                "This permanently deletes $scopeLabel from " +
                    "this device and frees the space. Active " +
                    "downloads are stopped first. This can't " +
                    "be undone."
            )
        }
    }
}

// ---------------------------------------------------------------- Settings

@Composable
fun SettingsScreen(vm: AppViewModel, state: UiState, onProfiles: () -> Unit) {
    val context = LocalContext.current
    val settings = state.settings
    // Hot downloads/progress slices: only Settings (summary
    // refresh, clear-row counts) and the Downloads screen
    // collect them, never the root.
    val downloadsState by vm.downloadsState.collectAsStateWithLifecycle()
    val progress by vm.progressState.collectAsStateWithLifecycle()
    var showPinSetup by remember { mutableStateOf(false) }
    var showViewers by remember { mutableStateOf(false) }
    var showPinDisable by remember { mutableStateOf(false) }
    var showAppLockSetup by remember { mutableStateOf(false) }
    var showAppLockDisable by remember { mutableStateOf(false) }
    var healthResult by remember { mutableStateOf<String?>(null) }
    var healthChecking by remember { mutableStateOf(false) }
    val settingsScope = rememberCoroutineScope()
    var customUa by remember(settings.userAgentCustom) {
        mutableStateOf(settings.userAgentCustom)
    }
    var settingsQuery by remember { mutableStateOf("") }
    // All groups collapsed on entering Settings (v1.2.71): nothing
    // opens automatically; search or the user's tap expands a group.
    var expandedSettingsGroup by remember { mutableStateOf<String?>(null) }
    var searchCollapsed by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Honest cache sizes (Batch A): measured off-main only when
    // the Data group is actually open — never listed during
    // composition, never catalog-only numbers.
    var cacheBreakdown by remember {
        mutableStateOf<com.neo.novastream.data.CacheBudget.Breakdown?>(null)
    }
    var cacheClearing by remember { mutableStateOf(false) }
    // Batch D: backup preview + passphrase flows, download storage.
    var backupPreview by remember { mutableStateOf<BackupPreview?>(null) }
    var pendingImportText by remember { mutableStateOf<String?>(null) }
    var showExportPassphrase by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }
    var licensesText by remember { mutableStateOf("") }
    LaunchedEffect(showLicenses) {
        if (showLicenses && licensesText.isBlank()) {
            licensesText = withContext(Dispatchers.IO) {
                runCatching {
                    listOf(
                        "licenses/README-ffmpeg.txt",
                        "licenses/NOTICE-media3-ffmpeg-decoder.txt",
                        "licenses/FFMPEG-LICENSE.md",
                        "licenses/COPYING.LGPLv2.1.txt",
                        "licenses/LICENSE-media3-ffmpeg-decoder.txt",
                    ).joinToString("\n\n----------------\n\n") { path ->
                        context.assets.open(path).bufferedReader()
                            .use { it.readText() }
                    }
                }.getOrDefault(
                    "FFmpeg is licensed under LGPL-2.1-or-later. " +
                        "Source: https://repo1.maven.org/maven2/" +
                        "io/put/media3-ffmpeg-decoder/1.11.1+2/" +
                        "media3-ffmpeg-decoder-1.11.1+2-" +
                        "ffmpeg-source.tar.xz"
                )
            }
        }
    }
    var pendingExportPassphrase by remember { mutableStateOf("") }
    var downloadSummary by remember {
        mutableStateOf<DownloadStorage.StorageSummary?>(null)
    }
    val downloadsGroupOpen = if (settingsQuery.isBlank()) {
        expandedSettingsGroup == "downloads"
    } else {
        settingsGroupVisible(
            settingsQuery, SETTINGS_KEYWORDS.getValue("downloads"),
        ) && "downloads" !in searchCollapsed
    }
    LaunchedEffect(downloadsGroupOpen, downloadsState.downloads) {
        if (downloadsGroupOpen) {
            downloadSummary = runCatching {
                vm.downloadStorageSummary()
            }.getOrNull()
        }
    }
    val dataGroupOpen = if (settingsQuery.isBlank()) {
        expandedSettingsGroup == "data"
    } else {
        settingsGroupVisible(
            settingsQuery, SETTINGS_KEYWORDS.getValue("data"),
        ) && "data" !in searchCollapsed
    }
    LaunchedEffect(dataGroupOpen) {
        if (dataGroupOpen) {
            cacheBreakdown = runCatching { vm.cacheBreakdown() }.getOrNull()
        }
    }

    // Background-audio notification permission (opt-in toggle).
    val backgroundAudioPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(vm.exportBackup().toByteArray(Charsets.UTF_8))
                }
                NovaToast.makeText(context, "Backup exported (no passwords)", NovaToast.LENGTH_LONG).show()
            }.onFailure {
                NovaToast.makeText(context, "Export failed", NovaToast.LENGTH_SHORT).show()
            }
        }
    }
    val exportEncryptedLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val passphrase = pendingExportPassphrase
        pendingExportPassphrase = ""
        if (uri != null && passphrase.isNotEmpty()) {
            settingsScope.launch {
                val ok = runCatching {
                    val text = vm.exportBackupEncrypted(passphrase)
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)
                            ?.use { out ->
                                out.write(text.toByteArray(Charsets.UTF_8))
                            } ?: error("no output")
                    }
                    true
                }.getOrDefault(false)
                NovaToast.makeText(
                    context,
                    if (ok) {
                        "Encrypted backup exported (passwords included)"
                    } else {
                        "Export failed"
                    },
                    NovaToast.LENGTH_LONG,
                ).show()
            }
        }
    }
    // SAF download folder picker (Batch D): persistable grant so
    // finished downloads can move there across restarts.
    val downloadFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val granted = runCatching {
                context.contentResolver
                    .takePersistableUriPermission(uri, flags)
                true
            }.getOrDefault(false)
            if (granted) {
                settingsScope.launch {
                    val name = withContext(Dispatchers.IO) {
                        DownloadStorage.displayName(context, uri)
                    }
                    vm.setDownloadFolder(
                        uri.toString(),
                        name.ifBlank { "Chosen folder" },
                    )
                    NovaToast.makeText(
                        context,
                        "Downloads will save to " +
                            name.ifBlank { "the chosen folder" },
                        NovaToast.LENGTH_LONG,
                    ).show()
                }
            } else {
                NovaToast.makeText(
                    context, "Couldn't keep access to that folder",
                    NovaToast.LENGTH_LONG,
                ).show()
            }
        }
    }
    val diagnosticsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(
                        vm.diagnosticsExport().toByteArray(Charsets.UTF_8)
                    )
                }
                NovaToast.makeText(
                    context,
                    "Diagnostics exported (no credentials or URLs)",
                    NovaToast.LENGTH_LONG,
                ).show()
            }.onFailure {
                NovaToast.makeText(
                    context, "Export failed", NovaToast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    val bridgeDebugLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            settingsScope.launch {
                val ok = runCatching {
                    val text = withContext(Dispatchers.Default) {
                        vm.bridgeDebugExport()
                    }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)
                            ?.use { out ->
                                out.write(text.toByteArray(Charsets.UTF_8))
                            } ?: error("no output")
                    }
                    true
                }.getOrDefault(false)
                NovaToast.makeText(
                    context,
                    if (ok) {
                        "Safe debug report saved (no credentials or URLs)"
                    } else {
                        "Export failed"
                    },
                    NovaToast.LENGTH_LONG,
                ).show()
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            // Read + import off the UI thread and toast only after
            // the import's saves have actually completed (audit
            // v1.2.83: success used to be reported before the async
            // import even ran, and the file was read on main).
            settingsScope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        readImportTextCapped(
                            context.contentResolver
                                .openInputStream(uri),
                            MAX_BACKUP_IMPORT_BYTES,
                        )
                    }.getOrDefault("")
                }
                if (text.isBlank()) {
                    NovaToast.makeText(
                        context, "Import failed", NovaToast.LENGTH_SHORT,
                    ).show()
                    return@launch
                }
                // Batch D: preview before anything is merged;
                // encrypted backups ask for the passphrase first.
                if (vm.isEncryptedBackup(text)) {
                    pendingImportText = text
                } else {
                    vm.previewBackup(text)
                        .onSuccess { backupPreview = it }
                        .onFailure {
                            NovaToast.makeText(
                                context, it.message, NovaToast.LENGTH_LONG,
                            ).show()
                        }
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        // Scaffold padding already ends this list above the floating
        // bottom nav, so bottom only needs the same 18.dp breathing
        // room as the other edges. The old 112.dp double-counted the
        // nav height and left a huge blank gap after About (v1.2.78).
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineLarge.copy(fontSize = 36.sp, lineHeight = 40.sp),
                    fontWeight = FontWeight.ExtraBold,
                )
                Box(
                    Modifier
                        .width(54.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.accentGradient)
                )
            }
        }
        item {
            SettingsSearchField(
                value = settingsQuery,
                onValueChange = { settingsQuery = it },
            )
        }
        if (settingsGroupVisible(
                settingsQuery,
                "Manage profiles profile server account connected viewer viewers who watching kids teen maturity avatar switch " +
                    (state.activeProfile?.name ?: ""),
            )
        ) {
            // One smart Profiles entry (v1.2.139): viewers and
            // server accounts were two confusing cards. This one
            // opens Who's watching, with Server profiles inside.
            item(key = "profiles") {
                SettingsGroupCard(
                    title = "Profiles",
                    subtitle = listOfNotNull(
                        state.activeViewer?.let {
                            "${it.name} • ${maturityLabel(it.maturity)}"
                        },
                        state.activeProfile?.let { "${it.name} • Connected" },
                    ).joinToString("  ·  ").ifBlank { "Who's watching" },
                    icon = "profile",
                    expanded = false,
                    onToggle = { showViewers = true },
                ) {}
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("appearance"))) {
            item(key = "appearance") {
                SettingsGroupCard(
                    title = stringResource(R.string.settings_appearance),
                    subtitle = stringResource(R.string.settings_appearance_subtitle),
                    icon = "appearance",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "appearance" else "appearance" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "appearance") null else "appearance"
                        } else {
                            searchCollapsed = if ("appearance" in searchCollapsed)
                                searchCollapsed - "appearance" else searchCollapsed + "appearance"
                        }
                    },
                ) {
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Live preview: mini mock in the current design /
            // accent, updates as choices change below.
            AppearanceLivePreview(settings)
            ExtrasSectionHeader("Design")
            Text(stringResource(R.string.settings_design_theme), style = MaterialTheme.typography.bodyLarge)
            FadeEdgeChipRow {
                AppSettings.DESIGN_THEMES.forEach { design ->
                    NovaChip(design, settings.designTheme == design) {
                        vm.updateSettings { it.copy(designTheme = design) }
                    }
                }
            }
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("Motion & access")
            SettingsSwitch(
                title = stringResource(R.string.settings_bouncy_animations),
                subtitle = if (settings.dataSaver) stringResource(R.string.settings_bouncy_paused_data_saver) else "",
                checked = settings.bouncyAnimations,
                onChecked = { v -> vm.updateSettings { it.copy(bouncyAnimations = v) } },
            )
            SettingsSwitch(
                title = "Reduce motion",
                subtitle = "Calmer animation everywhere",
                checked = settings.reduceMotion,
                onChecked = { v -> vm.updateSettings { it.copy(reduceMotion = v) } },
            )
            SettingsSwitch(
                title = "High contrast",
                subtitle = "Stronger text and borders",
                checked = settings.highContrast,
                onChecked = { v -> vm.updateSettings { it.copy(highContrast = v) } },
            )
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("Language")
            Text("App language", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Core screens follow this; some labels stay English.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FadeEdgeChipRow {
                MediumLater.APP_LANGUAGES.forEach { (code, label) ->
                    NovaChip(label, settings.appLanguage == code) {
                        vm.updateSettings { it.copy(appLanguage = code) }
                        // Per-app language (Android 13+ framework).
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                            runCatching {
                                val localeManager = context.getSystemService(
                                    android.app.LocaleManager::class.java
                                )
                                localeManager.applicationLocales =
                                    if (code.isBlank()) {
                                        android.os.LocaleList
                                            .getEmptyLocaleList()
                                    } else {
                                        android.os.LocaleList.forLanguageTags(code)
                                    }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("Colors")
            Text(
                "Nebula Silk: glowy aurora artwork. Aurora: " +
                    "glass, moving lights. Classic: previous look.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ThemeMode.entries.forEach { mode ->
                    NovaChip(
                        label = stringResource(
                            when (mode) {
                                ThemeMode.SYSTEM -> R.string.settings_theme_system
                                ThemeMode.DARK -> R.string.settings_theme_dark
                                ThemeMode.LIGHT -> R.string.settings_theme_light
                            }
                        ),
                        selected = settings.themeMode == mode,
                        onClick = { vm.updateSettings { it.copy(themeMode = mode) } },
                    )
                }
            }
            Text("Accent highlights", style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.settings_accent_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // All six swatches fit the card width (screenshot:
            // the 6th was cut off at the card edge): size derives
            // from available width, capped at 52dp, never clipped.
            androidx.compose.foundation.layout.BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
            ) {
                val swatch = minOf(
                    52.dp,
                    (maxWidth - 8.dp * (AppSettings.ACCENTS.size - 1)) /
                        AppSettings.ACCENTS.size,
                )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                AppSettings.ACCENTS.forEach { accent ->
                    val accentLabel = stringResource(
                        R.string.a11y_accent,
                        accent.replaceFirstChar { c -> c.uppercase() },
                    )
                    Box(
                        modifier = Modifier
                            .size(swatch)
                            .semantics {
                                contentDescription = accentLabel
                            }
                            .clip(CircleShape)
                            .background(
                                androidx.compose.ui.graphics.Brush.linearGradient(
                                    NovaColors.accentTrio(accent)
                                )
                            )
                            .selectable(
                                selected = settings.accent == accent && !settings.dynamicColor,
                                role = Role.RadioButton,
                            ) {
                                // Independent axes (v1.2.75): accent =
                                // highlights, theme pack = surfaces.
                                // Picking an accent never resets the
                                // pack; it only replaces dynamic
                                // wallpaper highlights.
                                vm.updateSettings {
                                    it.copy(accent = accent, dynamicColor = false)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (settings.accent == accent && !settings.dynamicColor) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
            }
            SettingsSwitch(
                title = "Wallpaper colors",
                subtitle = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S)
                    stringResource(R.string.settings_dynamic_color_subtitle)
                else stringResource(R.string.settings_dynamic_color_needs_android12),
                checked = settings.dynamicColor,
                onChecked = { v -> vm.updateSettings { it.copy(dynamicColor = v) } },
            )
            Text(stringResource(R.string.settings_refresh_rate), style = MaterialTheme.typography.bodyLarge)
            // Real read-back from the display, refreshed every second.
            var hzInfo by remember { mutableStateOf(0f to 0f) }
            LaunchedEffect(settings.refreshRate) {
                while (true) {
                    hzInfo = (context as? android.app.Activity)
                        ?.let { RefreshRate.info(it) } ?: (0f to 0f)
                    kotlinx.coroutines.delay(1000)
                }
            }
            Text(
                if (hzInfo.first > 0f) {
                    String.format(java.util.Locale.US,
                        "Now running at %.0fHz · panel max %.0fHz at this resolution",
                        hzInfo.first, hzInfo.second) +
                        if (hzInfo.first < hzInfo.second - 1f &&
                            settings.refreshRate == "Auto"
                        ) " (device may cap it in display settings)" else ""
                } else {
                    "Auto uses your panel's highest rate (120/90Hz if available)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FadeEdgeChipRow {
                listOf("Auto", "120", "90", "60").forEach { option ->
                    NovaChip(
                        if (option == "Auto") "Auto (max)" else "${option}Hz",
                        settings.refreshRate == option,
                    ) { vm.updateSettings { it.copy(refreshRate = option) } }
                }
            }
            Text("Surface style", style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.settings_theme_pack_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FadeEdgeChipRow {
                AppSettings.THEME_PACKS.forEach { pack ->
                    NovaChip(pack, settings.themePack == pack) {
                        vm.updateSettings { it.copy(themePack = pack) }
                    }
                }
            }
            SettingsSwitch(
                title = stringResource(R.string.settings_amoled),
                subtitle = stringResource(R.string.settings_amoled_subtitle),
                checked = settings.amoledBlack,
                onChecked = { v -> vm.updateSettings { it.copy(amoledBlack = v) } },
            )
            SettingsSwitch(
                title = stringResource(R.string.settings_data_saver),
                subtitle = stringResource(R.string.settings_data_saver_subtitle),
                checked = settings.dataSaver,
                onChecked = { v -> vm.updateSettings { it.copy(dataSaver = v) } },
            )
            // Local slider state, commit on release only (v1.2.29):
            // writing settings per tick persisted to DataStore and
            // recomposed the whole app (new typography) every tick.
            var fontScaleLocal by remember(settings.fontScale) {
                mutableFloatStateOf(settings.fontScale)
            }
            Text(
                stringResource(R.string.settings_font_size, (fontScaleLocal * 100).toInt()),
                style = MaterialTheme.typography.bodyLarge,
            )
            NovaSlider(
                value = fontScaleLocal,
                onValueChange = { v -> fontScaleLocal = v },
                onValueChangeFinished = {
                    vm.updateSettings { it.copy(fontScale = fontScaleLocal) }
                },
                valueRange = 0.85f..1.3f,
            )
            var gridLocal by remember(settings.gridColumns) {
                mutableFloatStateOf(settings.gridColumns.toFloat())
            }
            Text(
                stringResource(R.string.settings_grid_columns, gridLocal.toInt()),
                style = MaterialTheme.typography.bodyLarge,
            )
            NovaSlider(
                value = gridLocal,
                onValueChange = { v -> gridLocal = v },
                onValueChangeFinished = {
                    vm.updateSettings {
                        it.copy(gridColumns = gridLocal.toInt().coerceIn(2, 6))
                    }
                },
                valueRange = 2f..6f,
                steps = 3,
            )
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("Layout")
            Text(
                stringResource(R.string.settings_start_section),
                style = MaterialTheme.typography.bodyLarge,
            )
            FadeEdgeChipRow {
                StartSection.entries.forEach { section ->
                    NovaChip(label = section.name.lowercase()
                                    .replaceFirstChar { c -> c.uppercase() }, selected = settings.startSection == section, onClick = { vm.updateSettings { it.copy(startSection = section) } })
                }
            }
        }
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("playback"))) {
            item(key = "playback") {
                SettingsGroupCard(
                    title = "Playback",
                    subtitle = "Buffer • format • user agent",
                    icon = "playback",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "playback" else "playback" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "playback") null else "playback"
                        } else {
                            searchCollapsed = if ("playback" in searchCollapsed)
                                searchCollapsed - "playback" else searchCollapsed + "playback"
                        }
                    },
                ) {
        // Playback, cleaned up (v1.2.161): picker rows with
        // the label inline, compact toggles, plain short
        // descriptions (frame rate / gestures / background
        // details trimmed to what they do).
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PlaybackPickerRow("Live format") {
                NovaChip(label = "HLS", selected = settings.streamFormat == StreamFormat.HLS, onClick = { vm.updateSettings { it.copy(streamFormat = StreamFormat.HLS) } })
                NovaChip(label = "MPEG-TS", selected = settings.streamFormat == StreamFormat.TS, onClick = { vm.updateSettings { it.copy(streamFormat = StreamFormat.TS) } })
            }
            PlaybackPickerRow("Buffer") {
                BufferProfile.entries.forEach { profile ->
                    NovaChip(label = profile.name.lowercase()
                                    .replaceFirstChar { c -> c.uppercase() }, selected = settings.bufferProfile == profile, onClick = { vm.updateSettings { it.copy(bufferProfile = profile) } })
                }
            }
            Text(
                "Higher buffer = fewer stalls, slower start.",
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextTertiary,
            )
            Text("User agent", style = MaterialTheme.typography.bodyLarge)
            FadeEdgeChipRow {
                AppSettings.UA_PRESETS.forEach { preset ->
                    NovaChip(label = preset, selected = settings.userAgentPreset == preset, onClick = { vm.updateSettings { it.copy(userAgentPreset = preset) } })
                }
            }
            if (settings.userAgentPreset == "Custom") {
                OutlinedTextField(
                    value = customUa,
                    onValueChange = { customUa = it },
                    label = { Text("Custom user agent") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    colors = novaFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                GlassButton(
                    text = "Save user agent", small = true, compact = true,
                    onClick = {
                        vm.updateSettings { it.copy(userAgentCustom = customUa) }
                        NovaToast.makeText(context, "User agent saved", NovaToast.LENGTH_SHORT).show()
                    },
                )
            }
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            SettingsSwitch(
                title = "Auto picture-in-picture",
                subtitle = "Shrink to PiP when you leave the app",
                checked = settings.autoPip,
                onChecked = { v -> vm.updateSettings { it.copy(autoPip = v) } },
            )
            SettingsSwitch(
                title = "Keep screen on",
                subtitle = "No screen sleep while playing",
                checked = settings.keepScreenOn,
                onChecked = { v -> vm.updateSettings { it.copy(keepScreenOn = v) } },
            )
            SettingsSwitch(
                title = "Match frame rate",
                subtitle = "Display follows video fps (24fps film " +
                    "→ 120/72/48Hz), less judder",
                checked = settings.matchFrameRate,
                onChecked = { v -> vm.updateSettings { it.copy(matchFrameRate = v) } },
            )
            SettingsSwitch(
                title = "Extra player gestures",
                subtitle = "Long-press 2x • swipe to seek • pinch zoom",
                checked = settings.extraPlayerGestures,
                onChecked = { v -> vm.updateSettings { it.copy(extraPlayerGestures = v) } },
            )
            SettingsSwitch(
                title = "Background audio",
                subtitle = "Keep listening minimized / locked, " +
                    "with notification controls",
                checked = settings.backgroundAudio,
                onChecked = { v ->
                    if (v && android.os.Build.VERSION.SDK_INT >= 33) {
                        backgroundAudioPermission.launch(
                            android.Manifest.permission.POST_NOTIFICATIONS
                        )
                    }
                    vm.updateSettings { it.copy(backgroundAudio = v) }
                },
            )
        }
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("sync"))) {
            item(key = "sync") {
                SyncBridgeCard(
                    vm = vm,
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "sync" else "sync" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "sync") null else "sync"
                        } else {
                            searchCollapsed = if ("sync" in searchCollapsed)
                                searchCollapsed - "sync" else searchCollapsed + "sync"
                        }
                    },
                    onDebugExport = {
                        bridgeDebugLauncher.launch(
                            "streamora-debug-report.json",
                        )
                    },
                )
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("catalog"))) {
            item(key = "catalog") {
                SettingsGroupCard(
                    title = "Catalog refresh",
                    subtitle = "Auto-refresh • server health",
                    icon = "catalog",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "catalog" else "catalog" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "catalog") null else "catalog"
                        } else {
                            searchCollapsed = if ("catalog" in searchCollapsed)
                                searchCollapsed - "catalog" else searchCollapsed + "catalog"
                        }
                    },
                ) {
        // Catalog, cleaned up (v1.2.161): frequency is a
        // stylish picker shape (not chips), status is one
        // pill line, refresh is primary, health is a flat
        // row with its result inline.
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            var frequencyExpanded by remember { mutableStateOf(false) }
            val frequencyInteraction =
                remember { MutableInteractionSource() }
            val frequencyChevron by animateFloatAsState(
                targetValue = if (frequencyExpanded) 180f else 0f,
                animationSpec = spring(
                    dampingRatio = 0.72f, stiffness = 380f,
                ),
                label = "frequencyChevron",
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(NovaColors.InkCard)
                    .border(
                        1.dp,
                        NovaColors.Violet.copy(alpha = 0.30f),
                        RoundedCornerShape(22.dp),
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressBounce(frequencyInteraction, 0.985f)
                        .clickable(
                            interactionSource = frequencyInteraction,
                            indication = null,
                        ) { frequencyExpanded = !frequencyExpanded }
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Automatic refresh",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "On app open when due, never mid-session",
                            style = MaterialTheme.typography.bodySmall,
                            color = NovaColors.TextSecondary,
                        )
                    }
                    Text(
                        settings.autoRefresh,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = NovaColors.Cyan,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Change refresh frequency",
                        tint = NovaColors.TextSecondary,
                        modifier = Modifier
                            .size(24.dp)
                            .graphicsLayer {
                                rotationZ = frequencyChevron
                            },
                    )
                }
                AnimatedVisibility(
                    visible = frequencyExpanded,
                    enter = expandVertically(
                        animationSpec = spring(
                            dampingRatio = 0.86f, stiffness = 320f,
                        ),
                    ) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(180)) +
                        fadeOut(tween(120)),
                ) {
                    Column(
                        modifier = Modifier.padding(
                            start = 10.dp, end = 10.dp, bottom = 10.dp,
                        ),
                    ) {
                        AppSettings.AUTO_REFRESH_OPTIONS
                            .forEach { option ->
                                val selected =
                                    settings.autoRefresh == option
                                val optionInteraction = remember(option) {
                                    MutableInteractionSource()
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .then(
                                            if (selected) {
                                                Modifier.background(
                                                    NovaColors
                                                        .accentGradient,
                                                )
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .pressBounce(
                                            optionInteraction, 0.98f,
                                        )
                                        .clickable(
                                            interactionSource =
                                                optionInteraction,
                                            indication = null,
                                        ) {
                                            vm.updateSettings {
                                                it.copy(
                                                    autoRefresh = option,
                                                )
                                            }
                                            frequencyExpanded = false
                                        }
                                        .padding(
                                            horizontal = 14.dp,
                                            vertical = 11.dp,
                                        ),
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                ) {
                                    Text(
                                        option,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme
                                            .typography.bodyLarge,
                                        fontWeight = if (selected) {
                                            FontWeight.Bold
                                        } else {
                                            FontWeight.Normal
                                        },
                                        color = if (selected) {
                                            Color.White
                                        } else {
                                            NovaColors.TextPrimary
                                        },
                                    )
                                    if (selected) {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                    }
                }
            }
            val fetchedAt = state.catalog?.fetchedAt ?: 0L
            if (fetchedAt > 0) {
                val nextAuto = CatalogQuery.nextAutoRefreshAt(
                    settings.autoRefresh, fetchedAt,
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.InkCardSoft)
                        .border(
                            1.dp,
                            NovaColors.Violet.copy(alpha = 0.35f),
                            RoundedCornerShape(50),
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF34D399)),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Updated " +
                            formatCatalogTimestamp(fetchedAt) +
                            if (nextAuto != null) {
                                " · Next " +
                                    formatCatalogTimestamp(nextAuto)
                            } else {
                                " · Manual only"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = NovaColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
            GradientButton(
                text = "Refresh catalog now",
                onClick = { vm.refreshCatalog() },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Live TV, then Movies, then Series",
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextTertiary,
                textAlign = TextAlign.Center,
            )
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Server health",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        healthResult
                            ?: "Ping server, check account",
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                    )
                }
                GlassButton(
                    text = if (healthChecking) "Checking…" else "Check",
                    small = true,
                    compact = true,
                    onClick = {
                        if (!healthChecking) {
                            healthChecking = true
                            healthResult = "Checking…"
                            settingsScope.launch {
                                vm.serverHealth()
                                    .onSuccess { healthResult = it }
                                    .onFailure {
                                        healthResult = it.message
                                            ?: "Server unreachable"
                                    }
                                healthChecking = false
                            }
                        }
                    },
                )
            }
        }
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("downloads"))) {
            item(key = "downloads") {
                SettingsGroupCard(
                    title = "Downloads & storage",
                    subtitle = "Folder • Wi-Fi only • schedule • speed",
                    icon = "downloads",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "downloads" else "downloads" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "downloads") null else "downloads"
                        } else {
                            searchCollapsed = if ("downloads" in searchCollapsed)
                                searchCollapsed - "downloads" else searchCollapsed + "downloads"
                        }
                    },
                ) {
        // Downloads & storage, cleaned up (v1.2.161): storage
        // bar + compact folder row, conditional schedule
        // hours, fade-edge speed row, orphan cleanup only
        // when orphans exist. Short descriptions throughout.
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val summary = downloadSummary
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Storage",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.InkCardSoft)
                        .border(
                            1.dp, NovaColors.accentGradient,
                            RoundedCornerShape(50),
                        )
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (summary == null) {
                            "Measuring…"
                        } else {
                            DownloadStorage
                                .formatBytes(summary.totalBytes) +
                                " used"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = NovaColors.Cyan,
                    )
                }
            }
            if (summary != null && summary.freeBytes > 0) {
                val usedFraction = (
                    summary.totalBytes.toFloat() /
                        (summary.totalBytes + summary.freeBytes)
                            .coerceAtLeast(1L)
                    ).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.InkCardSoft),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(
                                usedFraction.coerceAtLeast(0.02f),
                            )
                            .height(8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(NovaColors.accentGradient),
                    )
                }
            }
            Text(
                if (summary == null) {
                    "Measuring download storage…"
                } else {
                    summary.downloadCount.toString() +
                        if (summary.downloadCount == 1) {
                            " download"
                        } else {
                            " downloads"
                        } + if (summary.freeBytes >= 0) {
                            " · " + DownloadStorage
                                .formatBytes(summary.freeBytes) +
                                " free"
                        } else {
                            ""
                        }
                },
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextSecondary,
            )
            // Folder: one compact row, reset only when a
            // custom folder is actually chosen.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Folder",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        if (settings.downloadFolderUri.isBlank()) {
                            "App folder (private)"
                        } else {
                            settings.downloadFolderName
                                .ifBlank { "Chosen folder" }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                        maxLines = 1,
                    )
                }
                GlassButton(
                    text = "Change",
                    small = true,
                    compact = true,
                    onClick = { downloadFolderLauncher.launch(null) },
                )
                if (settings.downloadFolderUri.isNotBlank()) {
                    GlassButton(
                        text = "App folder",
                        small = true,
                        compact = true,
                        onClick = {
                            vm.clearDownloadFolder()
                            NovaToast.makeText(
                                context,
                                "Downloads will use the app folder",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                }
            }
            SettingsSwitch(
                title = "Wi-Fi-only downloads",
                subtitle = "Wait for Wi-Fi, pause if it drops",
                checked = settings.downloadWifiOnly,
                onChecked = { v ->
                    vm.updateSettings { it.copy(downloadWifiOnly = v) }
                },
            )
            SettingsSwitch(
                title = "Download schedule",
                subtitle = if (settings.downloadScheduleEnabled) {
                    "Window " + NetworkGate.hourLabel(
                        settings.downloadScheduleStartHour,
                    ) + "–" + NetworkGate.hourLabel(
                        settings.downloadScheduleEndHour,
                    ) + if (
                        settings.downloadScheduleStartHour ==
                        settings.downloadScheduleEndHour
                    ) {
                        " (all day)"
                    } else {
                        ""
                    }
                } else {
                    "Only run inside chosen hours"
                },
                checked = settings.downloadScheduleEnabled,
                onChecked = { v ->
                    vm.updateSettings {
                        it.copy(downloadScheduleEnabled = v)
                    }
                },
            )
            // Conditional: hour pickers only when schedule on.
            if (settings.downloadScheduleEnabled) {
                Text(
                    "Start hour",
                    style = MaterialTheme.typography.bodyLarge,
                )
                FadeEdgeChipRow {
                    (0..23).forEach { hour ->
                        NovaChip(
                            NetworkGate.hourLabel(hour),
                            settings.downloadScheduleStartHour == hour,
                        ) {
                            vm.updateSettings {
                                it.copy(
                                    downloadScheduleStartHour = hour,
                                )
                            }
                        }
                    }
                }
                Text(
                    "End hour",
                    style = MaterialTheme.typography.bodyLarge,
                )
                FadeEdgeChipRow {
                    (0..23).forEach { hour ->
                        NovaChip(
                            NetworkGate.hourLabel(hour),
                            settings.downloadScheduleEndHour == hour,
                        ) {
                            vm.updateSettings {
                                it.copy(
                                    downloadScheduleEndHour = hour,
                                )
                            }
                        }
                    }
                }
            }
            Text(
                "Speed limit",
                style = MaterialTheme.typography.bodyLarge,
            )
            FadeEdgeChipRow {
                AppSettings.DOWNLOAD_SPEED_OPTIONS_KBPS.forEach { kbps ->
                    NovaChip(
                        if (kbps == 0) {
                            "Unlimited"
                        } else if (kbps < 1024) {
                            "$kbps KB/s"
                        } else {
                            val mbps = kbps / 1024.0
                            if (mbps % 1.0 == 0.0) {
                                "${mbps.toInt()} MB/s"
                            } else {
                                "$mbps MB/s"
                            }
                        },
                        settings.downloadSpeedLimitKbps == kbps,
                    ) {
                        vm.updateSettings {
                            it.copy(downloadSpeedLimitKbps = kbps)
                        }
                    }
                }
            }
            // Conditional: orphan cleanup only when orphans
            // actually exist, as one compact row.
            if (summary != null && summary.orphanCount > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        summary.orphanCount.toString() +
                            " orphaned file" +
                            if (summary.orphanCount == 1) {
                                ""
                            } else {
                                "s"
                            } + " · " + DownloadStorage
                                .formatBytes(summary.orphanBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    GlassButton(
                        text = "Clean up",
                        small = true,
                        compact = true,
                        onClick = {
                            settingsScope.launch {
                                val freed = vm.cleanUpOrphans()
                                downloadSummary = runCatching {
                                    vm.downloadStorageSummary()
                                }.getOrNull()
                                NovaToast.makeText(
                                    context,
                                    "Freed " + DownloadStorage
                                        .formatBytes(freed),
                                    NovaToast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    )
                }
            }
        }
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("extras"))) {
            item(key = "extras") {
                SettingsGroupCard(
                    title = "Player extras",
                    subtitle = "Subtitles • audio • Skip Intro",
                    icon = "extras",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "extras" else "extras" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "extras") null else "extras"
                        } else {
                            searchCollapsed = if ("extras" in searchCollapsed)
                                searchCollapsed - "extras" else searchCollapsed + "extras"
                        }
                    },
                ) {
        // Player extras, cleaned up (v1.2.161): grouped
        // (Playback / Skip / Subtitles / Language / TV),
        // short one-line descriptions, skip fallback slider
        // only when it can actually apply, subtitle look in
        // one card, language chip rows with a fading edge.
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExtrasSectionHeader("Playback")
            SettingsSwitch(
                title = "Auto-play next episode",
                subtitle = "Countdown at episode end, tap to cancel",
                checked = settings.autoNextEpisode,
                onChecked = { v -> vm.updateSettings { it.copy(autoNextEpisode = v) } },
            )
            SettingsSwitch(
                title = "Resume last live channel",
                subtitle = "Reopen it when the app starts",
                checked = settings.resumeLastLive,
                onChecked = { v -> vm.updateSettings { it.copy(resumeLastLive = v) } },
            )
            SettingsSwitch(
                title = "Playback stats overlay",
                subtitle = "Resolution, bitrate, codec, buffer",
                checked = settings.statsOverlay,
                onChecked = { v -> vm.updateSettings { it.copy(statsOverlay = v) } },
            )
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("Skip")
            SettingsSwitch(
                title = "Skip Intro & Next Episode",
                subtitle = "Exact timestamps only — no data, no button",
                checked = settings.skipSegmentsEnabled,
                onChecked = { v -> vm.updateSettings { it.copy(skipSegmentsEnabled = v) } },
            )
            // Conditional: the fixed-seconds fallback only
            // exists when exact segments are off (the player
            // shows it only then), so its slider does too.
            if (!settings.skipSegmentsEnabled) {
                var skipLocal by remember(settings.skipIntroSeconds) {
                    mutableFloatStateOf(
                        settings.skipIntroSeconds.toFloat(),
                    )
                }
                Text(
                    "Fallback skip: ${skipLocal.toInt()}s",
                    style = MaterialTheme.typography.bodyLarge,
                )
                NovaSlider(
                    value = skipLocal,
                    onValueChange = { v -> skipLocal = v },
                    onValueChangeFinished = {
                        vm.updateSettings {
                            it.copy(
                                skipIntroSeconds = skipLocal.toInt(),
                            )
                        }
                    },
                    valueRange = 10f..180f,
                )
            }
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("Subtitles")
            // Subtitle look in one card: live preview on top,
            // then size, color and the three style toggles.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(NovaColors.InkCard)
                    .border(
                        1.dp,
                        NovaColors.Violet.copy(alpha = 0.30f),
                        RoundedCornerShape(20.dp),
                    )
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                var subSizeLocal by remember(settings.subtitleSizeSp) {
                    mutableFloatStateOf(
                        settings.subtitleSizeSp.toFloat(),
                    )
                }
                SubtitleStylePreview(
                    sizeSp = subSizeLocal.toInt(),
                    colorName = settings.subtitleColor,
                    background = settings.subtitleBackground,
                    bold = settings.subtitleBold,
                    outline = settings.subtitleOutline,
                )
                Text(
                    "Size: ${subSizeLocal.toInt()}sp",
                    style = MaterialTheme.typography.bodyLarge,
                )
                NovaSlider(
                    value = subSizeLocal,
                    onValueChange = { v -> subSizeLocal = v },
                    onValueChangeFinished = {
                        vm.updateSettings {
                            it.copy(
                                subtitleSizeSp = subSizeLocal.toInt(),
                            )
                        }
                    },
                    valueRange = 12f..32f,
                )
                FadeEdgeChipRow {
                    AppSettings.SUBTITLE_COLORS.forEach { color ->
                        NovaChip(
                            color,
                            settings.subtitleColor == color,
                        ) {
                            vm.updateSettings {
                                it.copy(subtitleColor = color)
                            }
                        }
                    }
                }
                SettingsSwitch(
                    title = "Background",
                    subtitle = "Dark box behind text",
                    checked = settings.subtitleBackground,
                    onChecked = { v ->
                        vm.updateSettings {
                            it.copy(subtitleBackground = v)
                        }
                    },
                )
                SettingsSwitch(
                    title = "Bold",
                    subtitle = "Thicker text",
                    checked = settings.subtitleBold,
                    onChecked = { v ->
                        vm.updateSettings { it.copy(subtitleBold = v) }
                    },
                )
                SettingsSwitch(
                    title = "Outline",
                    subtitle = "Dark edge over bright scenes",
                    checked = settings.subtitleOutline,
                    onChecked = { v ->
                        vm.updateSettings {
                            it.copy(subtitleOutline = v)
                        }
                    },
                )
            }
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("Language")
            Text(
                "Preferred audio",
                style = MaterialTheme.typography.bodyLarge,
            )
            FadeEdgeChipRow {
                AppSettings.LANGUAGES.forEach { lang ->
                    NovaChip(
                        if (lang.isBlank()) "Auto"
                        else lang.uppercase(),
                        settings.preferredAudioLanguage == lang,
                    ) {
                        vm.updateSettings {
                            it.copy(preferredAudioLanguage = lang)
                        }
                    }
                }
            }
            Text(
                "Preferred subtitles",
                style = MaterialTheme.typography.bodyLarge,
            )
            FadeEdgeChipRow {
                AppSettings.LANGUAGES.forEach { lang ->
                    NovaChip(
                        if (lang.isBlank()) "Auto"
                        else lang.uppercase(),
                        settings.preferredSubtitleLanguage == lang,
                    ) {
                        vm.updateSettings {
                            it.copy(preferredSubtitleLanguage = lang)
                        }
                    }
                }
            }
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            ExtrasSectionHeader("TV")
            SettingsSwitch(
                title = "Arabic subtitles on Samsung TV",
                subtitle = "Send Arabic subtitles when casting (DLNA)",
                checked = settings.dlnaArabicSubtitles,
                onChecked = { v ->
                    vm.updateSettings {
                        it.copy(dlnaArabicSubtitles = v)
                    }
                },
            )
        }
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("security"))) {
            item(key = "security") {
                SettingsGroupCard(
                    title = "Security & kids",
                    subtitle = "PIN • parental • kids mode",
                    icon = "security",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "security" else "security" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "security") null else "security"
                        } else {
                            searchCollapsed = if ("security" in searchCollapsed)
                                searchCollapsed - "security" else searchCollapsed + "security"
                        }
                    },
                ) {
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (settings.appLockEnabled) {
                Text(
                    "App lock is on (PIN + fingerprint/face when available).",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(text = "Change PIN", small = true, compact = true, onClick = { showAppLockSetup = true })
                    GlassButton(text = "Turn off", small = true, compact = true, onClick = { showAppLockDisable = true })
                }
            } else {
                GlassButton(text = "Set app lock PIN", small = true, compact = true, onClick = { showAppLockSetup = true })
            }
            SettingsSwitch(
                title = "Kids mode",
                subtitle = if (settings.parentalEnabled) {
                    "Only favorites are shown; exit needs the parental PIN"
                } else {
                    "Set a parental PIN first (below), then enable kids mode"
                },
                checked = settings.kidsMode,
                onChecked = { v ->
                    if (!v || settings.parentalEnabled) {
                        vm.updateSettings { it.copy(kidsMode = v) }
                    } else {
                        NovaToast.makeText(
                            context,
                            "Set a parental PIN first",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    }
                },
            )
        }
            Text("Parental control", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (settings.parentalEnabled) {
                Text(
                    "Adult categories are hidden behind your PIN.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(text = "Change PIN", small = true, compact = true, onClick = { showPinSetup = true })
                    GlassButton(text = "Turn off", small = true, compact = true, onClick = { showPinDisable = true })
                }
            } else {
                Text(
                    "Hide adult categories and channels behind a 4-digit PIN.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                GlassButton(text = "Set PIN and enable", small = true, compact = true, onClick = { showPinSetup = true })
            }
        }
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("data"))) {
            item(key = "data") {
                SettingsGroupCard(
                    title = "Data & backup",
                    subtitle = "Cache • history • export / import",
                    icon = "data",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "data" else "data" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "data") null else "data"
                        } else {
                            searchCollapsed = if ("data" in searchCollapsed)
                                searchCollapsed - "data" else searchCollapsed + "data"
                        }
                    },
                ) {
        // Data & backup, cleaned up (v1.2.161): cache total +
        // compact breakdown with two clear chips, library
        // clears as one compact row, backup as ONE row of
        // three actions, diagnostics as a quiet footer.
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val breakdown = cacheBreakdown
            val fmt = com.neo.novastream.data.CacheBudget::formatBytes
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Cache",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.InkCardSoft)
                        .border(
                            1.dp, NovaColors.accentGradient,
                            RoundedCornerShape(50),
                        )
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (breakdown == null) {
                            "Measuring…"
                        } else {
                            fmt(breakdown.totalBytes) + " total"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = NovaColors.Cyan,
                    )
                }
            }
            Text(
                if (breakdown == null) {
                    "Measuring cache…"
                } else {
                    "Catalog ${fmt(breakdown.catalogBytes)} · " +
                        "Posters ${fmt(breakdown.posterBytes)} · " +
                        "Trailers ${fmt(breakdown.trailerBytes)} · " +
                        "Playback ${fmt(breakdown.playbackBytes)} · " +
                        "Subtitles ${fmt(breakdown.subtitleBytes)}" +
                        if (breakdown.otherBytes > 0) {
                            " · Other ${fmt(breakdown.otherBytes)}"
                        } else {
                            ""
                        }
                },
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(
                    text = "Clear catalog",
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        vm.clearCache()
                        cacheBreakdown =
                            breakdown?.copy(catalogBytes = 0L)
                        NovaToast.makeText(
                            context,
                            "Catalog cache cleared — reloading catalog",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
                GlassButton(
                    text = if (cacheClearing) {
                        "Clearing…"
                    } else {
                        "Clear media"
                    },
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (!cacheClearing) {
                            cacheClearing = true
                            settingsScope.launch {
                                cacheBreakdown = runCatching {
                                    vm.clearMediaCaches()
                                }.getOrNull() ?: cacheBreakdown
                                cacheClearing = false
                                NovaToast.makeText(
                                    context,
                                    "Poster, trailer, playback & " +
                                        "subtitle cache cleared",
                                    NovaToast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    },
                )
            }
            Text(
                "Downloads, settings and profiles are never " +
                    "touched by cache clears.",
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextTertiary,
            )
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            Text(
                "Library" + (state.activeViewer?.let {
                    " • ${it.name}"
                } ?: ""),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(
                    text = "History (${progress.history.size})",
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        vm.clearHistory()
                        NovaToast.makeText(
                            context, "History cleared",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
                GlassButton(
                    text = "Favorites (${state.favorites.size})",
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        vm.clearFavorites()
                        NovaToast.makeText(
                            context, "Favorites cleared",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
                GlassButton(
                    text = "Continue (${progress.continueWatching.size})",
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        vm.clearContinue()
                        NovaToast.makeText(
                            context, "Cleared",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
            }
            Text(
                "Tap to clear that list.",
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextTertiary,
            )
            HorizontalDivider(
                color = NovaColors.Violet.copy(alpha = 0.22f),
            )
            Text(
                "Backup",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            // Backup in ONE row: plain export (no passwords),
            // encrypted export (passwords, passphrase), import.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(
                    text = "Export",
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        exportLauncher.launch("novastream-backup.json")
                    },
                )
                GlassButton(
                    text = "Encrypted",
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = { showExportPassphrase = true },
                )
                GlassButton(
                    text = "Import",
                    small = true,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        importLauncher.launch(
                            arrayOf("application/json", "*/*"),
                        )
                    },
                )
            }
            Text(
                "Export excludes passwords • Encrypted includes " +
                    "them, locked with a passphrase • Import " +
                    "previews first.",
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextTertiary,
            )
            // Diagnostics: quiet footer, not a full row.
            val diagnosticsInteraction =
                remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .pressBounce(diagnosticsInteraction, 0.985f)
                    .clickable(
                        interactionSource = diagnosticsInteraction,
                        indication = null,
                    ) {
                        diagnosticsLauncher.launch(
                            "streamora-diagnostics.txt",
                        )
                    }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Export diagnostics for support",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = NovaColors.TextTertiary,
                    textAlign = TextAlign.Center,
                )
            }
        }
                }
            }
        }

        if (settingsGroupVisible(settingsQuery, SETTINGS_KEYWORDS.getValue("about"))) {
            item(key = "about") {
                SettingsGroupCard(
                    title = "About",
                    subtitle = "Version • check for updates",
                    icon = "about",
                    expanded = if (settingsQuery.isBlank()) expandedSettingsGroup == "about" else "about" !in searchCollapsed,
                    onToggle = {
                        if (settingsQuery.isBlank()) {
                            expandedSettingsGroup =
                                if (expandedSettingsGroup == "about") null else "about"
                        } else {
                            searchCollapsed = if ("about" in searchCollapsed)
                                searchCollapsed - "about" else searchCollapsed + "about"
                        }
                    },
                ) {
        // About, cleaned up (v1.2.161): name + version pill on
        // one line, one short description, update as the
        // primary action, licenses as a flat row -- no card
        // nested inside the group card.
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Streamora",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                )
                val versionName = remember {
                    runCatching {
                        context.packageManager
                            .getPackageInfo(context.packageName, 0)
                            .versionName
                    }.getOrNull() ?: ""
                }
                if (versionName.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(NovaColors.InkCardSoft)
                            .border(
                                1.dp, NovaColors.accentGradient,
                                RoundedCornerShape(50),
                            )
                            .padding(
                                horizontal = 12.dp, vertical = 5.dp,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "v$versionName",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = NovaColors.Cyan,
                        )
                    }
                }
            }
            Text(
                "IPTV player for your own Xtream / M3U " +
                    "subscription. No content included.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            UpdateSettingsRow(vm = vm)
            val licensesInteraction =
                remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .pressBounce(licensesInteraction, 0.985f)
                    .clickable(
                        interactionSource = licensesInteraction,
                        indication = null,
                    ) { showLicenses = true }
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Open-source licenses",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "FFmpeg audio decoder (LGPL)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                    )
                }
                Icon(
                    Icons.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
                }
            }
        }

        if (settingsQuery.isNotBlank() && !settingsAnyVisible(settingsQuery, state.activeProfile?.name ?: "")) {
            item(key = "none") {
                SettingsGroupCard(
                    title = "No settings found",
                    subtitle = "Try “buffer”, “theme” or “PIN”",
                    icon = "about",
                    expanded = false,
                    onToggle = { settingsQuery = "" },
                ) {}
            }
        }
    }

    if (showLicenses) {
        val clipboard = LocalClipboardManager.current
        val ffmpegSourceUrl =
            "https://repo1.maven.org/maven2/io/put/" +
                "media3-ffmpeg-decoder/1.11.1+2/" +
                "media3-ffmpeg-decoder-1.11.1+2-" +
                "ffmpeg-source.tar.xz"
        NovaDialog(
            onDismissRequest = { showLicenses = false },
            icon = Icons.Filled.Description,
            title = "Open-source licenses",
            subtitle = "FFmpeg • LGPL-2.1-or-later",
            buttons = {
                GlassButton(
                    text = "Copy source link",
                    onClick = {
                        clipboard.setText(AnnotatedString(ffmpegSourceUrl))
                        NovaToast.makeText(
                            context, "FFmpeg source link copied",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = "Done",
                    fitText = true,
                    modifier = Modifier.weight(1f),
                    onClick = { showLicenses = false },
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    licensesText.ifBlank { "Loading notices…" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    // ---- Batch D backup dialogs ----
    if (showExportPassphrase) {
        var passphrase by remember { mutableStateOf("") }
        var confirmPassphrase by remember { mutableStateOf("") }
        NovaDialog(
            onDismissRequest = { showExportPassphrase = false },
            icon = Icons.Filled.Folder,
            title = "Encrypted backup",
            subtitle = "Data & backup",
            buttons = {
                GlassButton(
                    text = "Cancel",
                    onClick = { showExportPassphrase = false },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = "Export",
                    fitText = true,
                    enabled = passphrase.length >= 8 &&
                        passphrase == confirmPassphrase,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        pendingExportPassphrase = passphrase
                        showExportPassphrase = false
                        exportEncryptedLauncher.launch(
                            "streamora-backup-encrypted.json",
                        )
                    },
                )
            },
        ) {
            NovaDialogText(
                "The backup is locked with this passphrase and " +
                    "includes profile passwords. Without the " +
                    "passphrase it cannot be restored — there is " +
                    "no recovery.",
            )
            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = { Text("Passphrase (8+ characters)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(18.dp),
                colors = novaFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = confirmPassphrase,
                onValueChange = { confirmPassphrase = it },
                label = { Text("Repeat passphrase") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(18.dp),
                colors = novaFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            if (confirmPassphrase.isNotEmpty() &&
                passphrase != confirmPassphrase
            ) {
                NovaDialogText("Passphrases do not match yet.")
            }
        }
    }
    pendingImportText?.let { importText ->
        var passphrase by remember(importText) { mutableStateOf("") }
        var unlocking by remember(importText) { mutableStateOf(false) }
        NovaDialog(
            onDismissRequest = { pendingImportText = null },
            icon = Icons.Filled.Folder,
            title = "Encrypted backup",
            subtitle = "Import backup",
            buttons = {
                GlassButton(
                    text = "Cancel",
                    onClick = { pendingImportText = null },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = if (unlocking) "Unlocking…" else "Unlock",
                    fitText = true,
                    enabled = passphrase.isNotEmpty() && !unlocking,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        unlocking = true
                        settingsScope.launch {
                            vm.previewBackup(importText, passphrase)
                                .onSuccess { preview ->
                                    pendingImportText = null
                                    backupPreview = preview
                                }
                                .onFailure {
                                    unlocking = false
                                    NovaToast.makeText(
                                        context, it.message,
                                        NovaToast.LENGTH_LONG,
                                    ).show()
                                }
                        }
                    },
                )
            },
        ) {
            NovaDialogText(
                "This backup is encrypted. Enter its passphrase " +
                    "to preview what it contains — nothing is " +
                    "imported yet.",
            )
            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = { Text("Passphrase") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(18.dp),
                colors = novaFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    backupPreview?.let { preview ->
        var importing by remember(preview) { mutableStateOf(false) }
        NovaDialog(
            onDismissRequest = { backupPreview = null },
            icon = Icons.Filled.Download,
            title = "Import this backup?",
            subtitle = if (preview.encrypted) {
                "Encrypted backup preview"
            } else {
                "Backup preview"
            },
            buttons = {
                GlassButton(
                    text = "Cancel",
                    onClick = { backupPreview = null },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = if (importing) "Importing…" else "Import",
                    fitText = true,
                    enabled = !importing,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        importing = true
                        settingsScope.launch {
                            vm.importBackup(preview)
                                .onSuccess { added ->
                                    backupPreview = null
                                    NovaToast.makeText(
                                        context,
                                        if (added > 0) {
                                            "Backup imported " +
                                                "($added profile(s) added)"
                                        } else {
                                            "Backup imported"
                                        } + if (
                                            preview.backup
                                                .includesPasswords
                                        ) {
                                            ". Passwords restored."
                                        } else {
                                            ". Re-enter profile " +
                                                "passwords to use them."
                                        },
                                        NovaToast.LENGTH_LONG,
                                    ).show()
                                }
                                .onFailure {
                                    importing = false
                                    NovaToast.makeText(
                                        context, it.message,
                                        NovaToast.LENGTH_LONG,
                                    ).show()
                                }
                        }
                    },
                )
            },
        ) {
            if (preview.profileNames.isNotEmpty()) {
                NovaDialogText(
                    "Profiles: " +
                        preview.profileNames.joinToString(", "),
                )
            }
            preview.counts.forEach { (label, count) ->
                NovaDialogText("$label: $count")
            }
            if (preview.backup.exportedAtMs > 0) {
                NovaDialogText(
                    "Exported " + java.text.SimpleDateFormat(
                        "dd MMM yyyy HH:mm", java.util.Locale.US,
                    ).format(
                        java.util.Date(preview.backup.exportedAtMs),
                    ) + if (preview.backup.appVersion.isNotBlank()) {
                        " · Streamora " + preview.backup.appVersion
                    } else {
                        ""
                    },
                )
            }
            preview.warnings.forEach { warning ->
                NovaDialogText("• $warning")
            }
        }
    }
    if (showViewers) {
        ViewerSwitcherDialog(
            vm = vm,
            state = state,
            onDismiss = { showViewers = false },
            onServerProfiles = {
                showViewers = false
                onProfiles()
            },
        )
    }
    if (showPinSetup) {
        PinDialog(
            title = "Set parental PIN",
            onDismiss = { showPinSetup = false },
            onSubmit = { pin ->
                vm.setParentalPin(pin)
                showPinSetup = false
                NovaToast.makeText(context, "Parental control on", NovaToast.LENGTH_SHORT).show()
                true
            },
            confirmNewPin = true,
        )
    }
    if (showAppLockSetup) {
        PinDialog(
            title = "Set app lock PIN",
            onDismiss = { showAppLockSetup = false },
            onSubmit = { pin ->
                vm.setAppLockPin(pin)
                showAppLockSetup = false
                NovaToast.makeText(context, "App lock on", NovaToast.LENGTH_SHORT).show()
                true
            },
            confirmNewPin = true,
        )
    }
    if (showAppLockDisable) {
        PinDialog(
            title = "Enter app PIN to turn off",
            onDismiss = { showAppLockDisable = false },
            onSubmit = { pin ->
                val ok = vm.tryAppLock(pin)
                if (ok) {
                    vm.disableAppLock()
                    showAppLockDisable = false
                }
                ok
            },
            lockMessage = { vm.appLockPinLockMessage() },
        )
    }
    if (showPinDisable) {
        PinDialog(
            title = "Enter PIN to turn off",
            onDismiss = { showPinDisable = false },
            onSubmit = { pin ->
                val ok = vm.tryUnlockAdult(pin)
                if (ok) {
                    vm.disableParental()
                    showPinDisable = false
                }
                ok
            },
            lockMessage = { vm.parentalPinLockMessage() },
        )
    }
}

/**
 * Streamora Sync group (v1.2.190, expandable like every other
 * Settings group since v1.2.193): collapsed summary header,
 * expanded Nebula controls with vertical accent-gradient line,
 * gradient toggle, pairing-code box with Copy pill, Last synced
 * / Devices / Debug export rows. Opt-in only; the pairing code
 * never leaves this phone except by Mohammed copying it himself.
 */
@Composable
internal fun SyncBridgeCard(
    vm: AppViewModel,
    expanded: Boolean = false,
    onToggle: () -> Unit = {},
    onDebugExport: () -> Unit,
) {
    // Collect here, not in SettingsScreen: Bridge status ticks must
    // recompose only this card, never the whole Settings list.
    val bridge by vm.bridgeUiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showJoin by remember { mutableStateOf(false) }
    var showNewCode by remember { mutableStateOf(false) }
    val summary = when {
        bridge.syncing || bridge.status == "syncing" ->
            "Syncing… • Favorites, Continue, resume every device"
        bridge.status == "error" ->
            "Sync problem • Tap to check"
        bridge.enabled && bridge.lastSyncedAtMs > 0L ->
            "On • Synced ${bridgeLastSyncedText(bridge).substringBefore(" ·").lowercase()}"
        bridge.enabled -> "On • Favorites, Continue, resume every device"
        else -> "Off • Favorites, Continue, resume every device"
    }
    SettingsGroupCard(
        title = "Streamora Sync",
        subtitle = summary,
        icon = "sync",
        expanded = expanded,
        onToggle = onToggle,
    ) {
    // No IntrinsicSize.Min here (v1.2.192 crash fix): intrinsic
    // measurement reaches GradientButton(fitText=true), whose
    // BoxWithConstraints cannot answer intrinsic queries and
    // crashes composition on entering Settings. The accent line
    // is an overlay matched to the measured content instead.
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .padding(top = 2.dp, bottom = 2.dp)
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(50))
                .background(NovaColors.accentGradientVertical),
        )
        Column(Modifier.padding(start = 16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        "Streamora Sync",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "Favorites, Continue, resume every device",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 13.sp, lineHeight = 17.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
                BridgeToggle(
                    checked = bridge.enabled,
                    onCheckedChange = { vm.setBridgeEnabled(it) },
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Encrypted on this phone before it leaves. " +
                    "Streamora Sync only ever stores scrambled data.",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp, lineHeight = 20.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (bridge.pairingCode.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            MaterialTheme.colorScheme
                                .surfaceContainerHighest.copy(alpha = 0.72f),
                        )
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(18.dp),
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            "Pairing code",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                        Text(
                            bridge.pairingCode,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 20.sp, lineHeight = 24.sp,
                                letterSpacing = 1.sp,
                            ),
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    GradientButton(
                        text = "Copy",
                        fitText = true,
                        minHeight = 42.dp,
                        onClick = {
                            clipboard.setText(
                                AnnotatedString(bridge.pairingCode),
                            )
                            NovaToast.makeText(
                                context,
                                "Pairing code copied — keep it private",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            BridgeRow(
                label = "Last synced",
                value = bridgeLastSyncedText(bridge),
            )
            BridgeDivider()
            BridgeRow(
                label = "Devices",
                value = bridgeDevicesText(bridge),
            )
            BridgeDivider()
            BridgeRow(
                label = "Debug export",
                value = "Share a safe report",
                onClick = onDebugExport,
            )
            val statusText = when {
                bridge.syncing || bridge.status == "syncing" ->
                    "Syncing…"
                bridge.status == "waiting" ->
                    "Will sync after playback"
                bridge.status == "error" && bridge.error.isNotBlank() ->
                    bridge.error
                !bridge.enabled && bridge.pairingCode.isNotBlank() ->
                    "Sync is off — your data stays on this phone"
                else -> ""
            }
            if (statusText.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    statusText,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp, lineHeight = 17.sp,
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = if (bridge.status == "error") {
                        NovaColors.Magenta
                    } else {
                        NovaColors.Cyan
                    },
                )
            }
            Spacer(Modifier.height(14.dp))
            if (bridge.pairingCode.isBlank()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GradientButton(
                        text = "Create code",
                        fitText = true,
                        minHeight = 46.dp,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (vm.generateBridgeCode()) {
                                NovaToast.makeText(
                                    context,
                                    "Streamora Sync on — copy the code to " +
                                        "your other device",
                                    NovaToast.LENGTH_LONG,
                                ).show()
                            }
                        },
                    )
                    GlassButton(
                        text = "Join with code",
                        small = true,
                        compact = true,
                        modifier = Modifier.weight(1f),
                        onClick = { showJoin = true },
                    )
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassButton(
                        text = "Sync now",
                        icon = Icons.Filled.Refresh,
                        small = true,
                        compact = true,
                        enabled = bridge.enabled && !bridge.syncing,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.syncBridgeNow() },
                    )
                    GlassButton(
                        text = "Join code",
                        small = true,
                        compact = true,
                        modifier = Modifier.weight(1f),
                        onClick = { showJoin = true },
                    )
                    GlassButton(
                        text = "New code",
                        small = true,
                        compact = true,
                        modifier = Modifier.weight(1f),
                        onClick = { showNewCode = true },
                    )
                }
            }
        }
    }
    }

    if (showJoin) {
        var codeInput by remember { mutableStateOf("") }
        var joinError by remember { mutableStateOf("") }
        NovaDialog(
            onDismissRequest = { showJoin = false },
            icon = Icons.Filled.Sync,
            title = "Join with code",
            subtitle = "Streamora Sync",
            buttons = {
                GlassButton(
                    text = "Cancel",
                    onClick = { showJoin = false },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = "Join",
                    fitText = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (vm.joinBridge(codeInput)) {
                            showJoin = false
                            NovaToast.makeText(
                                context,
                                "Joining Streamora Sync…",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        } else {
                            joinError = "That code doesn't look " +
                                "complete — check it and try again."
                        }
                    },
                )
            },
        ) {
            NovaDialogText(
                "Enter the pairing code from your other device. " +
                    "This phone joins that vault and pulls its " +
                    "favorites, Continue, resume, history, " +
                    "settings. Treat the code " +
                    "like a password — anyone with it can join.",
            )
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = codeInput,
                onValueChange = {
                    codeInput = it.uppercase().take(16)
                    joinError = ""
                },
                label = { Text("Pairing code") },
                placeholder = { Text("XXXX-XXXX-XXXX") },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                colors = novaFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            if (joinError.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    joinError,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = NovaColors.Magenta,
                )
            }
        }
    }

    if (showNewCode) {
        NovaDialog(
            onDismissRequest = { showNewCode = false },
            icon = Icons.Filled.Refresh,
            title = "Create a new code?",
            subtitle = "Streamora Sync",
            danger = true,
            buttons = {
                GlassButton(
                    text = "Keep mine",
                    onClick = { showNewCode = false },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = "New code",
                    fitText = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        showNewCode = false
                        if (vm.generateBridgeCode()) {
                            NovaToast.makeText(
                                context,
                                "New code created — other devices " +
                                    "need it to keep syncing",
                                NovaToast.LENGTH_LONG,
                            ).show()
                        }
                    },
                )
            },
        ) {
            NovaDialogText(
                "This phone starts a fresh vault with a new " +
                    "pairing code. Your other devices keep the " +
                    "old code and stop syncing with this phone " +
                    "until you enter the new code on them. " +
                    "Nothing on this phone is deleted.",
            )
        }
    }
}

@Composable
private fun BridgeToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val thumbOffset by animateFloatAsState(
        targetValue = if (checked) 24f else 0f,
        animationSpec = if (AnimationPrefs.bouncy) {
            spring(dampingRatio = 0.62f, stiffness = 420f)
        } else {
            tween(durationMillis = 220, easing = FastOutSlowInEasing)
        },
        label = "bridgeToggle",
    )
    Box(
        modifier = Modifier
            .size(width = 56.dp, height = 48.dp)
            .pressBounce(interaction, 0.94f)
            .semantics {
                role = Role.Switch
                contentDescription = "Streamora Sync"
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
            ) { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 56.dp, height = 32.dp)
                .clip(RoundedCornerShape(50))
                .then(
                    if (checked) {
                        Modifier.background(NovaColors.accentGradient)
                    } else {
                        Modifier.background(
                            MaterialTheme.colorScheme
                                .surfaceContainerHighest,
                        ).border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(50),
                        )
                    },
                )
                .padding(3.dp),
        ) {
            Box(
                Modifier
                    .size(26.dp)
                    .graphicsLayer {
                        translationX = thumbOffset.dp.toPx()
                    }
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
    }
}

@Composable
private fun BridgeRow(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier
                        .pressBounce(interaction, 0.98f)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = onClick,
                        )
                } else {
                    Modifier
                },
            )
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 16.sp, lineHeight = 20.sp,
            ),
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp, lineHeight = 18.sp,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun BridgeDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    )
}

private fun bridgeLastSyncedText(bridge: BridgeUiState): String {
    if (bridge.syncing || bridge.status == "syncing") return "Syncing…"
    if (bridge.lastSyncedAtMs <= 0L) return "Never"
    val ageMs = System.currentTimeMillis() - bridge.lastSyncedAtMs
    val whenText = when {
        ageMs < 90_000L -> "Just now"
        ageMs < 3_600_000L -> "${ageMs / 60_000L}m ago"
        ageMs < 86_400_000L -> "${ageMs / 3_600_000L}h ago"
        else -> java.text.SimpleDateFormat(
            "d MMM, HH:mm", java.util.Locale.getDefault(),
        ).format(java.util.Date(bridge.lastSyncedAtMs))
    }
    val device = bridge.deviceName
        .removePrefix("realme ").removePrefix("samsung ")
        .ifBlank { "This phone" }
    return "$whenText · $device"
}

private fun bridgeDevicesText(bridge: BridgeUiState): String {
    val names = bridge.deviceNames.filter { it.isNotBlank() }
    if (names.isEmpty()) return "This phone"
    if (names.size == 1 && names.first() == bridge.deviceName) {
        return "This phone"
    }
    val shown = names.take(2).joinToString(" · ")
    return if (names.size > 2) "$shown +${names.size - 2}" else shown
}

private val SETTINGS_KEYWORDS: Map<String, String> = mapOf(
    "appearance" to "Appearance Theme • accent • animations design theme nebula silk aurora classic bouncy animations accent color dynamic color material you display refresh rate hz theme pack amoled pure black data saver metered mobile data font size grid columns start section dark light wallpaper download cast chromecast brightness language arabic english reduce motion contrast accessibility",
    "playback" to "Playback Buffer • format • user agent live stream format hls mpeg ts buffer profile user agent custom auto picture in picture pip keep screen on background audio lock screen bluetooth notification cast chromecast brightness volume",
    "sync" to "Streamora Sync Favorites, Continue, resume every device sync bridge pairing code copy generate join encrypted favorites continue resume history settings devices debug export safe report",
    "catalog" to "Catalog refresh Auto-refresh • server health automatic refresh manual catalog updated refresh catalog now server health check ping account",
    "downloads" to "Downloads & storage Folder • Wi-Fi only • schedule • speed download folder storage wifi wi-fi only schedule hours night speed limit kbps mbps pause resume share export orphan cleanup free space total metered data saver",
    "extras" to "Player extras Subtitles • audio • Skip Intro auto play next episode skip intro playback stats overlay resume last live channel arabic subtitles samsung tv dlna caption subtitle size color background preferred audio language preferred subtitle language",
    "security" to "Security & kids PIN • parental • kids mode app lock pin fingerprint face kids mode parental control adult categories hide unlock",
    "data" to "Data & backup Cache • history • export / import clear catalog cache watch history favorites continue watching export backup import restore passwords encrypted passphrase preview complete download downloads diagnostics support log",
    "about" to "About Version • check for updates update available check updates version streamora iptv player xtream m3u licenses ffmpeg open source lgpl"
)

private fun settingsGroupVisible(query: String, keywords: String): Boolean {
    val q = query.trim().lowercase()
    if (q.isBlank()) return true
    val haystack = keywords.lowercase()
    return q.split(Regex("\\s+")).all { it in haystack }
}

private fun settingsAnyVisible(query: String, profileName: String): Boolean =
    (SETTINGS_KEYWORDS.values + "Manage profiles profile server account connected $profileName")
        .any { settingsGroupVisible(query, it) }

@Composable
private fun SettingsSearchField(value: String, onValueChange: (String) -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f))
            .border(1.dp, NovaColors.auroraRim, shape)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            Icons.Filled.Search,
            contentDescription = null,
            tint = NovaColors.Cyan,
            modifier = Modifier.size(25.dp),
        )
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    stringResource(R.string.settings_search_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 17.sp,
                ),
                cursorBrush = SolidColor(NovaColors.Magenta),
                keyboardOptions = KeyboardOptions(
                    imeAction = androidx.compose.ui.text.input.ImeAction.Search
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isEmpty()) {
            Text(
                "try \"buffer\"",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.settings_search_clear))
            }
        }
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    subtitle: String,
    icon: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    val interaction = remember { MutableInteractionSource() }
    // Smooth expand/close (v1.2.71): ONE Animatable fraction read only
    // in the layout + draw phases, so animating never recomposes the
    // card or its (heavy) content per frame. The old AnimatedVisibility
    // + slow spring + fade recomposed/redrew everything each frame and
    // felt laggy even at 120 Hz. Height is clipped in layout, so the
    // content can never overlap neighbouring cards, and cards below
    // glide with the animated height. Frame pacing follows the panel
    // (120/90/60 Hz) because the spring is time-based, not frame-count.
    val fraction = remember { Animatable(if (expanded) 1f else 0f) }
    var contentComposed by remember { mutableStateOf(expanded) }
    LaunchedEffect(expanded) {
        if (expanded) contentComposed = true
        fraction.animateTo(
            targetValue = if (expanded) 1f else 0f,
            animationSpec = if (AnimationPrefs.bouncy) {
                // Firm spring: settles in ~300 ms with a hint of bounce
                // (clipped, so overshoot never spills over other cards).
                spring(dampingRatio = 0.72f, stiffness = 420f)
            } else {
                tween(durationMillis = 240, easing = FastOutSlowInEasing)
            },
        )
        if (!expanded) contentComposed = false
    }
    val chevronRotation = animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = if (AnimationPrefs.bouncy) {
            spring(dampingRatio = 0.55f, stiffness = 420f)
        } else {
            tween(durationMillis = 240, easing = FastOutSlowInEasing)
        },
        label = "settingsChevron",
    )
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val cardBrush = remember(surfaceHigh, surface) {
        Brush.verticalGradient(listOf(surfaceHigh, surface))
    }
    // Silk sheen: one soft diagonal band across the right of each
    // opaque category box. Neutral white (not theme-pack mood):
    // packs must not wash tint over cards/text/icons.
    val sheenBrush = remember {
        Brush.linearGradient(
            colorStops = arrayOf(
                0f to Color.Transparent,
                0.52f to Color.Transparent,
                0.76f to Color.White.copy(alpha = 0.07f),
                0.90f to Color.White.copy(alpha = 0.03f),
                1f to Color.Transparent,
            ),
            start = Offset.Zero,
            end = Offset.Infinite,
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardBrush)
            .drawBehind {
                // Anchor sheen to header height so it doesn't migrate
                // or pool at the bottom of an expanded card.
                drawRect(
                    brush = sheenBrush,
                    size = Size(size.width, minOf(size.height, 110.dp.toPx())),
                )
            }
            .border(1.dp, NovaColors.auroraRim, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pressBounce(interaction, 0.98f)
                .clickable(interactionSource = interaction, indication = null, onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsGroupIcon(icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 23.sp),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    softWrap = true,
                )
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.KeyboardArrowRight,
                    contentDescription = stringResource(
                        if (expanded) R.string.settings_collapse
                        else R.string.settings_expand,
                        title,
                    ),
                    modifier = Modifier
                        .size(22.dp)
                        // Draw-phase read: rotation never recomposes.
                        .graphicsLayer { rotationZ = chevronRotation.value },
                )
            }
        }
        if (contentComposed) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val f = fraction.value.coerceIn(0f, 1f)
                        translationY = (1f - f) * -42f
                        scaleX = 0.97f + f * 0.03f
                        scaleY = 0.97f + f * 0.03f
                        transformOrigin =
                            androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                    }
                    .padding(horizontal = 16.dp)
                    // Animated clipped height, layout-phase only: measure
                    // the content at full height once, report
                    // fraction * height, clip the rest. No per-frame
                    // recomposition, no overlap, cheap at any refresh rate.
                    // Hard clip to the animated height (no fade layer:
                    // alpha forced a full redraw of heavy content).
                    .drawWithContent {
                        clipRect(0f, 0f, size.width, size.height) { this@drawWithContent.drawContent() }
                    }
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(
                            constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
                        )
                        val animatedHeight =
                            (placeable.height * fraction.value.coerceIn(0f, 1f)).toInt()
                        layout(placeable.width, animatedHeight) {
                            placeable.placeRelative(0, 0)
                        }
                    },
            ) {
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(NovaColors.accentGradient)
                )
                Spacer(Modifier.height(14.dp))
                content()
                // Bottom inset (screenshot: Start-section chips
                // clipped against the card's bottom corner).
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun SettingsGroupIcon(kind: String) {
    val fg = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.78f))
            .border(1.dp, NovaColors.auroraRim, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(when (kind) { "appearance" -> 42.dp; "profile" -> 34.dp; else -> 27.dp })) {
            val w = size.width
            val h = size.height
            val stroke = Stroke(width = w * 0.075f, cap = StrokeCap.Round)
            when (kind) {
                "profile" -> {
                    // Option D (approved preview): simple thin white
                    // outline person, nothing else — quieter than the
                    // other Settings icons, clean at row size.
                    val thin = Stroke(width = w * 0.055f, cap = StrokeCap.Round)
                    drawCircle(fg, w * 0.145f, Offset(w * 0.5f, h * 0.335f), style = thin)
                    drawArc(
                        fg, 180f, 180f, false,
                        topLeft = Offset(w * 0.20f, h * 0.50f),
                        size = Size(w * 0.60f, h * 0.52f), style = thin,
                    )
                }
                "appearance" -> {
                    // Option C sun & moon yin (geometry refit v1.2.72):
                    // larger yin centre and larger, lobe-centred white
                    // sun/moon so both shapes read cleanly at the real
                    // 46dp Settings row size. The moon is a thick proper
                    // crescent (offset cut), not a thin sliver.
                    val cols = listOf(
                        Color(0xFFEC4899), Color(0xFF2DD4BF), Color(0xFF22D3EE),
                        Color(0xFF3B82F6), Color(0xFF8B5CF6), Color(0xFFD946EF),
                    )
                    cols.forEachIndexed { i, c ->
                        drawArc(
                            c, -90f + i * 60f + 3f, 54f, false,
                            topLeft = Offset(w * 0.075f, h * 0.075f),
                            size = Size(w * 0.85f, h * 0.85f),
                            style = Stroke(width = w * 0.11f, cap = StrokeCap.Butt),
                        )
                    }
                    // Yin centre: violet disc, cyan left lobe.
                    drawCircle(Color(0xFF9333EA), w * 0.35f, center)
                    drawArc(
                        Color(0xFF06B6D4), 90f, 180f, true,
                        topLeft = Offset(w * 0.15f, h * 0.15f),
                        size = Size(w * 0.70f, h * 0.70f),
                    )
                    drawCircle(Color(0xFF06B6D4), w * 0.175f, Offset(w * 0.5f, h * 0.325f))
                    drawCircle(Color(0xFF9333EA), w * 0.175f, Offset(w * 0.5f, h * 0.675f))
                    // White sun centred in the cyan lobe, even rays
                    // rotated 22.5° so no ray fights the yin boundary.
                    val sun = Offset(w * 0.365f, h * 0.365f)
                    for (i in 0 until 8) {
                        val a = Math.toRadians((i * 45 + 22.5))
                        val dx = kotlin.math.cos(a).toFloat()
                        val dy = kotlin.math.sin(a).toFloat()
                        drawLine(
                            Color(0xFFFFFBEB),
                            Offset(sun.x + dx * w * 0.095f, sun.y + dy * h * 0.095f),
                            Offset(sun.x + dx * w * 0.132f, sun.y + dy * h * 0.132f),
                            w * 0.032f, StrokeCap.Round,
                        )
                    }
                    drawCircle(Color(0xFFFFFBEB), w * 0.070f, sun)
                    // Thick ivory crescent centred in the violet lobe:
                    // full disc minus a smaller offset disc gives clean
                    // horns and a bold belly at row size.
                    val moon = Offset(w * 0.635f, h * 0.635f)
                    drawCircle(Color(0xFFFFFBEB), w * 0.105f, moon)
                    drawCircle(
                        Color(0xFF9333EA), w * 0.086f,
                        Offset(moon.x + w * 0.040f, moon.y - h * 0.040f),
                    )
                }
                "playback" -> {
                    drawRoundRect(
                        fg, Offset(w * 0.08f, h * 0.18f), Size(w * 0.84f, h * 0.64f),
                        androidx.compose.ui.geometry.CornerRadius(w * 0.12f), style = stroke,
                    )
                    val tri = Path().apply {
                        moveTo(w * 0.42f, h * 0.34f)
                        lineTo(w * 0.42f, h * 0.66f)
                        lineTo(w * 0.68f, h * 0.5f)
                        close()
                    }
                    drawPath(tri, NovaColors.Magenta)
                }
                "catalog" -> {
                    // Poster stack kept clear of the bottom-right badge
                    // (v1.2.71): stack sits top-left, badge bottom-right,
                    // neither overlaps the other nor the circle edge.
                    drawRoundRect(
                        NovaColors.Cyan, Offset(w * 0.26f, h * 0.04f),
                        Size(w * 0.46f, h * 0.60f),
                        androidx.compose.ui.geometry.CornerRadius(w * 0.09f), style = stroke,
                    )
                    drawRoundRect(
                        fg, Offset(w * 0.06f, h * 0.14f), Size(w * 0.48f, h * 0.64f),
                        androidx.compose.ui.geometry.CornerRadius(w * 0.09f), style = stroke,
                    )
                    val tri = Path().apply {
                        moveTo(w * 0.24f, h * 0.32f)
                        lineTo(w * 0.24f, h * 0.60f)
                        lineTo(w * 0.44f, h * 0.46f)
                        close()
                    }
                    drawPath(tri, NovaColors.Magenta)
                }
                "sync" -> {
                    // Option B Devices (approved preview): thin white
                    // TV with pink play, slightly darker cyan phone
                    // overlapping at the lower right — same
                    // stroke/circle as the other Settings group icons.
                    drawRoundRect(
                        fg, Offset(w * 0.04f, h * 0.16f), Size(w * 0.72f, h * 0.56f),
                        androidx.compose.ui.geometry.CornerRadius(w * 0.10f), style = stroke,
                    )
                    val tri = Path().apply {
                        moveTo(w * 0.34f, h * 0.32f)
                        lineTo(w * 0.34f, h * 0.56f)
                        lineTo(w * 0.54f, h * 0.44f)
                        close()
                    }
                    drawPath(tri, NovaColors.Magenta)
                    drawLine(fg, Offset(w * 0.28f, h * 0.84f), Offset(w * 0.52f, h * 0.84f), w * 0.075f, StrokeCap.Round)
                    drawRoundRect(
                        Color(0xFF0FB6D9), Offset(w * 0.62f, h * 0.42f), Size(w * 0.32f, h * 0.52f),
                        androidx.compose.ui.geometry.CornerRadius(w * 0.08f), style = stroke,
                    )
                    drawLine(Color(0xFF0FB6D9), Offset(w * 0.74f, h * 0.86f), Offset(w * 0.82f, h * 0.86f), w * 0.06f, StrokeCap.Round)
                }
                "extras" -> {
                    listOf(0.28f, 0.5f, 0.72f).forEachIndexed { i, y ->
                        drawLine(muted, Offset(w * 0.12f, h * y), Offset(w * 0.88f, h * y), w * 0.07f, StrokeCap.Round)
                        val x = listOf(0.36f, 0.66f, 0.48f)[i]
                        drawCircle(NovaColors.accentColors[i % 3], w * 0.09f, Offset(w * x, h * y))
                        drawCircle(fg, w * 0.09f, Offset(w * x, h * y), style = stroke)
                    }
                }
                "security" -> {
                    val shield = Path().apply {
                        moveTo(w * 0.5f, h * 0.08f)
                        lineTo(w * 0.82f, h * 0.20f)
                        lineTo(w * 0.82f, h * 0.48f)
                        cubicTo(w * 0.82f, h * 0.72f, w * 0.68f, h * 0.86f, w * 0.5f, h * 0.94f)
                        cubicTo(w * 0.32f, h * 0.86f, w * 0.18f, h * 0.72f, w * 0.18f, h * 0.48f)
                        lineTo(w * 0.18f, h * 0.20f)
                        close()
                    }
                    drawPath(shield, fg, style = stroke)
                    drawLine(NovaColors.Cyan, Offset(w * 0.36f, h * 0.5f), Offset(w * 0.47f, h * 0.62f), w * 0.08f, StrokeCap.Round)
                    drawLine(NovaColors.Cyan, Offset(w * 0.47f, h * 0.62f), Offset(w * 0.66f, h * 0.38f), w * 0.08f, StrokeCap.Round)
                }
                "downloads" -> {
                    // Down arrow into a tray.
                    drawLine(fg, Offset(w * 0.5f, h * 0.14f), Offset(w * 0.5f, h * 0.58f), w * 0.09f, StrokeCap.Round)
                    drawLine(NovaColors.Cyan, Offset(w * 0.32f, h * 0.42f), Offset(w * 0.5f, h * 0.62f), w * 0.09f, StrokeCap.Round)
                    drawLine(NovaColors.Cyan, Offset(w * 0.68f, h * 0.42f), Offset(w * 0.5f, h * 0.62f), w * 0.09f, StrokeCap.Round)
                    drawLine(fg, Offset(w * 0.18f, h * 0.74f), Offset(w * 0.18f, h * 0.86f), w * 0.075f, StrokeCap.Round)
                    drawLine(fg, Offset(w * 0.18f, h * 0.86f), Offset(w * 0.82f, h * 0.86f), w * 0.075f, StrokeCap.Round)
                    drawLine(fg, Offset(w * 0.82f, h * 0.74f), Offset(w * 0.82f, h * 0.86f), w * 0.075f, StrokeCap.Round)
                }
                "data" -> {
                    drawOval(fg, Offset(w * 0.16f, h * 0.12f), Size(w * 0.68f, h * 0.28f), style = stroke)
                    drawLine(fg, Offset(w * 0.16f, h * 0.26f), Offset(w * 0.16f, h * 0.74f), w * 0.075f, StrokeCap.Round)
                    drawLine(fg, Offset(w * 0.84f, h * 0.26f), Offset(w * 0.84f, h * 0.74f), w * 0.075f, StrokeCap.Round)
                    drawArc(NovaColors.Cyan, 0f, 180f, false, Offset(w * 0.16f, h * 0.36f), Size(w * 0.68f, h * 0.28f), style = stroke)
                    drawArc(fg, 0f, 180f, false, Offset(w * 0.16f, h * 0.60f), Size(w * 0.68f, h * 0.28f), style = stroke)
                }
                else -> {
                    drawCircle(fg, w * 0.40f, center, style = stroke)
                    drawCircle(NovaColors.Cyan, w * 0.055f, Offset(w * 0.5f, h * 0.32f))
                    drawLine(fg, Offset(w * 0.5f, h * 0.46f), Offset(w * 0.5f, h * 0.70f), w * 0.085f, StrokeCap.Round)
                }
            }
        }
        if (kind == "catalog") {
            // Material Refresh glyph: correct arrow geometry at small size,
            // larger and clearer than the hand-drawn arc it replaces.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    // Fully inside the 46dp circle (centre ~12dp from
                    // card centre + 8.5dp radius < 23dp): the old 19dp
                    // badge at 4dp padding touched/clipped at the edge.
                    .padding(end = 6.dp, bottom = 6.dp)
                    .size(17.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .border(1.dp, NovaColors.Violet, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = null,
                    tint = NovaColors.Cyan,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

@Composable
private fun SettingsRow(title: String, subtitle: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .pressBounce(interaction, 0.98f)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Icon(
            Icons.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun SettingsSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onChecked(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onChecked,
            thumbContent = if (checked) {
                {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = NovaColors.Magenta,
                        modifier = Modifier.size(14.dp),
                    )
                }
            } else null,
            colors = SwitchDefaults.colors(
                checkedTrackColor = NovaColors.Magenta,
                checkedThumbColor = Color.White,
                checkedBorderColor = NovaColors.Cyan,
            ),
        )
    }
}


/**
 * Settings update row as a leaf collector for the split
 * UpdateState (structural phase 3): checking/progress ticks
 * recompose only this row, not the whole Settings list.
 */
@Composable
fun UpdateSettingsRow(vm: AppViewModel) {
    // Update is About's primary action (v1.2.161): full-width
    // gradient button, status as one quiet line under it.
    val update by vm.updateState.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GradientButton(
            text = when {
                update.updateChecking -> "Checking for updates…"
                update.updateAvailable ->
                    "Update available: v" +
                        update.availableUpdates.first().versionName
                else -> "Check for updates"
            },
            onClick = { vm.openUpdateDialog() },
            modifier = Modifier.fillMaxWidth(),
        )
        val status = when {
            update.updateChecking -> ""
            update.updateStatus.isNotBlank() -> update.updateStatus
            else -> "Checks automatically • patch notes included"
        }
        if (status.isNotBlank()) {
            Text(
                status,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Small aurora-tick section header inside Player extras. */
@Composable
private fun ExtrasSectionHeader(title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(width = 4.dp, height = 18.dp)
                .clip(RoundedCornerShape(50))
                // Same vertical gradient as the Facts tick.
                .background(NovaColors.accentGradientVertical),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * Horizontally scrolling chip row whose trailing edge fades
 * out (v1.2.161), so it reads as "more this way" instead of
 * chips being sliced by the card edge. The fade is a DstIn
 * mask in the draw phase -- no background-colour guessing,
 * works over any surface.
 */
@Composable
private fun FadeEdgeChipRow(
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = 0.99f }
            .drawWithContent {
                drawContent()
                val fadeWidth = 36.dp.toPx()
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Black, Color.Transparent),
                        startX = size.width - fadeWidth,
                        endX = size.width,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            .horizontalScroll(rememberScrollState())
            .padding(end = 36.dp),
        content = content,
    )
}

/** Label-left picker row for Playback (format / buffer). */
@Composable
private fun PlaybackPickerRow(
    label: String,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        content()
    }
}

/**
 * Appearance live preview (v1.2.161): a mini mock card in the
 * current accent/design so choices below preview instantly --
 * poster tile, title lines, gradient button, version pill.
 */
@Composable
private fun AppearanceLivePreview(
    settings: com.neo.novastream.data.AppSettings,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(NovaColors.InkCard)
            .border(
                1.dp,
                NovaColors.Violet.copy(alpha = 0.30f),
                RoundedCornerShape(20.dp),
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(width = 54.dp, height = 76.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(NovaColors.accentGradientDiagonal),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(28.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                settings.designTheme,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .height(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(NovaColors.InkCardSoft),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.48f)
                    .height(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(NovaColors.InkCardSoft),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(NovaColors.accentGradient)
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Play",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        }
    }
}
