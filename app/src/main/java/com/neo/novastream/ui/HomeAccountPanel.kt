package com.neo.novastream.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neo.novastream.data.AccountInfo

/**
 * Approved 2026-12-25 (even-stylish B): account info hidden by
 * default; pressing the viewer/server name expands this layered
 * Nebula glass panel inline between quick row and Featured,
 * pushing Featured down. Sized from available width: no clipping.
 */
@Suppress("FunctionNaming", "MagicNumber")
@Composable
internal fun HomeAccountPanel(
    expanded: Boolean,
    account: AccountInfo?,
    serverName: String?,
    counts: Triple<Int, Int, Int>,
    onSection: (Section) -> Unit,
) {
    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(
            tween(420, easing = FastOutSlowInEasing), Alignment.Top,
        ) + fadeIn(tween(300, delayMillis = 60)),
        exit = shrinkVertically(
            tween(340, easing = FastOutSlowInEasing), Alignment.Top,
        ) + fadeOut(tween(180)),
    ) {
        BoxWithConstraints(
            Modifier.fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 10.dp),
        ) {
            val fontScale = LocalDensity.current.fontScale
            val fit = (maxWidth.value / 360f).coerceIn(0.80f, 1.05f) /
                fontScale.coerceIn(1f, 1.6f)
            AccountPanelSurface(expanded) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    AccountPanelHeader(account, serverName, expanded, fit)
                    Spacer(Modifier.height(10.dp))
                    CountdownBar(account, expanded)
                    Spacer(Modifier.height(4.dp))
                    AccountStatsRow(counts, expanded, fit, onSection)
                }
            }
        }
    }
}

/** Fitted stylish arrow orb beside the server name. */
@Suppress("FunctionNaming", "MagicNumber")
@Composable
internal fun AccountExpandArrow(expanded: Boolean) {
    val rotation by animateFloatAsState(
        if (expanded) 180f else 0f,
        tween(320, easing = FastOutSlowInEasing),
        label = "accountArrowRotation",
    )
    Box(
        Modifier.size(24.dp)
            .shadow(
                6.dp, CircleShape, clip = false,
                ambientColor = NovaColors.Magenta.copy(alpha = 0.45f),
                spotColor = NovaColors.Cyan.copy(alpha = 0.45f),
            )
            .clip(CircleShape)
            .background(NovaColors.InkCard.copy(alpha = 0.82f))
            .background(NovaColors.auroraButtonFill)
            .border(
                1.1.dp,
                Brush.linearGradient(
                    listOf(NovaColors.Magenta, NovaColors.Violet, NovaColors.Cyan)
                ),
                CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            tint = NovaColors.Magenta,
            modifier = Modifier.size(17.dp)
                .graphicsLayer { rotationZ = rotation },
        )
    }
}

@Suppress("FunctionNaming", "MagicNumber")
@Composable
private fun AccountPanelSurface(expanded: Boolean, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    val sheen by animateFloatAsState(
        if (expanded) 1f else 0f,
        tween(950, delayMillis = 260, easing = FastOutSlowInEasing),
        label = "accountPanelSheen",
    )
    Box(
        Modifier.fillMaxWidth()
            .shadow(
                14.dp, shape, clip = false,
                ambientColor = NovaColors.Magenta.copy(alpha = 0.35f),
                spotColor = NovaColors.Cyan.copy(alpha = 0.35f),
            )
            .clip(shape)
            .background(NovaColors.InkCard.copy(alpha = 0.90f))
            .drawBehind {
                drawCircle(
                    NovaColors.Magenta.copy(alpha = 0.20f),
                    size.width * 0.42f,
                    Offset(size.width * 0.08f, -size.height * 0.25f),
                )
                drawCircle(
                    NovaColors.Violet.copy(alpha = 0.22f),
                    size.width * 0.48f,
                    Offset(size.width * 0.52f, size.height * 1.15f),
                )
                drawCircle(
                    NovaColors.Cyan.copy(alpha = 0.18f),
                    size.width * 0.40f,
                    Offset(size.width * 0.96f, -size.height * 0.20f),
                )
            }
            .background(NovaColors.auroraButtonFill)
            .border(
                1.2.dp,
                Brush.horizontalGradient(
                    listOf(NovaColors.Magenta, NovaColors.Violet, NovaColors.Cyan)
                ),
                shape,
            ),
    ) {
        content()
        if (sheen > 0f && sheen < 1f) {
            Canvas(Modifier.matchParentSize()) {
                val band = size.width * 0.34f
                val x = -band + (size.width + band * 2f) * sheen
                val path = Path().apply {
                    moveTo(x, size.height)
                    lineTo(x + band * 0.55f, 0f)
                    lineTo(x + band, 0f)
                    lineTo(x + band * 0.45f, size.height)
                    close()
                }
                drawPath(
                    path,
                    Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.10f),
                            Color.Transparent,
                        ),
                        startX = x, endX = x + band,
                    ),
                )
            }
        }
        Box(
            Modifier.align(Alignment.TopCenter)
                .fillMaxWidth(0.72f).height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.45f),
                            Color.Transparent,
                        )
                    )
                ),
        )
    }
}

@Suppress("FunctionNaming", "MagicNumber")
@Composable
private fun AccountPanelHeader(
    account: AccountInfo?,
    serverName: String?,
    expanded: Boolean,
    fit: Float,
) {
    val active = account?.status?.contains("active", true) == true
    val statusText = L10n.t(
        account?.status?.replaceFirstChar { it.uppercase() }
            ?.ifBlank { "Unknown" } ?: "Unknown"
    ) + if (account?.isTrial == true) " · trial" else ""
    val days = expiryDays(account)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.height(30.dp).clip(RoundedCornerShape(50))
                .background(Color(0xFF06281D).copy(alpha = 0.78f))
                .border(
                    1.dp,
                    (if (active) Color(0xFF34D399) else NovaColors.Gold)
                        .copy(alpha = 0.55f),
                    RoundedCornerShape(50),
                )
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier.size(7.dp).clip(CircleShape)
                    .background(if (active) Color(0xFF34D399) else NovaColors.Gold)
            )
            Spacer(Modifier.width(6.dp))
            PanelText(statusText, Color.White, (13f * fit).sp, FontWeight.ExtraBold)
        }
        Spacer(Modifier.width(9.dp))
        PanelText(
            if (serverName.isNullOrBlank()) L10n.t("Account")
            else "$serverName ${L10n.t("account")}",
            NovaColors.TextSecondary, (13f * fit).sp, FontWeight.Medium,
            Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        ExpiryRing(account, days, expanded)
        Spacer(Modifier.width(8.dp))
        Column {
            PanelText(
                expiryDaysText(days), Color.White,
                (14.5f * fit).sp, FontWeight.ExtraBold,
            )
            PanelText(
                if (account != null && account.expDate > 0)
                    "${L10n.t("Expires")} ${formatEpochDate(account.expDate)}"
                else L10n.t("Unlimited"),
                NovaColors.TextTertiary, (11f * fit).sp, FontWeight.Medium,
            )
        }
    }
}

@Suppress("FunctionNaming", "MagicNumber")
@Composable
private fun ExpiryRing(account: AccountInfo?, days: Int?, expanded: Boolean) {
    val animated by animateFloatAsState(
        if (expanded) expiryFraction(account, days) else 0f,
        tween(750, delayMillis = 120, easing = FastOutSlowInEasing),
        label = "expiryRing",
    )
    Box(
        Modifier.size(40.dp).clip(CircleShape)
            .background(NovaColors.Ink.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 2.6.dp.toPx()
            val inset = stroke / 2f + 1.dp.toPx()
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            drawArc(
                Color.White.copy(alpha = 0.14f), -90f, 360f, false,
                Offset(inset, inset), arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            if (animated > 0f) drawArc(
                Brush.sweepGradient(
                    listOf(
                        NovaColors.Magenta, NovaColors.Violet,
                        NovaColors.Cyan, NovaColors.Magenta,
                    )
                ),
                -90f, 360f * animated, false,
                Offset(inset, inset), arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        SandClockIcon(Color(0xFFF5B544), Modifier.size(15.dp, 17.dp))
    }
}

@Suppress("FunctionNaming", "MagicNumber")
@Composable
private fun CountdownBar(account: AccountInfo?, expanded: Boolean) {
    val animated by animateFloatAsState(
        if (expanded) expiryFraction(account, expiryDays(account)) else 0f,
        tween(750, delayMillis = 120, easing = FastOutSlowInEasing),
        label = "expiryBar",
    )
    Canvas(Modifier.fillMaxWidth().height(10.dp)) {
        val y = size.height / 2f
        val track = 3.5.dp.toPx()
        drawLine(
            Color.White.copy(alpha = 0.14f),
            Offset(0f, y), Offset(size.width, y), track, StrokeCap.Round,
        )
        if (animated > 0f) {
            val endX = size.width * animated
            drawLine(
                Brush.horizontalGradient(
                    listOf(NovaColors.Magenta, NovaColors.Violet, NovaColors.Cyan)
                ),
                Offset(0f, y), Offset(endX, y), track, StrokeCap.Round,
            )
            drawCircle(NovaColors.Cyan.copy(alpha = 0.45f), 5.2.dp.toPx(), Offset(endX, y))
            drawCircle(Color.White, 3.2.dp.toPx(), Offset(endX, y))
        }
    }
}

@Suppress("FunctionNaming", "MagicNumber")
@Composable
private fun AccountStatsRow(
    counts: Triple<Int, Int, Int>,
    expanded: Boolean,
    fit: Float,
    onSection: (Section) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(58.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AccountStat(
            counts.first, L10n.t("Live"), Icons.Filled.LiveTv,
            NovaColors.Magenta, expanded, 140, fit,
        ) { onSection(Section.LIVE) }
        StatDivider()
        AccountStat(
            counts.second, L10n.t("Movies"), Icons.Filled.Movie,
            NovaColors.Violet, expanded, 220, fit,
        ) { onSection(Section.VOD) }
        StatDivider()
        AccountStat(
            counts.third, L10n.t("Series"), Icons.Filled.Layers,
            NovaColors.Cyan, expanded, 300, fit,
        ) { onSection(Section.SERIES) }
    }
}

@Suppress("FunctionNaming", "MagicNumber")
@Composable
private fun RowScope.AccountStat(
    count: Int,
    label: String,
    icon: ImageVector,
    tint: Color,
    expanded: Boolean,
    delayMillis: Int,
    fit: Float,
    onClick: () -> Unit,
) {
    val shown by animateIntAsState(
        if (expanded) count else 0,
        tween(720, delayMillis = delayMillis, easing = FastOutSlowInEasing),
        label = "accountStatCount",
    )
    Column(
        Modifier.weight(1f).fillMaxHeight()
            .clip(RoundedCornerShape(14.dp))
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = label
            }
            .clickable { onClick() }
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth(0.86f).height(2.dp)
                .clip(RoundedCornerShape(50))
                .background(tint.copy(alpha = 0.85f))
        )
        Spacer(Modifier.height(7.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier.size(33.dp).clip(CircleShape)
                    .background(
                        Brush.linearGradient(listOf(tint, tint.copy(alpha = 0.55f)))
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(7.dp))
            Column {
                PanelText(
                    java.lang.String.format(java.util.Locale.US, "%,d", shown),
                    Color.White, (16f * fit).sp, FontWeight.ExtraBold,
                )
                PanelText(
                    label.uppercase(java.util.Locale.ROOT), tint,
                    (9.5f * fit).sp, FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp,
                )
            }
        }
    }
}

@Suppress("FunctionNaming", "MagicNumber")
@Composable
private fun StatDivider() {
    Box(
        Modifier.width(1.dp).height(36.dp)
            .background(Color.White.copy(alpha = 0.14f))
    )
}

@Suppress("FunctionNaming", "MagicNumber")
@Composable
private fun PanelText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    modifier: Modifier = Modifier,
    letterSpacing: TextUnit = 0.sp,
) {
    Text(
        text, color = color, fontSize = fontSize,
        lineHeight = fontSize * 1.12f, letterSpacing = letterSpacing,
        fontWeight = fontWeight, maxLines = 1, softWrap = false,
        overflow = TextOverflow.Ellipsis, modifier = modifier,
    )
}

@Suppress("MagicNumber")
private fun expiryDays(account: AccountInfo?): Int? =
    account?.takeIf { it.expDate > 0 }?.let {
        ((it.expDate * 1000L - System.currentTimeMillis()) / 86_400_000L).toInt()
    }

@Suppress("MagicNumber")
private fun expiryFraction(account: AccountInfo?, days: Int?): Float = when {
    account == null || account.expDate <= 0 || days == null -> 1f
    days <= 0 -> 0f
    else -> (days / 30f).coerceIn(0.04f, 1f)
}

private fun expiryDaysText(days: Int?): String = when {
    days == null -> L10n.t("Unlimited")
    days < 0 -> L10n.t("Expired")
    days == 0 -> L10n.t("Expires today")
    days == 1 -> L10n.t("1 day left")
    else -> L10n.t("$days days left")
}

/** Smooth curved sand clock: no sharp X-shaped glass edges. */
@Suppress("FunctionNaming", "MagicNumber")
@Composable
private fun SandClockIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cap = h * 0.13f
        drawRoundRect(
            tint, Offset(w * 0.08f, 0f), Size(w * 0.84f, cap),
            CornerRadius(cap / 2f, cap / 2f),
        )
        drawRoundRect(
            tint, Offset(w * 0.08f, h - cap), Size(w * 0.84f, cap),
            CornerRadius(cap / 2f, cap / 2f),
        )
        val glass = Path().apply {
            moveTo(w * 0.20f, cap)
            cubicTo(w * 0.20f, h * 0.36f, w * 0.42f, h * 0.40f, w * 0.50f, h * 0.50f)
            cubicTo(w * 0.42f, h * 0.60f, w * 0.20f, h * 0.64f, w * 0.20f, h - cap)
            moveTo(w * 0.80f, cap)
            cubicTo(w * 0.80f, h * 0.36f, w * 0.58f, h * 0.40f, w * 0.50f, h * 0.50f)
            cubicTo(w * 0.58f, h * 0.60f, w * 0.80f, h * 0.64f, w * 0.80f, h - cap)
        }
        drawPath(
            glass, Color.White.copy(alpha = 0.94f),
            style = Stroke(w * 0.10f, cap = StrokeCap.Round),
        )
        val topSand = Path().apply {
            moveTo(w * 0.30f, h * 0.24f)
            quadraticBezierTo(w * 0.50f, h * 0.34f, w * 0.70f, h * 0.24f)
            quadraticBezierTo(w * 0.58f, h * 0.42f, w * 0.50f, h * 0.49f)
            quadraticBezierTo(w * 0.42f, h * 0.42f, w * 0.30f, h * 0.24f)
            close()
        }
        drawPath(topSand, tint.copy(alpha = 0.92f))
        drawLine(
            tint, Offset(w * 0.50f, h * 0.52f), Offset(w * 0.50f, h * 0.70f),
            w * 0.08f, StrokeCap.Round,
        )
        val bottomSand = Path().apply {
            moveTo(w * 0.29f, h * 0.84f)
            quadraticBezierTo(w * 0.50f, h * 0.66f, w * 0.71f, h * 0.84f)
            quadraticBezierTo(w * 0.50f, h * 0.89f, w * 0.29f, h * 0.84f)
            close()
        }
        drawPath(bottomSand, tint.copy(alpha = 0.92f))
    }
}
