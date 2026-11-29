package com.ljku.tripsplit.ui.feature.expense

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.design.AmountText
import com.ljku.tripsplit.ui.design.CapsuleShape
import com.ljku.tripsplit.ui.design.EmptyState
import com.ljku.tripsplit.ui.design.GlassDefaults
import com.ljku.tripsplit.ui.design.GlassDialog
import com.ljku.tripsplit.ui.design.GlassIconButton
import com.ljku.tripsplit.ui.design.GlassScaffold
import com.ljku.tripsplit.ui.design.GlassTopBar
import com.ljku.tripsplit.ui.design.ListGroup
import com.ljku.tripsplit.ui.design.ListRow
import com.ljku.tripsplit.ui.design.LocalBackdrop
import com.ljku.tripsplit.ui.design.Radius
import com.ljku.tripsplit.ui.design.SectionHeader
import com.ljku.tripsplit.ui.design.SkeletonBlock
import com.ljku.tripsplit.ui.design.SkeletonList
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.SurfaceCard
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.design.TsTextField
import com.ljku.tripsplit.ui.design.liquidGlass
import com.ljku.tripsplit.ui.design.rememberHaptics
import com.ljku.tripsplit.ui.feature.settle.RowIconButton
import kotlinx.coroutines.launch

@Composable
fun ExpenseDetailRoute(
    tripId: String,
    expenseId: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
) {
    val vm = appViewModel { container, handle -> ExpenseDetailViewModel(tripId, expenseId, container, handle) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val haptics = rememberHaptics()
    val currentOnBack by rememberUpdatedState(onBack)

    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var commentToDelete by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(vm, snackbar) {
        vm.events.collect { event ->
            when (event) {
                is DetailEvent.Message -> launch {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(event.text)
                }
                DetailEvent.Closed -> currentOnBack()
            }
        }
    }

    val ready = state as? ExpenseDetailUiState.Ready

    GlassScaffold(
        topBar = {
            GlassTopBar(
                title = "Expense",
                onBack = onBack,
                actions = {
                    if (ready != null && ready.canManage) {
                        GlassIconButton(
                            icon = Icons.Rounded.Edit,
                            contentDescription = "Edit expense",
                            onClick = onEdit,
                            enabled = !ready.deleting,
                        )
                        GlassIconButton(
                            icon = Icons.Rounded.Delete,
                            contentDescription = "Delete expense",
                            onClick = { confirmDelete = true },
                            enabled = !ready.deleting,
                            tint = Ts.colors.negative,
                        )
                    }
                },
            )
        },
        bottomBar = {
            if (ready != null && ready.canComment) {
                CommentComposer(
                    text = vm.commentDraft,
                    sending = ready.sending,
                    onTextChange = vm::updateCommentDraft,
                    onSend = vm::sendComment,
                )
            }
        },
        snackbarHostState = snackbar,
        overlay = {
            GlassDialog(
                visible = confirmDelete && ready != null,
                title = "Delete this expense?",
                message = ready?.let {
                    "${it.description} (${Money.format(it.total)}) will be removed for everyone and balances will update. You can undo this on the trip screen."
                }.orEmpty(),
                confirmText = "Delete",
                destructive = true,
                onConfirm = {
                    confirmDelete = false
                    haptics.warning()
                    vm.deleteExpense()
                },
                onDismiss = { confirmDelete = false },
            )
            GlassDialog(
                visible = commentToDelete != null,
                title = "Delete this comment?",
                message = "It will be removed for everyone in the trip.",
                confirmText = "Delete",
                destructive = true,
                onConfirm = {
                    commentToDelete?.let(vm::deleteComment)
                    commentToDelete = null
                },
                onDismiss = { commentToDelete = null },
            )
        },
    ) { padding ->
        val listPadding = PaddingValues(
            start = Spacing.lg,
            end = Spacing.lg,
            top = padding.calculateTopPadding() + Spacing.sm,
            bottom = padding.calculateBottomPadding() + Spacing.xl,
        )
        when (val s = state) {
            ExpenseDetailUiState.Loading -> DetailLoading(listPadding)
            ExpenseDetailUiState.Gone -> DetailGone(listPadding, onBack)
            is ExpenseDetailUiState.Ready -> DetailContent(
                state = s,
                contentPadding = listPadding,
                onDeleteComment = { id ->
                    haptics.tap()
                    commentToDelete = id
                },
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Loading / gone
// ---------------------------------------------------------------------------------------------

@Composable
private fun DetailLoading(contentPadding: PaddingValues) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        userScrollEnabled = false,
    ) {
        item(key = "header-skeleton", contentType = "skeleton") {
            SkeletonBlock(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                shape = RoundedCornerShape(Radius.xl),
            )
        }
        item(key = "list-skeleton", contentType = "skeleton") {
            SkeletonList(rows = 3, modifier = Modifier.padding(top = Spacing.xl))
        }
    }
}

@Composable
private fun DetailGone(contentPadding: PaddingValues, onBack: () -> Unit) {
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "gone", contentType = "empty") {
            EmptyState(
                icon = Icons.Rounded.DeleteOutline,
                title = "This expense was deleted",
                message = "Someone removed it from the trip, so it no longer counts in anyone's balance.",
                actionText = "Go back",
                onAction = onBack,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Content
// ---------------------------------------------------------------------------------------------

@Composable
private fun DetailContent(
    state: ExpenseDetailUiState.Ready,
    contentPadding: PaddingValues,
    onDeleteComment: (String) -> Unit,
) {
    val colors = Ts.colors
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        item(key = "header", contentType = "header") {
            HeaderCard(state)
        }
        item(key = "paid-by", contentType = "group") {
            ShareGroup(header = "Paid by", lines = state.paidBy, modifier = Modifier.padding(top = Spacing.xl))
        }
        item(key = "split", contentType = "group") {
            ShareGroup(
                header = state.splitLabel,
                lines = state.split,
                footer = if (state.personalName != null) {
                    "Personal expenses are only for keeping track. They don't change anyone's balance."
                } else {
                    null
                },
                modifier = Modifier.padding(top = Spacing.xl),
            )
        }
        if (state.items.isNotEmpty()) {
            item(key = "items", contentType = "group") {
                ItemsGroup(items = state.items, extra = state.extra, modifier = Modifier.padding(top = Spacing.xl))
            }
        }
        state.notes?.let { notes ->
            item(key = "notes", contentType = "notes") {
                SurfaceCard(modifier = Modifier.fillMaxWidth().padding(top = Spacing.xl)) {
                    Text(
                        text = "Notes",
                        style = Ts.type.footnote,
                        color = colors.textSecondary,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = notes,
                        style = Ts.type.body,
                        color = colors.textPrimary,
                        modifier = Modifier.padding(top = Spacing.xs),
                    )
                }
            }
        }
        state.meta?.let { meta ->
            item(key = "meta", contentType = "meta") {
                Text(
                    text = meta,
                    style = Ts.type.footnote,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.lg),
                )
            }
        }

        item(key = "comments-header", contentType = "section") {
            SectionHeader(
                title = if (state.comments.isEmpty()) "Comments" else "Comments (${state.comments.size})",
                modifier = Modifier.padding(top = Spacing.xl, bottom = Spacing.sm),
            )
        }
        if (state.comments.isEmpty()) {
            item(key = "no-comments", contentType = "empty") {
                SurfaceCard(modifier = Modifier.fillMaxWidth()) {
                    Text(text = "No comments yet", style = Ts.type.headline, color = colors.textPrimary)
                    Text(
                        text = if (state.canComment) {
                            "Ask a question or add a detail for the group."
                        } else {
                            "Comments from the group show up here."
                        },
                        style = Ts.type.subheadline,
                        color = colors.textSecondary,
                    )
                }
            }
        } else {
            itemsIndexed(
                items = state.comments,
                key = { _, comment -> comment.id },
                contentType = { _, _ -> "comment" },
            ) { index, comment ->
                CommentRow(
                    comment = comment,
                    first = index == 0,
                    last = index == state.comments.lastIndex,
                    onDelete = if (comment.canDelete) ({ onDeleteComment(comment.id) }) else null,
                )
            }
        }
    }
}

@Composable
private fun HeaderCard(state: ExpenseDetailUiState.Ready) {
    val colors = Ts.colors
    SurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            CategoryTile(category = state.category, size = 48.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.description,
                    style = Ts.type.title2,
                    color = colors.textPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                Text(text = state.categoryLabel, style = Ts.type.subheadline, color = colors.textSecondary)
            }
        }
        AmountText(
            paise = state.total,
            style = Ts.type.amountHero,
            modifier = Modifier.padding(top = Spacing.lg),
        )
        Text(
            text = state.dateText,
            style = Ts.type.subheadline,
            color = colors.textSecondary,
            modifier = Modifier.padding(top = Spacing.xs),
        )
        val personal = state.personalName
        if (personal != null) {
            Row(
                modifier = Modifier
                    .padding(top = Spacing.md)
                    .clip(CapsuleShape)
                    .background(colors.surfaceSecondary)
                    .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Text(text = "Personal · $personal", style = Ts.type.footnote, color = colors.textSecondary)
            }
        }
    }
}

@Composable
private fun ShareGroup(
    header: String,
    lines: List<ShareLine>,
    modifier: Modifier = Modifier,
    footer: String? = null,
) {
    val colors = Ts.colors
    ListGroup(modifier = modifier, header = header, footer = footer) {
        if (lines.isEmpty()) {
            ListRow(title = "No one", showDivider = false)
        }
        lines.forEachIndexed { index, line ->
            // This device's member is highlighted in the accent colour and named "(you)".
            val tint = if (line.isMe) colors.accent else Color.Unspecified
            ListRow(
                title = line.name,
                titleColor = if (line.isMe) colors.accent else colors.textPrimary,
                leading = { PersonAvatar(name = line.name, key = line.avatarKey, isKitty = line.isKitty) },
                trailing = { AmountText(paise = line.amount, color = tint) },
                showDivider = index < lines.lastIndex,
            )
        }
    }
}

@Composable
private fun ItemsGroup(items: List<ItemLine>, extra: Long, modifier: Modifier = Modifier) {
    ListGroup(
        modifier = modifier,
        header = "Items",
        footer = if (extra > 0) "Tax, tips and service are shared in proportion to each person's items." else null,
    ) {
        items.forEachIndexed { index, item ->
            ListRow(
                title = item.name,
                subtitle = "Shared by ${item.people}",
                trailing = { AmountText(paise = item.amount) },
                showDivider = index < items.lastIndex || extra > 0,
            )
        }
        if (extra > 0) {
            ListRow(
                title = "Tax, tip and service",
                trailing = { AmountText(paise = extra) },
                showDivider = false,
            )
        }
    }
}

@Composable
private fun CommentRow(
    comment: CommentUi,
    first: Boolean,
    last: Boolean,
    /** Set when this phone may delete the comment (its author, or the trip manager). */
    onDelete: (() -> Unit)?,
) {
    val colors = Ts.colors
    val currentOnDelete by rememberUpdatedState(onDelete)
    val separator = colors.separator
    // The visible delete button below is the main way in; long-press and the TalkBack action stay as shortcuts.
    val longPress = if (onDelete != null) {
        Modifier
            .pointerInput(comment.id) {
                detectTapGestures(onLongPress = { currentOnDelete?.invoke() })
            }
            .semantics(mergeDescendants = true) {
                onLongClick(label = "Delete comment") {
                    currentOnDelete?.invoke()
                    true
                }
            }
    } else {
        Modifier.semantics(mergeDescendants = true) {}
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(groupedRowShape(first, last))
            .background(colors.surface)
            .then(longPress)
            .heightIn(min = 56.dp)
            .drawBehind {
                if (!last) {
                    // Hairline under the text, lined up after the avatar.
                    val stroke = maxOf(1f, 0.5.dp.toPx())
                    val y = size.height - stroke / 2f
                    val inset = (Spacing.lg + 32.dp + Spacing.md).toPx()
                    val (start, end) = if (layoutDirection == LayoutDirection.Ltr) inset to size.width else 0f to size.width - inset
                    drawLine(color = separator, start = Offset(start, y), end = Offset(end, y), strokeWidth = stroke)
                }
            }
            // With a delete button its 48dp touch target supplies the end inset, so the icon lines up with the edge.
            .padding(
                start = Spacing.lg,
                end = if (onDelete != null) Spacing.xs else Spacing.lg,
                top = Spacing.md,
                bottom = Spacing.md,
            ),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        PersonAvatar(name = comment.avatarName, key = comment.avatarKey)
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Text(
                    text = comment.authorName,
                    style = Ts.type.headline,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(text = comment.time, style = Ts.type.caption, color = colors.textSecondary, maxLines = 1)
            }
            Text(text = comment.text, style = Ts.type.body, color = colors.textPrimary)
        }
        if (onDelete != null) {
            RowIconButton(
                icon = Icons.Rounded.DeleteOutline,
                contentDescription = "Delete comment",
                onClick = onDelete,
                // Pull the 48dp target up into the row padding so the icon sits beside the name line.
                modifier = Modifier.offset(y = -Spacing.md),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Composer
// ---------------------------------------------------------------------------------------------

/**
 * Glass panel anchored to the bottom, above the keyboard. A backing in the page colour runs from
 * the panel's top down through the navigation-bar inset, so the list never shows below the panel.
 * Controls inside use the solid look (no glass on glass).
 */
@Composable
private fun CommentComposer(
    text: String,
    sending: Boolean,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
) {
    val colors = Ts.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.background)
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlass(RoundedCornerShape(Radius.xl), GlassDefaults.sheet())
                .padding(Spacing.md),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            CompositionLocalProvider(LocalBackdrop provides null) {
                TsTextField(
                    value = text,
                    onValueChange = onTextChange,
                    label = "Add a comment",
                    placeholder = "Ask something or add a detail",
                    singleLine = false,
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.weight(1f),
                )
                GlassIconButton(
                    icon = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Send comment",
                    onClick = onSend,
                    enabled = text.isNotBlank() && !sending,
                    tint = colors.onAccent,
                    style = GlassDefaults.prominent(),
                )
            }
        }
    }
}
