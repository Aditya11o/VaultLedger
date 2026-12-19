package com.example.ui.chat

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.chat.ChatDeliveryState
import com.example.chat.ChatMessage
import com.example.chat.ChatMessageType
import com.example.chat.ConversationParticipantState
import com.example.chat.DecryptedChatPayload
import com.example.chat.FirebaseChatMediaStore
import com.example.chat.QuickReactionEmojis
import com.example.ui.theme.VaultTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatMessageBubble(
    message: ChatMessage,
    viewerUid: String,
    friendName: String,
    peerParticipantState: ConversationParticipantState?,
    onReply: (ChatMessage) -> Unit,
    onEdit: (ChatMessage) -> Unit,
    onDelete: (ChatMessage) -> Unit,
    onTogglePin: (ChatMessage) -> Unit,
    onToggleReaction: (ChatMessage, String) -> Unit = { _, _ -> },
    onOpenImageViewer: ((ChatMessage) -> Unit)? = null,
    onLoadImageBytes: (suspend (DecryptedChatPayload) -> Result<ByteArray>)? = null,
    modifier: Modifier = Modifier
) {
    val isMine = message.isMine(viewerUid)
    val vaultColors = VaultTheme.colors
    val clipboard = LocalClipboardManager.current
    var showMenu by remember { mutableStateOf(false) }

    val bubbleShape = if (isMine) {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 6.dp)
    } else {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 6.dp, bottomEnd = 18.dp)
    }
    val containerColor = if (isMine) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        vaultColors.surfaceElevated
    }
    val borderColor = if (isMine) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    } else {
        vaultColors.borderSubtle
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
    ) {
        Box {
            Surface(
                shape = bubbleShape,
                color = containerColor,
                border = BorderStroke(1.dp, borderColor),
                modifier = Modifier
                    .widthIn(min = 84.dp, max = 304.dp)
                    .combinedClickable(
                        onClick = { if (!message.isDeleted) showMenu = true },
                        onLongClick = { if (!message.isDeleted) showMenu = true }
                    )
                    .testTag("chat_bubble_${message.messageId}")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val payload = message.decryptedPayload

                    if (message.isPinned && !message.isDeleted) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PushPin,
                                contentDescription = "Pinned message",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "Pinned",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (!message.isDeleted && payload != null && payload.replyToMessageId.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Text(
                                    text = if (payload.replyToSenderUid == viewerUid) "You" else friendName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = payload.replyPreviewSnippet.ifBlank { "Replied message" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    when {
                        message.isDeleted -> {
                            Text(
                                text = "This message was deleted",
                                style = MaterialTheme.typography.bodyMedium,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        message.decryptionError || payload == null -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = "Protected message",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Message locked · waiting for key sync",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontStyle = FontStyle.Italic,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        message.messageType == ChatMessageType.IMAGE && payload.hasAnyImage -> {
                            val inlineBytes = remember(payload.imageJpegB64) {
                                if (payload.imageJpegB64.isNotBlank()) {
                                    runCatching { Base64.decode(payload.imageJpegB64, Base64.DEFAULT) }.getOrNull()
                                } else null
                            }
                            var remoteBytes by remember(payload.imageStoragePath) {
                                mutableStateOf(FirebaseChatMediaStore.resolveCached(payload.imageStoragePath))
                            }
                            var isLoadingPreview by remember(payload.imageStoragePath) {
                                mutableStateOf(payload.hasRemoteEncryptedImage && inlineBytes == null && remoteBytes == null)
                            }
                            LaunchedEffect(payload.imageStoragePath) {
                                if (payload.hasRemoteEncryptedImage && inlineBytes == null && remoteBytes == null && onLoadImageBytes != null) {
                                    isLoadingPreview = true
                                    val fetched = withContext(Dispatchers.IO) { onLoadImageBytes(payload) }
                                    remoteBytes = fetched.getOrNull()
                                    isLoadingPreview = false
                                }
                            }
                            val previewBytes = remoteBytes ?: inlineBytes
                            val decodedBitmap = remember(previewBytes) {
                                previewBytes?.let { bytes ->
                                    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
                                }
                            }
                            if (decodedBitmap != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onOpenImageViewer?.invoke(message) }
                                        .testTag("chat_image_${message.messageId}")
                                ) {
                                    Image(
                                        bitmap = decodedBitmap,
                                        contentDescription = payload.imageCaption.ifBlank { "Receipt photo" },
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 120.dp, max = 220.dp)
                                    )
                                    if (payload.hasRemoteEncryptedImage) {
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = Color.Black.copy(alpha = 0.62f),
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(8.dp)
                                        ) {
                                            Text(
                                                text = "HD",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            } else if (isLoadingPreview) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 140.dp)
                                        .clickable { onOpenImageViewer?.invoke(message) }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = "Photo unavailable",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.clickable { onOpenImageViewer?.invoke(message) }
                                )
                            }
                            if (payload.imageCaption.isNotBlank()) {
                                Text(
                                    text = payload.imageCaption,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        else -> {
                            Text(
                                text = payload.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Footer: Edited tag + Timestamp + Delivery indicator
                    Row(
                        modifier = Modifier.align(Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (message.isEdited && !message.isDeleted) {
                            Text(
                                text = "edited",
                                style = MaterialTheme.typography.labelSmall,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = formatMessageTime(message.createdAtMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (isMine) {
                            DeliveryIndicatorIcon(
                                state = message.deliveryState(viewerUid, peerParticipantState)
                            )
                        }
                    }
                    // Reaction pills strip
                    if (message.reactions.isNotEmpty() && !message.isDeleted) {
                        val grouped = message.reactions.values.groupingBy { it }.eachCount()
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            grouped.forEach { (emoji, count) ->
                                val isMineReaction = message.reactions[viewerUid] == emoji
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (isMineReaction) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                    else MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isMineReaction) MaterialTheme.colorScheme.primary else vaultColors.borderSubtle
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable { onToggleReaction(message, emoji) }
                                ) {
                                    Text(
                                        text = if (count > 1) "$emoji $count" else emoji,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                // Quick emoji reaction picker row with 48dp accessible touch targets
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QuickReactionEmojis.forEach { emoji ->
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    showMenu = false
                                    onToggleReaction(message, emoji)
                                }
                                .testTag("react_${message.messageId}_$emoji")
                        ) {
                            Text(
                                text = emoji,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
                HorizontalDivider(color = vaultColors.borderSubtle)
                DropdownMenuItem(
                    text = { Text("Reply") },
                    leadingIcon = { Icon(Icons.Filled.Reply, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onReply(message)
                    }
                )
                val copyableText = message.decryptedPayload?.text.orEmpty()
                if (copyableText.isNotBlank()) {
                    DropdownMenuItem(
                        text = { Text("Copy") },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            clipboard.setText(AnnotatedString(copyableText))
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text(if (message.isPinned) "Unpin" else "Pin message") },
                    leadingIcon = { Icon(Icons.Filled.PushPin, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onTogglePin(message)
                    }
                )
                if (isMine && message.messageType == ChatMessageType.TEXT) {
                    DropdownMenuItem(
                        text = { Text("Edit") },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onEdit(message)
                        }
                    )
                }
                if (isMine) {
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            showMenu = false
                            onDelete(message)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun DeliveryIndicatorIcon(state: ChatDeliveryState) {
    when (state) {
        ChatDeliveryState.SENDING -> Icon(
            imageVector = Icons.Filled.Schedule,
            contentDescription = "Sending",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(13.dp)
        )
        ChatDeliveryState.SENT -> Icon(
            imageVector = Icons.Filled.Done,
            contentDescription = "Sent",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp)
        )
        ChatDeliveryState.DELIVERED -> Icon(
            imageVector = Icons.Filled.DoneAll,
            contentDescription = "Delivered",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp)
        )
        ChatDeliveryState.READ -> Icon(
            imageVector = Icons.Filled.DoneAll,
            contentDescription = "Read",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
fun ChatDateDivider(timestampMs: Long) {
    val vaultColors = VaultTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = vaultColors.surfaceElevated,
            border = BorderStroke(1.dp, vaultColors.borderSubtle)
        ) {
            Text(
                text = formatDateBucket(timestampMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
fun UnreadMessagesDivider(unreadCount: Int) {
    val label = if (unreadCount == 1) "1 unread message" else "$unreadCount unread messages"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .testTag("chat_unread_divider"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        )
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        )
    }
}

@Composable
fun TypingIndicatorBubble(friendName: String) {
    val vaultColors = VaultTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = vaultColors.surfaceElevated,
            border = BorderStroke(1.dp, vaultColors.borderSubtle)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$friendName is typing",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "•••",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

fun formatMessageTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
    return fmt.format(Date(timestampMs))
}

fun dayBucketKey(timestampMs: Long): Long {
    val cal = Calendar.getInstance().apply {
        timeInMillis = timestampMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return cal.timeInMillis
}

fun formatDateBucket(timestampMs: Long): String {
    val today = dayBucketKey(System.currentTimeMillis())
    val target = dayBucketKey(timestampMs)
    val dayMs = 86_400_000L
    return when {
        target == today -> "Today"
        target == today - dayMs -> "Yesterday"
        else -> SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(timestampMs))
    }
}
