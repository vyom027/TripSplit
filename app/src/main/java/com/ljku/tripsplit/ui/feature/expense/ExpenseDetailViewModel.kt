package com.ljku.tripsplit.ui.feature.expense

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.data.TripBundle
import com.ljku.tripsplit.domain.Comment
import com.ljku.tripsplit.domain.SettlementEngine
import com.ljku.tripsplit.domain.SplitMode
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.ui.design.avatarKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class ItemLine(val key: String, val name: String, val amount: Long, val people: String)

@Immutable
data class CommentUi(
    val id: String,
    val authorId: String,
    /** "You" for this device's member. */
    val authorName: String,
    /** Real name, for the avatar initials. */
    val avatarName: String,
    val avatarKey: String,
    val text: String,
    val time: String,
    val canDelete: Boolean,
)

sealed interface ExpenseDetailUiState {
    data object Loading : ExpenseDetailUiState

    /** The expense (or the whole trip) is no longer on this phone. */
    data object Gone : ExpenseDetailUiState

    @Immutable
    data class Ready(
        val description: String,
        val category: String,
        val categoryLabel: String,
        val total: Long,
        val dateText: String,
        val splitLabel: String,
        /** Set for personal expenses. */
        val personalName: String?,
        val paidBy: List<ShareLine>,
        val split: List<ShareLine>,
        val items: List<ItemLine>,
        val extra: Long,
        val notes: String?,
        val meta: String?,
        val canManage: Boolean,
        val canComment: Boolean,
        val comments: List<CommentUi>,
        val sending: Boolean,
        val deleting: Boolean,
    ) : ExpenseDetailUiState
}

sealed interface DetailEvent {
    data class Message(val text: String) : DetailEvent

    /** The expense was deleted from this screen; leave it. */
    data object Closed : DetailEvent
}

class ExpenseDetailViewModel(
    private val tripId: String,
    private val expenseId: String,
    container: AppContainer,
    private val handle: SavedStateHandle,
) : ViewModel() {

    private val repository = container.repository

    /** Unsent comment text; snapshot state so the field never lags, saved for process death. */
    var commentDraft: String by mutableStateOf(handle.get<String>(KEY_COMMENT).orEmpty())
        private set

    private val sending = MutableStateFlow(false)
    private val deletingSelf = MutableStateFlow(false)

    private val _events = Channel<DetailEvent>(Channel.BUFFERED)
    val events: Flow<DetailEvent> = _events.receiveAsFlow()

    /** Shown while our own delete finishes, so the screen doesn't flash "deleted" before closing. */
    @Volatile private var lastReady: ExpenseDetailUiState.Ready? = null

    val state: StateFlow<ExpenseDetailUiState> = combine(
        repository.observeTripBundle(tripId),
        repository.observeComments(expenseId),
        sending,
        deletingSelf,
    ) { bundle, comments, isSending, isDeleting ->
        build(bundle, comments, isSending, isDeleting)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExpenseDetailUiState.Loading)

    // ------------------------------------------------------------------ actions

    fun updateCommentDraft(text: String) {
        val capped = text.take(MAX_COMMENT)
        commentDraft = capped
        handle[KEY_COMMENT] = capped
    }

    fun sendComment() {
        val text = commentDraft.trim()
        if (text.isEmpty() || sending.value) return
        sending.value = true
        viewModelScope.launch {
            try {
                val added = repository.addComment(tripId, expenseId, text)
                if (added == null) {
                    _events.send(DetailEvent.Message("Couldn't post. This phone isn't linked to anyone in this trip."))
                } else {
                    updateCommentDraft("")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.send(DetailEvent.Message(friendlyError(e, "Couldn't post the comment. Try again.")))
            } finally {
                sending.value = false
            }
        }
    }

    fun deleteComment(commentId: String) {
        viewModelScope.launch {
            try {
                repository.deleteComment(commentId)
                _events.send(DetailEvent.Message("Comment deleted"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.send(DetailEvent.Message(friendlyError(e, "Couldn't delete the comment. Try again.")))
            }
        }
    }

    fun deleteExpense() {
        if (deletingSelf.value) return
        deletingSelf.value = true
        viewModelScope.launch {
            try {
                val removed = repository.deleteExpense(expenseId)
                // The trip screen shows "Deleted …" with Undo when it is visible again.
                if (removed != null) ExpenseFormResults.post(tripId, "Deleted ${removed.description}", undoExpense = removed)
                _events.send(DetailEvent.Closed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                deletingSelf.value = false
                _events.send(DetailEvent.Message(friendlyError(e, "Couldn't delete. Try again.")))
            }
        }
    }

    // ------------------------------------------------------------------ state building

    private fun build(
        bundle: TripBundle?,
        comments: List<Comment>,
        isSending: Boolean,
        isDeleting: Boolean,
    ): ExpenseDetailUiState {
        val expense = bundle?.expenses?.firstOrNull { it.id == expenseId }
        if (bundle == null || expense == null) {
            return if (isDeleting) lastReady ?: ExpenseDetailUiState.Gone else ExpenseDetailUiState.Gone
        }
        val members = bundle.members
        val byId = members.associateBy { it.id }
        val me = repository.myMemberId(tripId)?.takeIf { it in byId }
        val isManager = repository.isManager(tripId)

        fun displayName(id: String?): String {
            val member = byId[id] ?: return "Former member"
            return if (member.isKitty) "Kitty" else member.displayName(me)
        }
        fun shortName(id: String?): String = when {
            id != null && id == me -> "you"
            else -> byId[id]?.let { if (it.isKitty) "Kitty" else it.cleanName } ?: "a former member"
        }
        fun line(id: String, amount: Long) =
            ShareLine(
                id,
                displayName(id),
                byId[id]?.avatarKey() ?: avatarKey(displayName(id)),
                amount,
                isMe = id == me,
                isKitty = byId[id]?.isKitty == true,
            )

        val personalId = if (expense.isPersonal) {
            expense.personalMemberId ?: expense.splitAmong.firstOrNull()?.memberId
        } else {
            null
        }
        val items = if (expense.splitMode == SplitMode.ITEMIZED) {
            expense.items.mapIndexed { index, item ->
                ItemLine(
                    key = "item-$index",
                    name = item.name.ifBlank { "Item ${index + 1}" },
                    amount = item.amount,
                    people = item.memberIds.joinToString(", ") { shortName(it) }
                        .replaceFirstChar { it.uppercase() },
                )
            }
        } else {
            emptyList()
        }

        val added = expense.createdBy?.let { "Added by ${shortName(it)}" }
        val updated = expense.updatedAt.takeIf { it > 0L }?.let { "updated ${lowerRelative(relativeTime(it))}" }
        val meta = listOfNotNull(added, updated).joinToString(" · ")
            .replaceFirstChar { it.uppercase() }
            .ifBlank { null }

        val ready = ExpenseDetailUiState.Ready(
            description = expense.description.ifBlank { "Expense" },
            category = expense.category,
            categoryLabel = Categories.of(expense.category).label,
            total = expense.totalAmount,
            dateText = Dates.dateTime(expense.date),
            splitLabel = splitModeLabel(if (expense.isPersonal) SplitMode.PERSONAL else expense.splitMode),
            personalName = personalId?.let { displayName(it) },
            paidBy = SettlementEngine.displayShares(
                expense.paidBy.filter { it.amountPaid > 0 }.map { it.memberId to it.amountPaid },
                me,
            ).map { (id, amount) -> line(id, amount) },
            split = SettlementEngine.displayShares(
                expense.splitAmong.filter { it.amountOwed > 0 }.map { it.memberId to it.amountOwed },
                me,
            ).map { (id, amount) -> line(id, amount) },
            items = items,
            extra = if (items.isNotEmpty()) expense.extraAmount else 0L,
            notes = expense.notes?.trim()?.ifBlank { null },
            meta = meta,
            canManage = isManager && !bundle.trip.isEffectivelyLocked(),
            canComment = me != null,
            comments = comments.sortedBy { it.createdAt }.map { c ->
                val author = byId[c.memberId]
                CommentUi(
                    id = c.id,
                    authorId = c.memberId,
                    authorName = if (c.memberId == me) "You" else author?.cleanName ?: "Former member",
                    avatarName = author?.cleanName ?: "?",
                    avatarKey = author?.avatarKey() ?: avatarKey("?"),
                    text = c.text,
                    time = relativeTime(c.createdAt),
                    canDelete = c.memberId == me || isManager,
                )
            },
            sending = isSending,
            deleting = isDeleting,
        )
        lastReady = ready
        return ready
    }

    /** "Just now" → "just now", "Yesterday, 4:10 PM" → "yesterday, 4:10 PM"; dates stay as they are. */
    private fun lowerRelative(text: String): String =
        if (text.startsWith("Just") || text.startsWith("Today") || text.startsWith("Yesterday")) {
            text.replaceFirstChar { it.lowercase() }
        } else {
            text
        }

    private companion object {
        const val KEY_COMMENT = "expense_detail_comment"
        const val MAX_COMMENT = 500
    }
}
