package com.neo.novastream.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics

// Glass surfaces, buttons, rows, dialogs and pickers,
// extracted verbatim from Components.kt (audit J). Same package.
// ------------------------------------------------------------ glass surfaces

/** Glass panel: translucent gradient fill + hairline border. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    onClick: (() -> Unit)? = null,
    pressScale: Float = 0.98f,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable () -> Unit,
) {
    val dark = LocalNovaDark.current
    val interaction = remember { MutableInteractionSource() }
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    Box(
        modifier = modifier
            .then(if (onClick != null) Modifier.pressBounce(interaction, pressScale) else Modifier)
            .clip(shape)
            .background(
                when {
                    dark && DesignPrefs.aurora -> NovaColors.auroraGlassFill
                    dark -> NovaColors.glassFill
                    else -> Brush.verticalGradient(
                        listOf(NovaColors.lightSurface, NovaColors.lightSurfaceVariant)
                    )
                }
            )
            .then(
                if (dark && DesignPrefs.aurora) {
                    Modifier.border(1.5.dp, NovaColors.auroraRim, shape)
                } else {
                    Modifier.border(
                        1.dp,
                        if (dark) NovaColors.glassBorder else NovaColors.lightOutlineVariant,
                        shape,
                    )
                }
            )
            .then(
                if (onClick != null) {
                    // D-pad focus visible + Button role (v229
                    // slice 8); ring only while focused, resting
                    // design unchanged. No mergeDescendants:
                    // inner buttons stay separate TalkBack stops.
                    Modifier
                        .novaFocusRing(shape)
                        .semantics { role = Role.Button }
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                        ) { onClick() }
                } else Modifier
            )
            .padding(contentPadding)
    ) {
        content()
    }
}

/**
 * Leanback / D-pad focus basics (audit D): clickable already
 * takes focus on TV, but indication=null hid it. This draws
 * the token focus ring only while focused — touch use and the
 * resting design are unchanged. Place after clip/background,
 * before clickable; hasFocus catches the clickable's focus.
 */
@Composable
fun Modifier.novaFocusRing(shape: Shape): Modifier {
    // TV/D-pad only (v1.2.308): on touch phones every card
    // paid a remember + onFocusChanged node x2-3 for a ring
    // that can never show. Resting design identical.
    val uiMode = androidx.compose.ui.platform
        .LocalConfiguration.current.uiMode
    val television = (uiMode and
        android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
        android.content.res.Configuration
            .UI_MODE_TYPE_TELEVISION
    if (!television) return this
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.hasFocus }
        .then(
            if (focused) {
                Modifier.border(
                    NovaTokens.FocusRingWidth, NovaColors.Cyan, shape,
                )
            } else {
                Modifier
            },
        )
}

/**
 * Premium selectable row for dialogs/menus (v1.2.95): glass
 * surface, accent border + gradient check disc when selected.
 * Shared so every menu in the app matches the player sheets
 * instead of plain Material text buttons.
 */
@Composable
fun NovaOptionRow(
    label: String,
    selected: Boolean = false,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val dark = LocalNovaDark.current
    val shape = RoundedCornerShape(NovaTokens.OptionRowRadius)
    val largeFont = rememberLargeFont()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = NovaTokens.TouchTarget)
            .clip(shape)
            .background(
                if (dark) {
                    if (selected) NovaColors.InkHighest
                    else NovaColors.InkCardSoft
                } else {
                    if (selected) NovaColors.lightSurfaceVariant
                    else NovaColors.lightSurface
                },
            )
            .border(
                1.dp,
                if (selected) {
                    NovaColors.Magenta.copy(alpha = 0.65f)
                } else if (dark) {
                    NovaColors.glassBorderSoft
                } else {
                    NovaColors.lightOutlineVariant
                },
                shape,
            )
            .novaFocusRing(shape)
            .semantics(mergeDescendants = true) {
                role = Role.RadioButton
                this.selected = selected
            }
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                L10n.t(label),
                fontWeight = if (selected) {
                    FontWeight.ExtraBold
                } else {
                    FontWeight.SemiBold
                },
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    L10n.t(subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // 160% font guard: subtitle wraps instead
                    // of truncating to one line.
                    maxLines = if (largeFont) 3 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(NovaColors.accentGradient),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Check, contentDescription = stringResource(R.string.a11y_selected),
                    tint = Color.White, modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}


/**
 * Premium dialog system (v1.2.101, Mohammed: no plain UI anywhere):
 * ONE shell for every dialog in the app — opaque Nebula ink gradient
 * surface, aurora rim, gradient icon tile (never a bare plain icon),
 * extra-bold title + subtitle, gradient hairline, fitted pill buttons.
 * Replaces every stock Material AlertDialog, whose flat surface and
 * naked square Stop icon read plain next to the rest of Streamora.
 */
@Composable
fun NovaDialog(
    onDismissRequest: () -> Unit,
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    danger: Boolean = false,
    // FLAG_SECURE on the dialog window itself (PIN entry,
    // integration K): screenshots/recording/recents blocked.
    secure: Boolean = false,
    buttons: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = LocalNovaDark.current
    val shape = RoundedCornerShape(30.dp)
    val screenHeightDp = androidx.compose.ui.platform
        .LocalConfiguration.current.screenHeightDp
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            securePolicy = if (secure) {
                SecureFlagPolicy.SecureOn
            } else {
                SecureFlagPolicy.Inherit
            },
        ),
    ) {
        Box(
            modifier = Modifier
                .popEntrance()
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .heightIn(max = (screenHeightDp * 0.92f).dp)
                .padding(horizontal = 22.dp)
                .shadow(20.dp, shape, clip = false)
                .clip(shape)
                .background(
                    if (dark) Brush.verticalGradient(
                        listOf(Color(0xFF17142E), NovaColors.InkRaised, Color(0xFF070A18)),
                    ) else Brush.verticalGradient(
                        listOf(NovaColors.lightSurface, NovaColors.lightSurfaceVariant),
                    ),
                )
                .border(1.2.dp, NovaColors.auroraRim, shape)
                .padding(22.dp),
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .shadow(10.dp, RoundedCornerShape(17.dp), clip = false)
                            .clip(RoundedCornerShape(17.dp))
                            .background(
                                if (danger) Brush.linearGradient(
                                    listOf(Color(0xFF8E2DE2), Color(0xFFFF416C)),
                                ) else NovaColors.accentGradientDiagonal,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            icon, contentDescription = null,
                            tint = Color.White, modifier = Modifier.size(27.dp),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            // Central localization (v229 slice 8):
                            // every dialog title/subtitle localizes
                            // here, call sites keep English keys.
                            L10n.t(title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            // 160% font: extra line instead of
                            // cutting the title off.
                            maxLines = if (
                                LocalEffectiveFontScale.current >= 1.3f
                            ) 3 else 2,
                        )
                        if (subtitle.isNotBlank()) {
                            Text(
                                L10n.t(subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = NovaColors.Magenta,
                                maxLines = if (
                                    LocalEffectiveFontScale.current >= 1.3f
                                ) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.accentGradient),
                )
                Spacer(Modifier.height(14.dp))
                // D fitting: content scrolls inside the capped
                // shell; header + buttons stay pinned on-screen
                // at 160% font / landscape. Inner bounded
                // scrollers (heightIn max) nest safely.
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) { content() }
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { buttons() }
            }
        }
    }
}

/** Body text inside [NovaDialog]: readable, never plain-grey. */
@Composable
fun NovaDialogText(text: String) {
    Text(
        L10n.t(text),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * 1.15f,
    )
}

/** Destructive gradient pill (delete/clear) matching GradientButton. */
@Composable
fun DangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    // Downloads approved low pill (v1.2.169): 36dp there,
    // default 50dp everywhere else unchanged.
    minHeight: Dp = 50.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    val largeFont = rememberLargeFont()
    Box(
        modifier = modifier
            .pressBounce(interaction, 0.96f)
            .shadow(6.dp, shape, clip = false)
            .clip(shape)
            .background(
                if (enabled) NovaTokens.dangerGradient
                else Brush.horizontalGradient(
                    listOf(Color.DarkGray, Color.DarkGray),
                ),
            )
            .novaFocusRing(shape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (!enabled) disabled()
            }
            .clickable(
                interactionSource = interaction, indication = null,
                enabled = enabled,
            ) { onClick() }
            .heightIn(min = minHeight)
            .padding(
                horizontal = 12.dp,
                vertical = if (minHeight < 50.dp) 4.dp else 8.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(
                    icon, contentDescription = null, tint = Color.White,
                    modifier = Modifier.size(
                        if (minHeight < 50.dp) 17.dp else 19.dp,
                    ),
                )
                Spacer(Modifier.width(7.dp))
            }
            Text(
                L10n.t(text), color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                // 160% font guard: wrap to two lines instead
                // of clipping the label.
                maxLines = if (largeFont) 2 else 1,
                softWrap = largeFont,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Styled glass text-field colors for dialog fields (no plain fields). */
@Composable
fun novaFieldColors(): androidx.compose.material3.TextFieldColors {
    val dark = LocalNovaDark.current
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = NovaColors.Magenta,
        unfocusedBorderColor = if (dark) NovaColors.glassBorder else NovaColors.lightOutlineVariant,
        focusedLabelColor = NovaColors.Magenta,
        cursorColor = NovaColors.Magenta,
        focusedContainerColor = if (dark) NovaColors.InkCardSoft.copy(alpha = 0.55f) else NovaColors.lightSurface,
        unfocusedContainerColor = if (dark) NovaColors.InkCardSoft.copy(alpha = 0.35f) else NovaColors.lightSurface,
        focusedTextColor = MaterialTheme.colorScheme.onSurface,
        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * Classic button surface (v1.2.16, restored at Mohammed's request):
 * the pre-liquid colors — primary violet -> magenta -> cyan gradient,
 * secondary dark navy glass pill, dark icon circles — NO outlines
 * at all (Mohammed, v1.2.16). Static:
 * no constant animation; motion is only the bouncy press scale.
 */
@Composable
fun Modifier.classicButton(
    shape: RoundedCornerShape,
    dark: Boolean = true,
    primary: Boolean = false,
    neonGlow: Boolean = false,
    // Play upgrade option 2 (Mohammed picked 2026-12-19):
    // deeper, richer accent gradient + soft lifted shadow.
    // Static only — no constant/pulsing animation.
    deepPrimary: Boolean = false,
): Modifier {
    val deepBrush = if (deepPrimary) {
        // Deepen + saturate each accent colour: push the
        // strongest channel up, pull the weakest down, then
        // darken overall so violet/pink/cyan read richer.
        fun Color.deepen(): Color {
            val mx = maxOf(red, green, blue)
            val mn = minOf(red, green, blue)
            fun ch(v: Float): Float {
                val sat = when {
                    v == mx -> (v * 1.08f).coerceAtMost(1f)
                    v == mn -> v * 0.55f
                    else -> v * 0.85f
                }
                return (sat * 0.88f).coerceIn(0f, 1f)
            }
            return Color(ch(red), ch(green), ch(blue), alpha)
        }
        Brush.horizontalGradient(
            NovaColors.accentColors.map {
                NovaColors.contrastSafeForWhite(it.deepen())
            },
        )
    } else {
        null
    }
    return this
        .then(
            // Approved subtle neon glow (restored v1.2.59):
            // soft coloured shadow blur. The v1.2.58 hard-edged
            // translucent halo rect read as a bad glow ring
            // around every button on device.
            when {
                deepPrimary -> Modifier.shadow(
                    16.dp, shape, clip = false,
                    ambientColor = NovaColors.Magenta.copy(alpha = 0.45f),
                    spotColor = NovaColors.Magenta.copy(alpha = 0.45f),
                )
                neonGlow -> Modifier.shadow(
                    8.dp, shape, clip = false,
                    ambientColor = NovaColors.auroraGlowColor.copy(alpha = 0.32f),
                    spotColor = NovaColors.auroraGlowColor.copy(alpha = 0.32f),
                )
                else -> if (primary) Modifier.shadow(4.dp, shape, clip = false) else Modifier
            }
        )
        .clip(shape)
        .background(
            when {
                // Primary = theme-pack accent gradient in BOTH
                // designs (v1.2.40: Aurora previously hardcoded
                // violet/blue/teal, so theme packs did nothing).
                deepPrimary && deepBrush != null -> deepBrush
                // White label sits on this: contrast-safe
                // stops (audit1 #44), same hue family/order.
                primary -> NovaColors.accentGradientContrastSafe
                // Aurora glass: pack-tinted translucent fill.
                dark && DesignPrefs.aurora -> NovaColors.auroraButtonFill
                dark -> Brush.horizontalGradient(
                    listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.05f))
                )
                else -> Brush.horizontalGradient(listOf(Color.White, Color.White))
            }
        )
        .then(
            if (dark && DesignPrefs.aurora && !primary) Modifier.border(
                1.dp,
                NovaColors.auroraButtonBorder,
                shape,
            )
            else if (neonGlow) Modifier.border(0.75.dp, Brush.horizontalGradient(listOf(Color(0xFFBFF3FF).copy(alpha = 0.75f), Color(0xFF7DEBFF).copy(alpha = 0.45f), Color(0xFFBFF3FF).copy(alpha = 0.75f))), shape)
            else Modifier
        )
}

/** Dark circle, no outline (heart/download). */
@Composable
fun Modifier.classicCircle(neonGlow: Boolean = false): Modifier {
    return this
        .then(
            if (neonGlow) Modifier.shadow(
                8.dp, CircleShape, clip = false,
                ambientColor = NovaColors.auroraGlowColor.copy(alpha = 0.32f),
                spotColor = NovaColors.auroraGlowColor.copy(alpha = 0.32f),
            ) else Modifier
        )
        .clip(CircleShape)
        .background(
            if (DesignPrefs.aurora) NovaColors.auroraButtonFill
            else Brush.horizontalGradient(
                listOf(Color.Black.copy(alpha = 0.38f), Color.Black.copy(alpha = 0.38f))
            )
        )
        .then(
            if (DesignPrefs.aurora) Modifier.border(
                1.dp,
                NovaColors.auroraButtonBorder,
                CircleShape,
            )
            else if (neonGlow) Modifier.border(0.75.dp, Brush.horizontalGradient(listOf(Color(0xFFBFF3FF).copy(alpha = 0.75f), Color(0xFF7DEBFF).copy(alpha = 0.45f), Color(0xFFBFF3FF).copy(alpha = 0.75f))), CircleShape)
            else Modifier
        )
}

/** Primary call-to-action with the signature accent gradient. */
@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    compact: Boolean = false,
    fitText: Boolean = false,
    // Approved Play design (v1.2.42): rounded glowing white play
    // triangle matching the approved reference proportion,
    // button shape/size unchanged.
    glowingIcon: Boolean = false,
    // Featured hero uses a smaller balanced glowing icon (v1.2.45);
    // detail Play keeps the full approved size (scale 1).
    glowingIconScale: Float = 1f,
    // Detail Play/Resume only: deeper gradient + soft shadow
    // (option 2). Other gradient buttons keep current colours.
    deepGradient: Boolean = false,
    // Downloads approved low pill (v1.2.169): 36dp there,
    // default 50dp everywhere else unchanged.
    minHeight: Dp = 50.dp,
    // Featured art-colour buttons (Mohammed 2026-12-28):
    // null = exact current accent fill, no outline.
    fillBrush: Brush? = null,
    borderBrush: Brush? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    val fill = fillBrush
    val border = borderBrush
    val label = L10n.t(text)
    val largeFont = rememberLargeFont()
    Box(
        modifier = modifier
            .pressBounce(interaction, 0.96f)
            .then(
                when {
                    !enabled -> Modifier.clip(shape)
                        .background(Color.DarkGray)
                    fill != null -> Modifier
                        .shadow(4.dp, shape, clip = false)
                        .clip(shape)
                        .background(fill)
                        .then(
                            if (border != null) {
                                Modifier.border(
                                    1.dp, border, shape,
                                )
                            } else {
                                Modifier
                            },
                        )
                    else -> Modifier.classicButton(
                        shape, primary = true,
                        deepPrimary = deepGradient,
                    )
                }
            )
            .novaFocusRing(shape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (!enabled) disabled()
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
            ) { onClick() }
            .heightIn(min = minHeight)
            .padding(
                horizontal = when {
                    compact -> 6.dp
                    fitText -> 10.dp
                    else -> 20.dp
                },
                vertical = if (minHeight < 50.dp) 4.dp else 8.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // NOTE: no fillMaxWidth here — inside a Row (title details) it would
        // expand Play to the full row and push heart/download/Trailer off-screen.
        // The Box contentAlignment=Center keeps icon+word centered at natural size
        // (and centered within weighted width in the Featured hero).
        val baseStyle = MaterialTheme.typography.labelLarge.copy(
            fontWeight = FontWeight.Bold,
            fontSize = MaterialTheme.typography.labelLarge.fontSize *
                if (glowingIcon) 1.14f else 1f,
        )
        @Composable
        fun Content(
            fontSize: androidx.compose.ui.unit.TextUnit,
            fitOverflow: TextOverflow = TextOverflow.Visible,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                if (icon != null) {
                    if (glowingIcon) {
                        // Approved reference, redone v1.2.42:
                        // v1.2.41's flat sharp triangle + faint
                        // circular halo washed out on the bright
                        // gradient (plain, no visible glow on
                        // device). Now: rounded-corner triangle
                        // with layered blurred glow strokes around
                        // the triangle shape itself (cyan outer,
                        // white inner), inner white->ice gradient
                        // + top shine, balanced 22dp height.
                        // Box 40x34dp + 16dp vertical padding =
                        // existing 50dp button; shape/size unchanged.
                        Box(
                            modifier = Modifier.size(width = 40.dp * glowingIconScale, height = 34.dp * glowingIconScale),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                // Strong soft halo behind triangle.
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colorStops = arrayOf(
                                            0f to Color.White.copy(alpha = 0.85f),
                                            0.35f to Color(0xFF7DD3FC).copy(alpha = 0.55f),
                                            0.7f to NovaColors.auroraGlowColor.copy(alpha = 0.25f),
                                            1f to Color.Transparent,
                                        ),
                                        center = Offset(cx, cy),
                                        radius = size.height * 0.62f,
                                    ),
                                    radius = size.height * 0.62f,
                                    center = Offset(cx, cy),
                                )
                                val th = 22.dp.toPx() * glowingIconScale
                                val tw = 18.dp.toPx() * glowingIconScale
                                val left = cx - tw * 0.40f
                                val r = 4.dp.toPx() * glowingIconScale // corner rounding
                                val path = Path().apply {
                                    moveTo(left + r * 0.4f, cy - th / 2f + r * 0.2f)
                                    quadraticTo(
                                        left, cy - th / 2f,
                                        left + r, cy - th / 2f + r * 0.55f,
                                    )
                                    lineTo(left + tw - r * 0.9f, cy - r * 0.45f)
                                    quadraticTo(
                                        left + tw, cy,
                                        left + tw - r * 0.9f, cy + r * 0.45f,
                                    )
                                    lineTo(left + r, cy + th / 2f - r * 0.55f)
                                    quadraticTo(
                                        left, cy + th / 2f,
                                        left + r * 0.4f, cy + th / 2f - r * 0.2f,
                                    )
                                    close()
                                }
                                // Layered glow: wide faint cyan,
                                // then tighter white — visibly
                                // blurred around the triangle.
                                drawPath(
                                    path,
                                    color = Color(0xFF38BDF8).copy(alpha = 0.38f),
                                    style = Stroke(
                                        width = 11.dp.toPx() * glowingIconScale,
                                        join = StrokeJoin.Round,
                                    ),
                                )
                                drawPath(
                                    path,
                                    color = Color.White.copy(alpha = 0.55f),
                                    style = Stroke(
                                        width = 6.dp.toPx() * glowingIconScale,
                                        join = StrokeJoin.Round,
                                    ),
                                )
                                // Inner gradient fill + shine.
                                drawPath(
                                    path,
                                    brush = Brush.linearGradient(
                                        colors = listOf(
                                            Color.White,
                                            Color(0xFFE0F2FE),
                                            Color(0xFFBAE6FD),
                                        ),
                                        start = Offset(left, cy - th / 2f),
                                        end = Offset(left + tw, cy + th / 2f),
                                    ),
                                )
                                drawPath(
                                    path,
                                    color = Color.White.copy(alpha = 0.9f),
                                    style = Stroke(
                                        width = 1.6.dp.toPx() * glowingIconScale,
                                        join = StrokeJoin.Round,
                                    ),
                                )
                            }
                        }
                    } else {
                        Icon(icon, contentDescription = null, tint = Color.White,
                            modifier = Modifier.size(
                                if (minHeight < 50.dp) 17.dp else 20.dp,
                            ))
                    }
                    Spacer(Modifier.width(if (compact) 4.dp else 8.dp))
                }
                Text(
                    label,
                    color = Color.White,
                    style = baseStyle.arabicTrackingSafe(label)
                        .copy(fontSize = fontSize),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    // 160% font guard (non-fitText): wrap to
                    // two lines instead of ellipsizing.
                    maxLines = if (largeFont && !fitText) 2 else 1,
                    overflow = if (fitText) fitOverflow
                    else if (compact) TextOverflow.Visible
                    else TextOverflow.Ellipsis,
                    softWrap = largeFont && !fitText,
                )
            }
        }
        if (fitText) {
            // Long labels (e.g. "Resume S1 E2 · 24:10") shrink to fit the
            // width the Row allocated — full label, never an ellipsis,
            // and heart/Trailer beside it keep their space.
            BoxWithConstraints(contentAlignment = Alignment.Center) {
                val measurer = rememberTextMeasurer()
                val density = LocalDensity.current
                val iconSpace = if (icon != null) (if (glowingIcon) 48.dp * glowingIconScale else 26.dp) else 0.dp
                val availablePx = with(density) { (maxWidth - iconSpace).toPx() }
                val measuredPx = remember(label, baseStyle, density.fontScale) {
                    measurer.measure(label, baseStyle, maxLines = 1, softWrap = false).size.width
                }
                // Audit #7: shared 0.40 floor (was 0.50 here,
                // 0.65 before that); below it, ellipsis
                // instead of spilling (Arabic / large-font
                // labels wider than the pill).
                val scale = shrinkToFitScale(
                    availablePx, measuredPx, fitRatio = 0.98f,
                )
                Content(
                    baseStyle.fontSize * scale,
                    fitOverflow = if (
                        shrinkNeedsEllipsis(
                            availablePx, measuredPx, 0.98f,
                        )
                    ) {
                        TextOverflow.Ellipsis
                    } else {
                        TextOverflow.Visible
                    },
                )
            }
        } else {
            Content(baseStyle.fontSize)
        }
    }
}

/** Secondary glass button. */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    compact: Boolean = false,
    neonGlow: Boolean = false,
    small: Boolean = false,
    horizontalPadding: Dp? = null,
    enabled: Boolean = true,
    // Featured row matches Play/heart height exactly
    // (default token height made Details taller than its
    // neighbours, breaking the row spacing).
    minHeight: Dp = NovaTokens.ButtonMinHeight,
    // Featured art-colour buttons (Mohammed 2026-12-28):
    // null = exact current glass fill/outline/text.
    fillBrush: Brush? = null,
    borderBrush: Brush? = null,
    contentColor: Color? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    val fill = fillBrush
    val border = borderBrush
    val dark = LocalNovaDark.current
    val largeFont = rememberLargeFont()
    Box(
        modifier = modifier
            .pressBounce(interaction, 0.96f)
            .then(
                if (fill != null) {
                    Modifier.clip(shape)
                        .background(fill)
                        .then(
                            if (border != null) {
                                Modifier.border(
                                    1.dp, border, shape,
                                )
                            } else {
                                Modifier
                            },
                        )
                } else {
                    Modifier.classicButton(
                        shape, dark, neonGlow = neonGlow,
                    )
                }
            )
            .novaFocusRing(shape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (!enabled) disabled()
            }
            .clickable(
                interactionSource = interaction, indication = null,
                enabled = enabled,
            ) { onClick() }
            .heightIn(min = if (small) NovaTokens.TouchTarget else minHeight)
            .padding(
                horizontal = horizontalPadding ?: when { compact -> 6.dp; small -> 14.dp; else -> 18.dp },
                vertical = if (small) 6.dp else 8.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = contentColor ?: MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(if (small) 17.dp else 20.dp))
                Spacer(Modifier.width(if (compact) 4.dp else if (small) 6.dp else 8.dp))
            }
            Text(
                L10n.t(text),
                color = (contentColor
                    ?: MaterialTheme.colorScheme.onSurface).copy(
                    alpha = if (enabled) 1f else 0.45f,
                ),
                style = (if (small) {
                    MaterialTheme.typography.labelMedium
                } else {
                    MaterialTheme.typography.labelLarge
                }).arabicTrackingSafe(L10n.t(text)),
                fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                // 160% font guard: wrap instead of clipping.
                maxLines = if (largeFont) 2 else 1,
                overflow = if (compact && !largeFont) {
                    TextOverflow.Visible
                } else {
                    TextOverflow.Ellipsis
                },
                softWrap = largeFont,
            )
        }
    }
}

/**
 * See-all pill (v1.2.139): small stylish shape hugging the word —
 * the old GlassButton was a tall 48dp pill dwarfing the section
 * title. Visual pill wraps the label tightly (12dp sides, 6dp
 * top/bottom) with a subtle aurora rim; the touch target stays
 * 48dp tall around it. Existing pressBounce only.
 */
@Composable
fun SeeAllButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    // Mirrored chevron in RTL (audit D).
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    SectionPillButton(
        L10n.t("See all") + " " + L10n.chevron(rtl),
        "See all", onClick, modifier,
    )
}

/**
 * Clear-all pill: identical small stylish shape to See all
 * (Mohammed: Clear all like See all, minimal, all rows) --
 * the old GlassButton circle dwarfed the section title.
 */
@Composable
fun ClearAllButton(onClick: () -> Unit, modifier: Modifier = Modifier) =
    SectionPillButton("Clear all", "Clear all", onClick, modifier)

@Composable
private fun SectionPillButton(
    label: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    val largeFont = rememberLargeFont()
    Box(
        modifier = modifier
            .heightIn(min = NovaTokens.TouchTarget)
            .pressBounce(interaction, 0.94f)
            .novaFocusRing(shape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = L10n.t(description)
            }
            .clickable(interactionSource = interaction, indication = null) {
                onClick()
            }
            .padding(end = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(shape)
                .background(if (LocalNovaDark.current) NovaTokens.PillSurface.copy(alpha = NovaTokens.PillSurfaceAlpha) else NovaColors.lightSurfaceVariant)
                .border(1.dp, NovaColors.auroraRim, shape)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                L10n.t(label),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = if (largeFont) 2 else 1,
                softWrap = largeFont,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Quality picker shape (replaces the old Versions chip text):
 * clear "Quality" label + copy count on the left, the CURRENT
 * selected quality in gradient + chevron on the right, so it
 * reads as a picker at a glance. Same glass/aurora-rim family
 * as See all / Clear all. Opens the existing Versions picker.
 */
@Composable
fun QualityPickerButton(
    currentQuality: String,
    copies: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    val largeFont = rememberLargeFont()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = NovaTokens.TouchTarget)
            .pressBounce(interaction, 0.97f)
            .clip(shape)
            .background(if (LocalNovaDark.current) NovaTokens.PillSurface.copy(alpha = NovaTokens.PillSurfaceAlpha) else NovaColors.lightSurfaceVariant)
            .border(1.dp, NovaColors.auroraRim, shape)
            .novaFocusRing(shape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = L10n.t(
                    "Quality, currently $currentQuality, " +
                        "$copies copies. Tap to change",
                )
            }
            .clickable(
                interactionSource = interaction, indication = null,
            ) { onClick() }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            L10n.t("Quality"),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = if (largeFont) 2 else 1,
            softWrap = largeFont,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            L10n.copies(copies),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
            maxLines = if (largeFont) 2 else 1,
            softWrap = largeFont,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.weight(1f))
        Text(
            L10n.t(currentQuality),
            style = MaterialTheme.typography.labelLarge.copy(
                brush = NovaColors.accentGradient,
            ),
            fontWeight = FontWeight.ExtraBold,
            maxLines = if (largeFont) 2 else 1,
            softWrap = largeFont,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            L10n.chevron(rtl),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** Circular glass icon button (top bars, card overlays). */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    neonGlow: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    // Accessibility (backlog D): touch target is at least 48dp
    // even when the visual circle is smaller (44dp default); the
    // label + button role live on the target, not the icon, so
    // TalkBack announces one button instead of an unlabelled tap.
    Box(
        modifier = modifier
            .size(maxOf(size, NovaTokens.TouchTarget))
            .pressBounce(interaction, 0.88f)
            .novaFocusRing(CircleShape)
            .semantics(mergeDescendants = true) {
                // Central player-description localization:
                // call sites passing English literals (PiP,
                // lock, ±10s, channels) localize here.
                this.contentDescription = L10n.t(contentDescription)
                role = Role.Button
            }
            .clickable(interactionSource = interaction, indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.size(size).classicCircle(neonGlow),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint,
                modifier = Modifier.size(iconSize))
        }
    }
}

/** Gradient icon tile used in settings rows / count cards. */
@Composable
fun IconTile(icon: ImageVector, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.32f))
            .background(NovaColors.accentGradientDiagonal),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White,
            modifier = Modifier.size(size * 0.52f))
    }
}
