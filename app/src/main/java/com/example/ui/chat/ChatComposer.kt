package com.example.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chat.ChatMessage
import com.example.ui.components.vaultTextFieldColors
import com.example.ui.theme.VaultTheme

private data class EmojiCategory(val label: String, val emojis: List<String>)

private val ChatEmojiCategories = listOf(
    EmojiCategory(
        label = "Smileys",
        emojis = listOf(
            "😀", "😄", "😁", "😊", "😉", "😍", "🥳", "😎",
            "🤔", "😅", "😂", "🥲", "😮", "😢", "🙏", "🤝"
        )
    ),
    EmojiCategory(
        label = "Money",
        emojis = listOf(
            "💰", "💵", "💳", "🧾", "🏦", "📈", "📉", "🪙",
            "💸", "🤑", "🛍️", "🛒", "⛽", "🏠", "✈️", "🎯"
        )
    ),
    EmojiCategory(
        label = "Reactions",
        emojis = listOf(
            "👍", "👎", "❤️", "🔥", "🎉", "👏", "💯", "✅",
            "⏳", "⚡", "🙌", "👌", "🤞", "✨", "⭐", "💬"
        )
    ),
    EmojiCategory(
        label = "Food & Fun",
        emojis = listOf(
            "🍕", "🍔", "☕", "🍜", "🍣", "🌮", "🍰", "🍿",
            "🎬", "🎮", "🚗", "🚕", "🏨", "🎁", "🎂", "🍻"
        )
    )
)

@Composable
fun ChatComposer(
    text: String,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    replyingTo: ChatMessage?,
    editingMessage: ChatMessage?,
    viewerUid: String,
    friendName: String,
    isSending: Boolean,
    isEncryptionReady: Boolean,
    onCancelReplyOrEdit: () -> Unit,
    onOpenSendUpi: () -> Unit,
    onOpenPaymentRequest: () -> Unit,
    onOpenSplitBill: () -> Unit,
    onAttachPhoto: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    val keyboardController = LocalSoftwareKeyboardController.current
    var showEmojiPicker by remember { mutableStateOf(false) }
    var selectedEmojiCategoryIndex by remember { mutableIntStateOf(0) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = vaultColors.borderSubtle)

            // Active Reply or Edit banner
            val activeBannerMessage = editingMessage ?: replyingTo
            if (activeBannerMessage != null) {
                val isEditing = editingMessage != null
                Surface(
                    color = vaultColors.surfaceElevated,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (isEditing) Icons.Filled.Edit else Icons.Filled.Reply,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isEditing) "Editing message"
                                else "Replying to ${if (activeBannerMessage.isMine(viewerUid)) "yourself" else friendName}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = activeBannerMessage.decryptedPayload
                                    ?.toPreviewSnippet(activeBannerMessage.messageType)
                                    .orEmpty()
                                    .ifBlank { "Message" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onCancelReplyOrEdit,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("chat_cancel_reply_edit")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Cancel",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Quick integrated fintech action chips
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    AssistChip(
                        onClick = onOpenSendUpi,
                        enabled = isEncryptionReady,
                        label = { Text("Pay UPI", style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Send,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("chat_quick_pay_upi")
                    )
                }
                item {
                    AssistChip(
                        onClick = onOpenPaymentRequest,
                        enabled = isEncryptionReady,
                        label = { Text("Request", style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Payments,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        border = BorderStroke(1.dp, vaultColors.borderSubtle),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("chat_quick_request_payment")
                    )
                }
                item {
                    AssistChip(
                        onClick = onOpenSplitBill,
                        enabled = isEncryptionReady,
                        label = { Text("Split Bill", style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.ReceiptLong,
                                contentDescription = null,
                                tint = vaultColors.info,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        border = BorderStroke(1.dp, vaultColors.borderSubtle),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("chat_quick_split_bill")
                    )
                }
                if (onAttachPhoto != null) {
                    item {
                        AssistChip(
                            onClick = onAttachPhoto,
                            enabled = isEncryptionReady && !isSending,
                            label = { Text("Photo / Receipt", style = MaterialTheme.typography.labelMedium) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.PhotoLibrary,
                                    contentDescription = "Attach photo or receipt",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            border = BorderStroke(1.dp, vaultColors.borderSubtle),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("chat_quick_attach_photo")
                        )
                    }
                }
            }

            // Emoji toggle + Text input + Send button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = {
                        if (showEmojiPicker) {
                            showEmojiPicker = false
                        } else {
                            keyboardController?.hide()
                            showEmojiPicker = true
                        }
                    },
                    enabled = isEncryptionReady,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("chat_emoji_picker_toggle")
                ) {
                    Icon(
                        imageVector = if (showEmojiPicker) Icons.Filled.Keyboard else Icons.Outlined.EmojiEmotions,
                        contentDescription = if (showEmojiPicker) "Switch to keyboard" else "Open emoji picker",
                        tint = if (showEmojiPicker) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }

                OutlinedTextField(
                    value = text,
                    onValueChange = onTextChange,
                    placeholder = {
                        Text(
                            text = if (!isEncryptionReady) "Setting up private chat..."
                            else if (editingMessage != null) "Edit message..."
                            else "Message...",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    enabled = isEncryptionReady,
                    maxLines = 4,
                    shape = RoundedCornerShape(22.dp),
                    colors = vaultTextFieldColors(),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { focusState ->
                            if (focusState.isFocused && showEmojiPicker) {
                                showEmojiPicker = false
                            }
                        }
                        .testTag("chat_message_input")
                )

                val canSend = isEncryptionReady && text.isNotBlank() && !isSending
                Surface(
                    onClick = {
                        showEmojiPicker = false
                        onSend()
                    },
                    enabled = canSend,
                    shape = CircleShape,
                    color = if (canSend) MaterialTheme.colorScheme.primary else vaultColors.surfaceElevated,
                    contentColor = if (canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("chat_send_button")
                ) {
                    Icon(
                        imageVector = if (editingMessage != null) Icons.Filled.Check else Icons.AutoMirrored.Filled.Send,
                        contentDescription = if (editingMessage != null) "Save edit" else "Send message",
                        modifier = Modifier
                            .padding(12.dp)
                            .size(22.dp)
                    )
                }
            }

            // In-app Emoji Picker Drawer
            AnimatedVisibility(
                visible = showEmojiPicker && isEncryptionReady,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(vaultColors.surfaceElevated)
                        .testTag("chat_emoji_picker_panel")
                ) {
                    HorizontalDivider(color = vaultColors.borderSubtle)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        LazyRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(ChatEmojiCategories.indices.toList()) { idx ->
                                val selected = idx == selectedEmojiCategoryIndex
                                Surface(
                                    onClick = { selectedEmojiCategoryIndex = idx },
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    } else {
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 12.dp)
                                    ) {
                                        Text(
                                            text = ChatEmojiCategories[idx].label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        IconButton(
                            onClick = {
                                if (text.isNotEmpty()) {
                                    val codePointCount = text.codePointCount(0, text.length)
                                    if (codePointCount > 0) {
                                        val endOffset = text.offsetByCodePoints(0, codePointCount - 1)
                                        onTextChange(text.substring(0, endOffset))
                                    }
                                }
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("chat_emoji_backspace")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Backspace,
                                contentDescription = "Delete last character",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    val activeEmojis = ChatEmojiCategories
                        .getOrElse(selectedEmojiCategoryIndex) { ChatEmojiCategories.first() }
                        .emojis
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 48.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 128.dp, max = 180.dp)
                    ) {
                        items(activeEmojis) { emoji ->
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onTextChange(text + emoji) }
                                    .testTag("chat_emoji_$emoji")
                            ) {
                                Text(text = emoji, fontSize = 22.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

