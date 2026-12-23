package com.neo.novastream

import com.neo.novastream.data.ReminderText
import com.neo.novastream.ui.L10n
import com.neo.novastream.ui.LocaleSupport
import com.neo.novastream.ui.novaSeekFraction
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Audit subset D (v1.2.227): full Arabic Settings / toasts /
 * notifications / player descriptions, plurals, dates/numbers,
 * mirrored chevrons, missing-key + dead-key guards, resource
 * parity, and accessibility source guards (button roles,
 * single-node switch, seek semantics, 48dp, D-pad focus).
 * Compose semantics themselves need device/TalkBack verdict;
 * these tests lock the pure logic and the source wiring.
 */
class V227AuditDTest {

    private var wasArabic = false

    @Before fun setUp() {
        wasArabic = L10n.arabic
        L10n.arabic = true
    }

    @After fun tearDown() {
        L10n.arabic = wasArabic
    }

    // ---- exact + template translation ----

    @Test fun settingsPhrasesTranslate() {
        val phrases = listOf(
            "About", "Catalog refresh", "Downloads & storage",
            "Player extras", "Automatic refresh", "Server health",
            "Download schedule", "Auto-play next episode",
            "Set a parental PIN first", "Cache", "Backup",
            "Import this backup?", "Last synced", "Create code",
            "No settings found", "Check for updates",
            "Higher buffer = fewer stalls, slower start.",
            "Favorites, Continue, resume every device",
        )
        for (phrase in phrases) {
            assertTrue(phrase, L10n.t(phrase) != phrase)
        }
    }

    @Test fun toastAndPlayerDescriptionsTranslate() {
        val phrases = listOf(
            "Export failed", "Import failed", "App lock on",
            "Parental control on", "User agent saved",
            "Too late for a reminder", "Picture in picture",
            "Lock controls", "Unlock controls", "Back 10 seconds",
            "Forward 10 seconds", "Next channel",
            "Previous channel", "Close channel list", "TV volume",
            "See all", "Clear all", "Seek bar",
        )
        for (phrase in phrases) {
            assertTrue(phrase, L10n.t(phrase) != phrase)
        }
    }

    @Test fun interpolatedTemplatesTranslate() {
        assertTrue(L10n.t("History (12)").contains("١٢"))
        assertTrue(L10n.t("Update available: v1.2.227").contains("1.2.227"))
        assertTrue(
            L10n.t(
                "Catalog 1 MB · Posters 2 MB · Trailers 3 MB · " +
                    "Playback 4 MB · Subtitles 5 KB · Other 6 KB",
            ).contains("الكتالوج"),
        )
        assertTrue(
            L10n.t("Updated 22 Dec 10:00 · Manual only")
                .contains("يدوي فقط"),
        )
        assertTrue(L10n.t("On • Synced 5m ago").contains("٥"))
        assertTrue(L10n.t("5m ago · Pixel").contains("Pixel"))
        assertTrue(
            L10n.t(
                "Backup imported (3 profile(s) added). " +
                    "Passwords restored.",
            ).contains("كلمات المرور"),
        )
        assertTrue(
            L10n.t(
                "Server responded in 120 ms · Status: Active · " +
                    "Connections: 1/2",
            ).contains("الاتصالات"),
        )
        assertTrue(
            L10n.t("Quality, currently 1080p, 3 copies. Tap to change")
                .contains("1080p"),
        )
        assertTrue(L10n.t("Reminder set for News").contains("News"))
        assertTrue(L10n.t("Window 02:00–06:00 (all day)").contains("طوال"))
        assertTrue(L10n.t("Expires • 3d") != "Expires • 3d")
        assertTrue(L10n.t("Downloading update… 42%").contains("٤٢"))
        // Unknown user content passes through untouched.
        assertEquals("Some Movie Title", L10n.t("Some Movie Title"))
    }

    @Test fun englishModeIsIdentity() {
        L10n.arabic = false
        assertEquals("Settings", L10n.t("Settings"))
        assertEquals("3 downloads", L10n.downloads(3))
        assertEquals("1 copy", L10n.copies(1))
        assertEquals("2 copies", L10n.copies(2))
    }

    // ---- plurals / numbers / dates / chevrons ----

    @Test fun arabicPluralCategories() {
        assertEquals("لا تنزيلات", L10n.downloads(0))
        assertEquals("تنزيل واحد", L10n.downloads(1))
        assertEquals("تنزيلان", L10n.downloads(2))
        assertEquals("٣ تنزيلات", L10n.downloads(3))
        assertEquals("١٠ تنزيلات", L10n.downloads(10))
        assertEquals("١١ تنزيلًا", L10n.downloads(11))
        assertEquals("١٠٠ تنزيل", L10n.downloads(100))
        assertEquals("حلقتان", L10n.episodes(2))
        assertEquals("٥ دقائق", L10n.minutes(5))
        assertEquals("٣٠ ثانيةً", L10n.seconds(30))
    }

    @Test fun digitsNumbersAndDatesLocalize() {
        assertEquals("١٢٣", L10n.digits(123))
        assertTrue(L10n.number(1234567).contains("١"))
        // Arabic month name, not "Dec".
        val date = L10n.date(1766448000000L)
        assertFalse(date, date.contains("Dec"))
        assertEquals("‹", L10n.chevron(rtl = true))
        assertEquals("›", L10n.chevron(rtl = false))
        assertEquals("›", L10n.backChevron(rtl = true))
        assertEquals("العربية", L10n.languageName("ar"))
        assertEquals("الإنجليزية", L10n.languageName("en"))
    }

    @Test fun seekStateSpeaksPositionAndPercent() {
        val state = L10n.seekState(754_000, 3_600_000)
        assertTrue(state, state.contains("٪"))
        assertEquals(0f, novaSeekFraction(100, 0), 0.001f)
        assertEquals(0.5f, novaSeekFraction(500, 1000), 0.001f)
        assertEquals(1f, novaSeekFraction(2000, 1000), 0.001f)
        L10n.arabic = false
        assertTrue(L10n.seekState(60_000, 120_000).contains("50 percent"))
    }

    @Test fun reminderAndLocaleLanguageDecision() {
        assertTrue(ReminderText.isArabic("ar", "en"))
        assertTrue(ReminderText.isArabic("", "ar"))
        assertFalse(ReminderText.isArabic("en", "ar"))
        assertEquals("ar", ReminderText.locale(true).language)
        assertTrue(LocaleSupport.isArabic("ar-EG", "en"))
        assertTrue(LocaleSupport.isRtl("", "ar"))
        assertFalse(LocaleSupport.isArabic("en", "ar"))
    }

    // ---- missing-key / dead-key guards (source scan) ----

    private fun repoRoot(): File {
        val marker = "ui/src/main/java/com/neo/novastream/ui/L10n.kt"
        return listOf(File("."), File(".."), File("../.."))
            .firstOrNull { File(it, marker).exists() }
            ?: error("repo root not found from ${File(".").absolutePath}")
    }

    private fun mainKotlinFiles(root: File): List<File> =
        listOf("app", "ui", "feature", "data", "core")
            .map { File(root, it) }
            .filter { it.exists() }
            .flatMap { dir ->
                dir.walkTopDown()
                    .filter {
                        it.isFile && it.extension == "kt" &&
                            it.path.contains("src/main")
                    }
                    .toList()
            }

    private fun stripComments(source: String): String = source
        .replace(Regex("""\"\"\"[\s\S]*?\"\"\""""), "\"\"")
        .replace(Regex("""//[^\n]*"""), "")
        .replace(Regex("""/\*[\s\S]*?\*/"""), "")

    private fun literalsIn(source: String): List<String> =
        Regex(""""((?:[^"\\\n]|\\.)*)"""")
            .findAll(stripComments(source))
            .map { unescape(it.groupValues[1]) }
            .toList()

    private fun unescape(literal: String): String =
        literal.replace("\\\"", "\"").replace("\\\\", "\\")

    @Test fun everyL10nCallLiteralHasKeyOrTemplate() {
        val root = repoRoot()
        val missing = mutableListOf<String>()
        for (file in mainKotlinFiles(root)) {
            if (file.name == "L10n.kt") continue
            val source = stripComments(file.readText())
            for (match in Regex(
                """L10n\.t\("((?:[^"\\\n]|\\.)*)"\)""",
            ).findAll(source)) {
                val literal = unescape(match.groupValues[1])
                // Backup warnings localize by template recursion
                // over their exact keys (asserted below).
                if (literal == "• \$warning") continue
                val sampled = literal.replace(
                    Regex("""\$\{[^}]*\}|\$\w+"""), "3",
                )
                if (literal !in L10n.keys &&
                    !L10n.hasTranslation(sampled)
                ) {
                    missing += "${file.name}: $literal"
                }
            }
        }
        assertTrue("missing L10n keys: $missing", missing.isEmpty())
    }

    @Test fun settingsDisplayLiteralsTranslate() {
        val root = repoRoot()
        val uiDir = File(
            root, "app/src/main/java/com/neo/novastream/ui",
        )
        // Brand/code/animation-label/fragment literals that are
        // not user-facing phrases on their own.
        val allowlist = setOf(
            "Streamora", "HLS", "MPEG-TS", "XXXX-XXXX-XXXX",
            "v\$versionName", "• \$warning",
            "Updated ",
            "Display follows video fps (24fps film ",
            "Keep listening minimized / locked, ",
        )
        val pattern = Regex(
            """(?:Text|NovaDialogText|title|subtitle|label|text|""" +
                """contentDescription)\s*(?:=|\()\s*""" +
                """(?:L10n\.t\()?"((?:[^"\\\n]|\\.)*)"""",
        )
        val missing = mutableListOf<String>()
        uiDir.listFiles { f -> f.name.startsWith("Settings") }
            .orEmpty()
            .forEach { file ->
                val source = stripComments(file.readText())
                for (match in pattern.findAll(source)) {
                    val literal = unescape(match.groupValues[1])
                    if (!literal.contains(Regex("[A-Za-z]{3,}"))) continue
                    if (literal in allowlist) continue
                    // Animation labels: label = "bridgeToggle".
                    if (literal.matches(
                            Regex("""[a-z]+([A-Z][a-z]+)+"""),
                        )
                    ) continue
                    // Interpolated: sample the value, then the
                    // whole string must translate.
                    val sampled = literal.replace(
                        Regex("""\$\{[^}]*\}|\$\w+"""), "3",
                    )
                    if (!L10n.hasTranslation(sampled) &&
                        sampled !in L10n.keys
                    ) {
                        missing += "${file.name}: $literal"
                    }
                }
            }
        assertTrue(
            "untranslated Settings literals: $missing",
            missing.isEmpty(),
        )
        // Warning bullet template recursion over exact keys.
        assertTrue(
            L10n.t(
                "• No passwords in this backup — re-enter " +
                    "each profile password after importing.",
            ).contains("كلمات مرور"),
        )
    }

    @Test fun noNewDeadL10nKeys() {
        val root = repoRoot()
        val literals = mutableSetOf<String>()
        for (file in mainKotlinFiles(root)) {
            if (file.name == "L10n.kt") continue
            val source = stripComments(file.readText())
            literals += literalsIn(source)
            // Adjacent concatenated fragments join into phrases.
            for (match in Regex(
                """"((?:[^"\\\n]|\\.)*)"\s*\+\s*\n?\s*""" +
                    """"((?:[^"\\\n]|\\.)*)"""",
            ).findAll(source)) {
                literals += unescape(match.groupValues[1]) +
                    unescape(match.groupValues[2])
            }
        }
        // Keys reached dynamically (enum/option values, backup
        // count labels, health status, resource-duplicated
        // labels, multi-fragment concatenations) — audited
        // 2026-12-22; anything else unused must be deleted or
        // justified here.
        val dynamicAllowlist = setOf(
            // v229 slice 8: multi-fragment concatenations /
            // constants the literal scan cannot join.
            "Continue watching and My List keep their place; " +
                "discovery rows (including Recently watched) " +
                "move with the arrows. Order and hidden rows " +
                "are saved.",
            "Couldn't play through your phone, and this " +
                "stream's address contains your server login. " +
                "Sending it directly gives that login to the " +
                "TV. Tap \"Send anyway\" only if you trust " +
                "this TV.",
            "Hide password", "Show password",
            "No recordings yet. Open the TV Guide and tap " +
                "Record on a programme.",
            "Their My List, history, continue watching, " +
                "groups and taste on this server are deleted. " +
                "Other viewers and downloads are not touched.",
            "This stream can't be cast.",
            "Home", "Settings", "Appearance", "Username",
            "Password", "Account", "Expires", "Connections",
            "Status", "Room code", "Audio track", "Aspect ratio",
            "More options", "Search subtitles online", "Episode",
            "Download folder", "Diagnostics", "Downloading update…",
            "Parental control", "Theme", "System", "Dark", "Light",
            "Accent highlights", "Data saver", "Start section",
            "Auto-refresh", "Buffer profile", "Stream format",
            "User agent", "Custom user agent", "Color", "Delay",
            "Try again", "No official trailer found",
            "M3U playlist URL or imported file",
            "Backup server (optional, auto-failover)",
            "Server (http://host:port)", "Indigo", "Teal",
            "Violet", "Amber", "Rose", "Low", "Default", "High",
            "Vod", "Continue", "just now",
            "Episodes still loading…", "Watch", "Dismiss",
            "Seek bar",
            "Export excludes passwords • Encrypted includes " +
                "them, locked with a passphrase • Import " +
                "previews first.",
            "The backup is locked with this passphrase and " +
                "includes profile passwords. Without the " +
                "passphrase it cannot be restored — there is " +
                "no recovery.",
            "This backup is encrypted. Enter its passphrase " +
                "to preview what it contains — nothing is " +
                "imported yet.",
            "Downloaded files are not in the backup; their " +
                "entries return and Retry re-downloads them.",
            "Settings from the backup replace current " +
                "settings. PINs, kids mode and the download " +
                "folder stay as they are on this device.",
            "Enter the pairing code from your other device. " +
                "This phone joins that vault and pulls its " +
                "favorites, Continue, resume, history, " +
                "settings. Treat the code like a password — " +
                "anyone with it can join.",
            "This phone starts a fresh vault with a new " +
                "pairing code. Your other devices keep the " +
                "old code and stop syncing with this phone " +
                "until you enter the new code on them. " +
                "Nothing on this phone is deleted.",
        )
        val dead = L10n.keys.filter {
            it !in literals && it !in dynamicAllowlist
        }
        assertTrue("dead L10n keys: $dead", dead.isEmpty())
    }

    // ---- resource parity ----

    private fun resourceNames(file: File): Set<String> =
        Regex("""<(?:string|plurals) name="([^"]+)"""")
            .findAll(file.readText())
            .map { it.groupValues[1] }
            .toSet()

    @Test fun stringResourcesHaveArabicParity() {
        val root = repoRoot()
        val uiEn = resourceNames(
            File(root, "ui/src/main/res/values/strings.xml"),
        )
        val uiAr = resourceNames(
            File(root, "ui/src/main/res/values-ar/strings.xml"),
        )
        // app_name is translatable=false.
        assertEquals(uiEn - "app_name", uiAr)
        val dataEn = resourceNames(
            File(root, "data/src/main/res/values/strings.xml"),
        )
        val dataAr = resourceNames(
            File(root, "data/src/main/res/values-ar/strings.xml"),
        )
        assertEquals(dataEn, dataAr)
        // Arabic plurals carry every CLDR quantity.
        val ar = File(root, "ui/src/main/res/values-ar/strings.xml")
            .readText()
        for (quantity in listOf(
            "zero", "one", "two", "few", "many", "other",
        )) {
            assertTrue(quantity, ar.contains("quantity=\"$quantity\""))
        }
    }

    // ---- accessibility / token source guards ----

    @Test fun accessibilityWiringPresent() {
        val root = repoRoot()
        // Components.kt split (audit J): guard the package.
        val components = File(
            root, "ui/src/main/java/com/neo/novastream/ui",
        ).listFiles { f -> f.extension == "kt" }
            .orEmpty().sortedBy { it.name }
            .joinToString("\n") { it.readText() }
        // Main buttons announce as buttons (Gradient/Glass/
        // Danger/SectionPill/QualityPicker/GlassIconButton).
        assertTrue(
            components.split("role = Role.Button").size - 1 >= 6,
        )
        assertTrue(components.contains("fun Modifier.novaSeekSemantics"))
        assertTrue(components.contains("progressBarRangeInfo"))
        assertTrue(components.contains("setProgress"))
        assertTrue(components.contains("NovaTokens.TouchTarget"))
        assertTrue(components.contains("novaFocusRing"))
        assertTrue(components.contains("L10n.chevron(rtl)"))

        val settingsSync = File(
            root,
            "app/src/main/java/com/neo/novastream/ui/SettingsSync.kt",
        ).readText()
        // Single-node switch: row toggleable, visual switch only.
        assertTrue(settingsSync.contains("onCheckedChange = null"))
        assertTrue(settingsSync.contains("role = Role.Switch"))
        assertTrue(
            settingsSync.contains(
                "automirrored.filled.KeyboardArrowRight",
            ),
        )
        assertTrue(settingsSync.contains("EXTRA_IS_SENSITIVE"))
        assertTrue(settingsSync.contains("FLAG_SECURE"))

        val theme = File(
            root, "ui/src/main/java/com/neo/novastream/ui/Theme.kt",
        ).readText()
        assertTrue(theme.contains("object NovaTokens"))
        assertTrue(theme.contains("val TouchTarget = 48.dp"))
    }
}
