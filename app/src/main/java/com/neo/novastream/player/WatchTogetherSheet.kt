package com.neo.novastream.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.WatchTogetherSession
import com.neo.novastream.ui.NovaColors
import com.neo.novastream.ui.pressBounce

/**
 * Watch Together sheet (v1.2.65) — approved preview design:
 * taller scrollable sheet, gradient orb/buttons/chips/cards,
 * tap-to-copy room code, member cards, chat bubbles, circular
 * reactions, centered text, bouncy press only (no other animation).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchTogetherSheet(
    onDismiss: () -> Unit,
    onRoomCreated: (String) -> Unit,
) {
    val session by WatchTogetherSession.state.collectAsState()
    var joinCode by remember { mutableStateOf("") }
    var chatText by remember { mutableStateOf("") }
    var copied by remember(session.code) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val active = WatchTogetherSession.active

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(
            topStart = 28.dp, topEnd = 28.dp,
        ),
        containerColor = NovaColors.InkRaised,
        contentColor = NovaColors.TextPrimary,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 4.dp)
                    .size(width = 52.dp, height = 5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(NovaColors.accentGradient),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Gradient orb header
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(NovaColors.accentGradientDiagonal),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Groups,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(34.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "Watch Together",
                fontSize = 32.sp,
                fontWeight = FontWeight.ExtraBold,
                color = NovaColors.TextPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (!active) {
                    "Everyone streams from their own account. The room " +
                        "only syncs play, pause and seek — no speed correction."
                } else if (session.isHost) {
                    "You're the host — your play, pause and seek control " +
                        "everyone in the room."
                } else {
                    "You're a guest — following the host's play, pause " +
                        "and seek."
                },
                fontSize = 15.sp,
                lineHeight = 22.sp,
                color = NovaColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))

            if (!active) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "Scheduled start",
                        "Pause on buffer",
                        "Hard seek > 0.5s",
                    ).forEach { label ->
                        WtChip(label, Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(20.dp))
                WtGradientButton("Create room as host") {
                    val code = WatchTogether.newRoomCode()
                    WatchTogetherSession.start(
                        code = code, isHost = true, memberName = "Host",
                    )
                    onRoomCreated(code)
                }
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HorizontalDivider(
                        modifier = Modifier.weight(1f),
                        color = NovaColors.TextTertiary.copy(alpha = 0.35f),
                    )
                    Text(
                        "or join",
                        modifier = Modifier.padding(horizontal = 16.dp),
                        fontSize = 14.sp,
                        color = NovaColors.TextTertiary,
                        textAlign = TextAlign.Center,
                    )
                    HorizontalDivider(
                        modifier = Modifier.weight(1f),
                        color = NovaColors.TextTertiary.copy(alpha = 0.35f),
                    )
                }
                Spacer(Modifier.height(18.dp))
                OutlinedTextField(
                    value = joinCode,
                    onValueChange = { joinCode = it.uppercase() },
                    placeholder = {
                        Text(
                            "Enter room code",
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                            color = NovaColors.TextTertiary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    singleLine = true,
                    textStyle = TextStyle(
                        textAlign = TextAlign.Center,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp,
                        color = NovaColors.TextPrimary,
                    ),
                    shape = RoundedCornerShape(18.dp),
                    colors = wtFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp),
                )
                if (joinCode.isNotBlank() &&
                    !WatchTogether.isJoinableRoomCode(joinCode)
                ) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Enter the full room code from the host.",
                        fontSize = 13.sp,
                        color = Color(0xFFF87171),
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(14.dp))
                val joinEnabled =
                    WatchTogether.isJoinableRoomCode(joinCode)
                WtDarkButton("Join room", enabled = joinEnabled) {
                    WatchTogetherSession.start(
                        code = joinCode.trim(),
                        isHost = false,
                        memberName = "Guest",
                    )
                }
                Spacer(Modifier.height(18.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(NovaColors.InkCard)
                        .border(
                            1.dp,
                            NovaColors.Violet.copy(alpha = 0.35f),
                            RoundedCornerShape(18.dp),
                        )
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Joining here uses the title you already opened. " +
                            "To auto-find it in your catalog, join from " +
                            "Home, then Watch Together.",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = NovaColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                // Status pill
                val statusText = when {
                    session.connected -> "Connected • Room live"
                    session.status.isNotBlank() -> session.status
                    else -> "Connecting…"
                }
                val statusColor = when {
                    session.connected -> Color(0xFF34D399)
                    session.status.startsWith("Reconnecting") ->
                        Color(0xFFFBBF24)
                    else -> NovaColors.Cyan
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(statusColor.copy(alpha = 0.14f))
                        .border(
                            1.dp, statusColor.copy(alpha = 0.7f),
                            RoundedCornerShape(50),
                        )
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(statusColor),
                    )
                    Spacer(Modifier.width(9.dp))
                    Text(
                        statusText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(18.dp))

                // Room code card, tap to copy
                val codeInteraction = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressBounce(codeInteraction, 0.98f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(NovaColors.InkCard)
                        .border(
                            1.5.dp, NovaColors.accentGradient,
                            RoundedCornerShape(22.dp),
                        )
                        .clickable(
                            interactionSource = codeInteraction,
                            indication = null,
                        ) {
                            clipboard.setText(AnnotatedString(session.code))
                            copied = true
                        }
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "ROOM CODE",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 4.sp,
                        color = NovaColors.TextTertiary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        session.code,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 2.sp,
                        color = NovaColors.TextPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(NovaColors.InkCardSoft)
                            .border(
                                1.dp,
                                NovaColors.Violet.copy(alpha = 0.45f),
                                RoundedCornerShape(50),
                            )
                            .padding(horizontal = 16.dp, vertical = 7.dp),
                    ) {
                        Text(
                            if (copied) "Copied ✓" else
                                "Tap to copy • Share with friends",
                            fontSize = 13.sp,
                            color = NovaColors.TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                session.hostIdentity?.let { identity ->
                    Spacer(Modifier.height(12.dp))
                    Text(
                        identity.title,
                        fontSize = 14.sp,
                        color = NovaColors.TextTertiary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                }
                if (session.roomPausedForBuffering) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Paused — a member is buffering…",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFBBF24),
                        textAlign = TextAlign.Center,
                    )
                }

                Spacer(Modifier.height(22.dp))
                Text(
                    "Members",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = NovaColors.TextPrimary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                val memberNames = session.members.entries.map { (id, name) ->
                    when {
                        id == WatchTogetherSession.memberId && session.isHost ->
                            "Host (You)"
                        id == WatchTogetherSession.memberId -> "$name (You)"
                        else -> name
                    }
                }.ifEmpty { listOf(if (session.isHost) "Host (You)" else "Guest (You)") }
                memberNames.chunked(2).forEach { rowNames ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowNames.forEach { name ->
                            WtMemberCard(name, Modifier.weight(1f))
                        }
                        if (rowNames.size == 1) Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(12.dp))
                }

                // Chat card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(NovaColors.InkCard)
                        .border(
                            1.dp,
                            NovaColors.Violet.copy(alpha = 0.30f),
                            RoundedCornerShape(22.dp),
                        )
                        .padding(18.dp),
                ) {
                    Text(
                        "Chat & reactions",
                        modifier = Modifier.fillMaxWidth(),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = NovaColors.TextPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                    val lines = session.chat.takeLast(12)
                    if (lines.isEmpty()) {
                        Text(
                            "No messages yet — say hi",
                            modifier = Modifier.fillMaxWidth(),
                            fontSize = 14.sp,
                            color = NovaColors.TextTertiary,
                            textAlign = TextAlign.Center,
                        )
                    } else {
                        lines.forEach { line ->
                            val mine = line.startsWith("You:")
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (mine) {
                                    Arrangement.End
                                } else Arrangement.Start,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .then(
                                            if (mine) Modifier.background(
                                                NovaColors.accentGradient,
                                            ) else Modifier.background(
                                                NovaColors.InkCardSoft,
                                            ),
                                        )
                                        .padding(
                                            horizontal = 16.dp,
                                            vertical = 10.dp,
                                        ),
                                ) {
                                    Text(
                                        line,
                                        fontSize = 15.sp,
                                        color = if (mine) Color.White else
                                            NovaColors.TextPrimary,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))

                // Message + send
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = chatText,
                        onValueChange = { chatText = it },
                        placeholder = {
                            Text(
                                "Message…",
                                color = NovaColors.TextTertiary,
                                fontSize = 16.sp,
                            )
                        },
                        singleLine = true,
                        textStyle = TextStyle(
                            fontSize = 16.sp,
                            color = NovaColors.TextPrimary,
                        ),
                        shape = RoundedCornerShape(18.dp),
                        colors = wtFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp),
                    )
                    val sendInteraction =
                        remember { MutableInteractionSource() }
                    val sendEnabled = chatText.isNotBlank()
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .pressBounce(sendInteraction, 0.92f)
                            .alpha(if (sendEnabled) 1f else 0.45f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(NovaColors.accentGradientDiagonal)
                            .clickable(
                                interactionSource = sendInteraction,
                                indication = null,
                                enabled = sendEnabled,
                            ) {
                                val text = chatText.trim()
                                WatchTogetherSession.send(
                                    WatchTogether.Message(
                                        kind = "chat",
                                        memberId = WatchTogetherSession.memberId,
                                        memberName = if (session.isHost) {
                                            "Host"
                                        } else "Guest",
                                        isHost = session.isHost,
                                        text = text,
                                        sentAtHostMs =
                                            System.currentTimeMillis(),
                                    ),
                                )
                                WatchTogetherSession.noteLocalChat(text)
                                chatText = ""
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))

                // Circular reactions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    listOf("😂", "🔥", "😱", "❤️", "👏").forEach { emoji ->
                        val interaction =
                            remember(emoji) { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .pressBounce(interaction, 0.88f)
                                .clip(CircleShape)
                                .background(NovaColors.InkCard)
                                .border(
                                    1.dp,
                                    NovaColors.Violet.copy(alpha = 0.45f),
                                    CircleShape,
                                )
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null,
                                ) {
                                    WatchTogetherSession.send(
                                        WatchTogether.Message(
                                            kind = "reaction",
                                            memberId =
                                                WatchTogetherSession.memberId,
                                            memberName = if (session.isHost) {
                                                "Host"
                                            } else "Guest",
                                            isHost = session.isHost,
                                            text = emoji,
                                            sentAtHostMs =
                                                System.currentTimeMillis(),
                                        ),
                                    )
                                    WatchTogetherSession.noteLocalChat(emoji)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                emoji,
                                fontSize = 24.sp,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))

                // Leave room
                val leaveInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .pressBounce(leaveInteraction, 0.97f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(NovaColors.InkCard)
                        .border(
                            1.dp,
                            NovaColors.LiveRed.copy(alpha = 0.65f),
                            RoundedCornerShape(18.dp),
                        )
                        .clickable(
                            interactionSource = leaveInteraction,
                            indication = null,
                        ) { WatchTogetherSession.stop() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Leave room",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFB7185),
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            val closeInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .pressBounce(closeInteraction, 0.94f)
                    .clip(RoundedCornerShape(50))
                    .clickable(
                        interactionSource = closeInteraction,
                        indication = null,
                    ) { onDismiss() }
                    .padding(horizontal = 28.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Close",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF818CF8),
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun wtFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = NovaColors.Violet.copy(alpha = 0.8f),
    unfocusedBorderColor = NovaColors.Violet.copy(alpha = 0.45f),
    focusedContainerColor = NovaColors.InkCard,
    unfocusedContainerColor = NovaColors.InkCard,
    cursorColor = NovaColors.Cyan,
    focusedTextColor = NovaColors.TextPrimary,
    unfocusedTextColor = NovaColors.TextPrimary,
)

@Composable
private fun WtChip(label: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(NovaColors.InkCard)
            .border(
                1.dp, NovaColors.Violet.copy(alpha = 0.45f),
                RoundedCornerShape(50),
            )
            .padding(horizontal = 8.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = NovaColors.TextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun WtGradientButton(label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .pressBounce(interaction, 0.97f)
            .clip(RoundedCornerShape(18.dp))
            .background(NovaColors.accentGradient)
            .clickable(interactionSource = interaction, indication = null) {
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun WtDarkButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .pressBounce(interaction, 0.97f)
            .alpha(if (enabled) 1f else 0.55f)
            .clip(RoundedCornerShape(18.dp))
            .background(NovaColors.InkCardSoft)
            .border(
                1.dp, NovaColors.Violet.copy(alpha = 0.45f),
                RoundedCornerShape(18.dp),
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
            ) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = if (enabled) NovaColors.TextPrimary else
                NovaColors.TextTertiary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun WtMemberCard(name: String, modifier: Modifier = Modifier) {
    val initial = name.firstOrNull { it.isLetterOrDigit() }
        ?.uppercase() ?: "?"
    val avatarBrush: Brush = if (name.startsWith("Host")) {
        Brush.linearGradient(listOf(NovaColors.Violet, NovaColors.Magenta))
    } else {
        Brush.linearGradient(listOf(NovaColors.Cyan, NovaColors.Violet))
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(NovaColors.InkCard)
            .border(
                1.dp, NovaColors.Violet.copy(alpha = 0.35f),
                RoundedCornerShape(18.dp),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(avatarBrush),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                initial,
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            name,
            modifier = Modifier.weight(1f),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = NovaColors.TextPrimary,
            textAlign = TextAlign.Start,
            maxLines = 1,
        )
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(Color(0xFF34D399)),
        )
    }
}
