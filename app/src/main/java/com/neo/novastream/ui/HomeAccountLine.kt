package com.neo.novastream.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neo.novastream.data.AccountInfo

/**
 * Approved 2026-12-25 compact account/counts line above Featured.
 * One slim dark-glass pill with no segment boxes: status, smooth
 * sand-clock expiry, then Live/Movies/Series counts. Type is sized
 * from the actual localized text and available width, so the whole
 * line fits on one row instead of clipping a fixed-weight segment.
 */
@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
internal fun HomeAccountLine(
    account: AccountInfo?,
    counts: Triple<Int, Int, Int>,
    onSection: (Section) -> Unit,
) {
    val shape = RoundedCornerShape(50)
    val active = account?.status?.contains("active", ignoreCase = true) == true
    val statusText = L10n.t(
        account?.status?.replaceFirstChar { it.uppercase() }
            ?.ifBlank { "Unknown" } ?: "Unknown"
    ) + if (account?.isTrial == true) " · trial" else ""
    val expiryDays = account?.takeIf { it.expDate > 0 }?.let {
        ((it.expDate * 1000L - System.currentTimeMillis()) / 86_400_000L).toInt()
    }
    val expiryText = when {
        expiryDays == null -> "∞"
        expiryDays < 0 -> L10n.t("Expired")
        else -> "${expiryDays}d"
    }
    val expiryDescription = if (account != null && account.expDate > 0) {
        L10n.t("Expires: ${formatEpochDate(account.expDate)}")
    } else {
        L10n.t("Unlimited")
    }
    val countTexts = listOf(counts.first, counts.second, counts.third).map {
        java.lang.String.format(java.util.Locale.US, "%,d", it)
    }
    val countLabels = listOf("Live", "Movies", "Series").map { L10n.t(it) }
    val fontScale = LocalDensity.current.fontScale

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        val textUnits = estimateAccountLineUnits(
            listOf(statusText, expiryText) +
                countTexts.zip(countLabels) { count, label -> "$count $label" }
        )
        // 81dp is the pill padding, status dot, sand clock, four
        // hairlines and the small breathing room inside each group.
        val fittedFont = ((maxWidth.value - 81f) / (textUnits * fontScale))
            .coerceIn(8.5f, 12.5f).sp
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .clip(shape)
                .background(NovaColors.InkCard.copy(alpha = 0.72f))
                .background(NovaColors.auroraButtonFill)
                .border(
                    1.2.dp,
                    Brush.horizontalGradient(
                        listOf(NovaColors.Magenta, NovaColors.Violet, NovaColors.Cyan)
                    ),
                    shape,
                )
                .padding(horizontal = 9.dp),
        ) {
            AccountStatusGroup(active, statusText, fittedFont)
            SegmentDivider()
            AccountExpiryGroup(expiryText, expiryDescription, expiryDays, fittedFont)
            SegmentDivider()
            CountSegment(
                countText = countTexts[0],
                label = countLabels[0],
                tint = NovaColors.Magenta,
                fontSize = fittedFont,
            ) { onSection(Section.LIVE) }
            SegmentDivider()
            CountSegment(
                countText = countTexts[1],
                label = countLabels[1],
                tint = NovaColors.Violet,
                fontSize = fittedFont,
            ) { onSection(Section.VOD) }
            SegmentDivider()
            CountSegment(
                countText = countTexts[2],
                label = countLabels[2],
                tint = NovaColors.Cyan,
                fontSize = fittedFont,
            ) { onSection(Section.SERIES) }
        }
    }
}

@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
private fun AccountStatusGroup(
    active: Boolean,
    statusText: String,
    fontSize: androidx.compose.ui.unit.TextUnit,
) {
    AccountInfoGroup(description = statusText) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (active) Color(0xFF34D399) else NovaColors.Gold),
        )
        Spacer(Modifier.width(5.dp))
        AccountLineText(
            text = statusText,
            color = Color.White,
            fontSize = fontSize,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
private fun AccountExpiryGroup(
    expiryText: String,
    expiryDescription: String,
    expiryDays: Int?,
    fontSize: androidx.compose.ui.unit.TextUnit,
) {
    val tint = if ((expiryDays ?: 0) < 0) Color(0xFFFF6B81) else Color(0xFFF5B544)
    AccountInfoGroup(description = expiryDescription) {
        SandClockIcon(tint = tint)
        Spacer(Modifier.width(4.dp))
        AccountLineText(
            text = expiryText,
            color = tint,
            fontSize = fontSize,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Suppress("MagicNumber")
private fun estimateAccountLineUnits(texts: List<String>): Float =
    texts.sumOf { text ->
        text.sumOf { char ->
            when {
                char.isDigit() -> 0.56
                char == ' ' -> 0.30
                char == ',' || char == '.' || char == '·' -> 0.28
                char.isUpperCase() -> 0.68
                char.code in 0x0600..0x06FF -> 0.58
                else -> 0.52
            }
        }
    }.toFloat().coerceAtLeast(1f)

@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
private fun AccountInfoGroup(
    description: String,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxHeight()
            .semantics(mergeDescendants = true) {
                contentDescription = description
            }
            .padding(horizontal = 3.dp),
        content = content,
    )
}

@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
private fun AccountLineText(
    text: String,
    color: Color,
    fontSize: androidx.compose.ui.unit.TextUnit,
    fontWeight: FontWeight,
) {
    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        lineHeight = fontSize,
        letterSpacing = 0.sp,
        fontWeight = fontWeight,
        maxLines = 1,
        softWrap = false,
    )
}

@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
private fun CountSegment(
    countText: String,
    label: String,
    tint: Color,
    fontSize: androidx.compose.ui.unit.TextUnit,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxHeight()
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = label
            }
            .clickable { onClick() }
            .padding(horizontal = 3.dp),
    ) {
        AccountLineText(
            text = countText,
            color = Color.White,
            fontSize = fontSize,
            fontWeight = FontWeight.ExtraBold,
        )
        Spacer(Modifier.width(4.dp))
        AccountLineText(
            text = label,
            color = tint,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
private fun SegmentDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(16.dp)
            .background(Color.White.copy(alpha = 0.18f)),
    )
}

/** Smooth curved sand clock: no sharp X-shaped glass edges. */
@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
private fun SandClockIcon(tint: Color) {
    Canvas(modifier = Modifier.size(width = 13.dp, height = 15.dp)) {
        val w = size.width
        val h = size.height
        val capHeight = h * 0.13f
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.08f, 0f),
            size = Size(w * 0.84f, capHeight),
            cornerRadius = CornerRadius(capHeight / 2f, capHeight / 2f),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.08f, h - capHeight),
            size = Size(w * 0.84f, capHeight),
            cornerRadius = CornerRadius(capHeight / 2f, capHeight / 2f),
        )
        val glass = Path().apply {
            moveTo(w * 0.20f, capHeight)
            cubicTo(
                w * 0.20f, h * 0.36f,
                w * 0.42f, h * 0.40f,
                w * 0.50f, h * 0.50f,
            )
            cubicTo(
                w * 0.42f, h * 0.60f,
                w * 0.20f, h * 0.64f,
                w * 0.20f, h - capHeight,
            )
            moveTo(w * 0.80f, capHeight)
            cubicTo(
                w * 0.80f, h * 0.36f,
                w * 0.58f, h * 0.40f,
                w * 0.50f, h * 0.50f,
            )
            cubicTo(
                w * 0.58f, h * 0.60f,
                w * 0.80f, h * 0.64f,
                w * 0.80f, h - capHeight,
            )
        }
        drawPath(
            path = glass,
            color = Color.White.copy(alpha = 0.94f),
            style = Stroke(width = w * 0.10f, cap = StrokeCap.Round),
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
            color = tint,
            start = Offset(w * 0.50f, h * 0.52f),
            end = Offset(w * 0.50f, h * 0.70f),
            strokeWidth = w * 0.08f,
            cap = StrokeCap.Round,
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


