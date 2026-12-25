package com.neo.novastream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neo.novastream.data.AccountInfo

// Split from HomeAccountPanel.kt for detekt TooManyFunctions.

@Suppress("FunctionNaming", "MagicNumber")
@Composable
internal fun StatDivider() {
    Box(
        Modifier.width(1.dp).height(36.dp)
            .background(Color.White.copy(alpha = 0.14f))
    )
}

@Suppress("FunctionNaming", "MagicNumber")
@Composable
internal fun PanelText(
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

/** Approved pink -> violet -> cyan gradient for the panel info. */
@Suppress("FunctionNaming", "MagicNumber")
@Composable
internal fun GradientPanelText(
    text: String,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    modifier: Modifier = Modifier,
    letterSpacing: TextUnit = 0.sp,
) {
    Text(
        text,
        style = TextStyle(
            brush = Brush.horizontalGradient(
                listOf(
                    Color(0xFFFF7EB6),
                    Color(0xFFC4B5FD),
                    Color(0xFF67E8F9),
                )
            ),
            fontSize = fontSize,
            lineHeight = fontSize * 1.12f,
            letterSpacing = letterSpacing,
            fontWeight = fontWeight,
        ),
        maxLines = 1, softWrap = false,
        overflow = TextOverflow.Ellipsis, modifier = modifier,
    )
}

@Suppress("MagicNumber")
internal fun expiryDays(account: AccountInfo?): Int? =
    account?.takeIf { it.expDate > 0 }?.let {
        ((it.expDate * 1000L - System.currentTimeMillis()) / 86_400_000L).toInt()
    }

@Suppress("MagicNumber")
internal fun expiryFraction(account: AccountInfo?, days: Int?): Float = when {
    account == null || account.expDate <= 0 || days == null -> 1f
    days <= 0 -> 0f
    else -> (days / 30f).coerceIn(0.04f, 1f)
}

internal fun expiryDaysText(days: Int?): String = when {
    days == null -> L10n.t("Unlimited")
    days < 0 -> L10n.t("Expired")
    days == 0 -> L10n.t("Expires today")
    days == 1 -> L10n.t("1 day left")
    else -> L10n.t("$days days left")
}

