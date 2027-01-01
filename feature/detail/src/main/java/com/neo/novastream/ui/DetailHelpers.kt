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
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.MediaDownloads
import com.neo.novastream.data.BackupPreview
import com.neo.novastream.data.DownloadStorage
import com.neo.novastream.data.NetworkGate
import com.neo.novastream.data.ArtSlot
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
const val MAX_M3U_IMPORT_BYTES = 64 * 1024 * 1024
const val MAX_BACKUP_IMPORT_BYTES = 16 * 1024 * 1024

/**
 * Read [input] as UTF-8 text, aborting as soon as it exceeds
 * [maxBytes] instead of buffering the whole document first.
 * Null stream reads as empty, matching the old readText path.
 */
fun readImportTextCapped(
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
fun characterFirstName(character: String): String {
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
fun characterPillName(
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
fun CharacterPill(character: String) {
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
fun personDisplayName(name: String): String {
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
data class EpisodeSummary(val text: String, val trimmed: Boolean)

// Bounded summary cache (v1.2.135): the sentence scan re-ran on
// every lazy re-entry of an episode card during scroll.
val episodeSummaryCache: MutableMap<String, EpisodeSummary> =
    java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, EpisodeSummary>(64, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, EpisodeSummary>?,
            ): Boolean = size > 300
        }
    )

fun episodeSummary(plot: String, maxChars: Int = 195): EpisodeSummary {
    val key = "$maxChars\n$plot"
    episodeSummaryCache[key]?.let { return it }
    val computed = computeEpisodeSummary(plot, maxChars)
    episodeSummaryCache[key] = computed
    return computed
}

fun computeEpisodeSummary(plot: String, maxChars: Int): EpisodeSummary {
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
fun PersonDisplayName(name: String, maxWidth: androidx.compose.ui.unit.Dp) {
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
fun rememberMergedGenre(detail: StreamItem): String {
    // Cache key remembered (v1.2.135): genresFor() re-normalized
    // the title (cacheKey) on every recomposition, twice (hero +
    // body). Read this title's entries directly by the one key.
    val ratingKey = remember(detail.type, detail.name, detail.canonicalId) {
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
fun DetailHero(
    detail: StreamItem,
    onBack: () -> Unit,
    // False when provider art is identity-suspect (episodes
    // quarantined as a movie franchise): fetched identity art
    // only, clean Nebula fallback beats a wrong poster.
    providerArtTrusted: Boolean = true,
) {
    // Wide-only detail art (v1.2.172, Mohammed-approved
    // preview): a landscape backdrop fallback with no portrait
    // poster becomes a full-width banner below the back button
    // instead of a small wide rectangle in the 52% poster box.
    // Batch 4/6: the shape is decided in :data from the
    // ArtRecord (UiArtDecision.wideArt) — poster record keeps
    // the small centred poster exactly, backdrop-only record
    // is the banner, pending reserves wide only when no
    // trusted provider poster exists. The frozen decision
    // reports back so a quality-copy switch (same identity,
    // new provider id) cannot flip art or layout mid-entry;
    // the grid bitmap is the placeholder, same picture
    // sharper at detail size.
    val heroDecision = if (detail.type != ContentType.LIVE) {
        com.neo.novastream.data.UiData.bridge.artDecision(
            detail, ArtSlot.POSTER_DETAIL, providerArtTrusted,
        )
    } else {
        null
    }
    // titleKey strips quality/year tags, so quality copies
    // share one freeze key. NEVER include canonicalId here:
    // vod/series info fills it in after entry when the
    // catalog copy had none, and a changing freeze key reset
    // the frozen decision to the new identity's pending
    // monogram — poster painted, vanished to placeholder,
    // then repainted when the record landed (Mohammed's
    // A Conspiracy of Faith screenshot, v1.2.280). The first
    // showing poster now stays for the whole entry; the
    // canonical record applies at the next entry.
    val heroFreezeKey = "detail|${detail.type}|" +
        CatalogQuery.titleKey(detail.name)
    // Audit #4: layout shape predicted ONCE at entry from
    // the first decision, settles once when real art lands,
    // then locked (freezeHeroWideLayout). The live decision
    // is never re-read for layout, so pending->pending,
    // quality-copy switches and newer records cannot flip
    // the painted hero.
    val predictedWide = remember(heroFreezeKey) {
        heroDecision?.wideArt ?: false
    }
    var lockedWide by remember(heroFreezeKey) {
        mutableStateOf<Boolean?>(null)
    }
    val wideBanner = lockedWide ?: predictedWide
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
                contentDescription = L10n.t("Back"),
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
                // Small poster, container follows the decided
                // art aspect: full art, no crop, no bars.
                // Clean small poster (v1.2.58): 52% in every
                // theme, NO purple glow frame, NO rim border —
                // the v1.2.57 radial glow read as a thick purple
                // frame around the art on device.
                // Wide-only art (v1.2.172): full-width banner
                // aligned with the cards/buttons below (16dp
                // side padding), 16:9 ratio, rounded.
                ArtImage(
                    item = detail,
                    slot = ArtSlot.POSTER_DETAIL,
                    providerArtTrusted = providerArtTrusted,
                    freezeKey = heroFreezeKey,
                    onWideArtChanged = { wide, pending ->
                        lockedWide = com.neo.novastream.data
                            .freezeHeroWideLayout(
                                lockedWide, wide, pending,
                            )
                    },
                    modifier = if (wideBanner) {
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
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
                .padding(start = 20.dp, end = 20.dp, top = 16.dp),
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
fun DetailGlassAction(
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

