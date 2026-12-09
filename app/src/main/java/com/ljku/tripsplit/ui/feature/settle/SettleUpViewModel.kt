package com.ljku.tripsplit.ui.feature.settle

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.data.RepositoryException
import com.ljku.tripsplit.data.TripBundle
import com.ljku.tripsplit.domain.ExpenseRequestStatus
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.Settlement
import com.ljku.tripsplit.domain.SettlementEngine
import com.ljku.tripsplit.domain.SpendTotals
import com.ljku.tripsplit.domain.describeMove
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.design.avatarKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

// ---------------------------------------------------------------------------------------------
// UI state
// ---------------------------------------------------------------------------------------------

data class SettleUiState(
    val loading: Boolean = true,
    val tripGone: Boolean = false,
    val data: SettleData = SettleData(),
    val sheet: AmountSheetUi? = null,
    /** Non-null while asking "Did the payment go through?" after an unclear UPI result. */
    val askPaid: PendingPayment? = null,
    val saving: Boolean = false,
    /** Non-null while the "Bring in old balance" sheet is open. */
    val bringIn: BringInUi? = null,
)

data class SettleData(
    val tripName: String = "",
    val isManager: Boolean = false,
    val myMemberId: String? = null,
    val myUpiId: String? = null,
    /** Whole trip, not just the focused person. */
    val allSettled: Boolean = false,
    val focusId: String? = null,
    val focusName: String? = null,
    val focusIsMe: Boolean = false,
    val debts: List<DebtUi> = emptyList(),
    val kitty: KittyUi? = null,
    val people: List<PersonOption> = emptyList(),
    val history: List<PaymentUi> = emptyList(),
    val members: Map<String, Member> = emptyMap(),
)

data class DebtUi(
    val key: String,
    val fromId: String,
    val toId: String,
    val fromName: String,
    val toName: String,
    val fromAvatarKey: String,
    val toAvatarKey: String,
    /** "You pay Rahul", "Asha pays you", "Asha pays the kitty". */
    val sentence: String,
    val amount: Long,
    val iAmDebtor: Boolean,
    val iAmCreditor: Boolean,
    /** Who actually receives the money (the kitty holder when paying into the kitty). */
    val payeeName: String,
    /** Valid UPI ID to pay, or null when there is none (or when the payee is me). */
    val creditorUpi: String?,
    /** Payments for this pair that members reported and the manager hasn't confirmed yet. */
    val awaitingConfirmation: Long,
    val toKitty: Boolean,
    val fromKitty: Boolean,
)

data class KittyUi(
    val id: String,
    val holderName: String,
    val remaining: Long,
    val added: Long,
    val spent: Long,
    /** Paid from the kitty to people (refunds, reimbursements). */
    val paidOut: Long,
    val contributions: List<ContributionUi>,
)

data class ContributionUi(val memberId: String, val name: String, val cleanName: String, val avatarKey: String, val amount: Long)

data class PersonOption(val id: String, val name: String)

data class PaymentUi(
    val id: String,
    val fromId: String,
    val toKitty: Boolean,
    val title: String,
    val subtitle: String,
    val amount: Long,
    val upiRef: String?,
    /** For one half of a carry-over: the other trip, which removing this also changes. */
    val linkedTripName: String? = null,
)

data class PendingPayment(val fromId: String, val toId: String, val amount: Long) {
    fun encode(): String = listOf(fromId, toId, amount.toString()).joinToString("|")

    companion object {
        fun decode(raw: String): PendingPayment? {
            val parts = raw.split('|')
            if (parts.size != 3) return null
            val amount = parts[2].toLongOrNull() ?: return null
            return PendingPayment(parts[0], parts[1], amount)
        }
    }
}

enum class SheetMode {
    /** Debtor pays part of a debt with UPI. */
    PayOther,

    /** Manager records a payment. */
    Record,

    /** Member says they paid. */
    Claim,

    /** Member says they were paid. */
    ClaimReceived,

    /** Manager adds a kitty contribution for someone. */
    Contribute,

    /** Member says they put money in the kitty. */
    KittyMine,

    /** Manager moves a debt to someone else ("change who pays"). */
    ChangePayer,
}

data class AmountSheetUi(
    val mode: SheetMode,
    val fromId: String,
    val toId: String,
    val title: String,
    val message: String?,
    val draft: String,
    val initialDraft: String,
    /** Largest allowed amount in paise; 0 means no limit. */
    val maxPaise: Long,
    val contributorId: String?,
    /** People to pick from (Contribute, ChangePayer); the pick is [contributorId]. */
    val choices: List<PersonOption> = emptyList(),
    val choicesLabel: String? = null,
) {
    private val needsPick: Boolean get() = mode == SheetMode.Contribute || mode == SheetMode.ChangePayer

    val amountPaise: Long? get() = Money.parseToPaise(draft)?.takeIf { it > 0 }

    val error: String?
        get() {
            if (draft.isEmpty()) return null
            val amount = amountPaise ?: return "Enter at least ₹1"
            return if (maxPaise > 0 && amount > maxPaise) "That's more than the ${Money.format(maxPaise)} owed" else null
        }

    val canSubmit: Boolean
        get() = amountPaise != null && error == null && (!needsPick || contributorId != null)

    val dirty: Boolean
        get() = draft != initialDraft || (needsPick && contributorId != null)

    val confirmText: String
        get() = when (mode) {
            SheetMode.PayOther -> amountPaise?.let { "Pay ${Money.format(it)} with UPI" } ?: "Pay with UPI"
            SheetMode.Record -> "Record payment"
            SheetMode.Contribute -> "Add to kitty"
            SheetMode.Claim, SheetMode.ClaimReceived, SheetMode.KittyMine -> "Send to manager"
            SheetMode.ChangePayer -> choices.firstOrNull { it.id == contributorId }
                ?.let { "${it.name} pays instead" } ?: "Change who pays"
        }
}

/** Which page of the "Bring in old balance" sheet is showing. */
enum class BringPage {
    /** Choose a trip, or add by hand. */
    Trips,

    /** Choose one of that trip's open payments. */
    Lines,

    /** Who pays whom here, and how much. */
    Confirm,
}

data class BringTripUi(val id: String, val name: String, val subtitle: String)

data class BringLineUi(
    val tripId: String,
    val fromId: String,
    val toId: String,
    /** In that trip's words: "Devang pays you". */
    val sentence: String,
    val amount: Long,
    /** The same people in this trip, when found; they start picked. */
    val suggestedPayerId: String?,
    val suggestedPayeeId: String?,
)

data class BringInUi(
    val page: BringPage,
    val title: String,
    val message: String?,
    /** True until the other trips have been read. */
    val loading: Boolean = false,
    val trips: List<BringTripUi> = emptyList(),
    val lines: List<BringLineUi> = emptyList(),
    /** Confirm page: adding by hand (no trip to close). */
    val byHand: Boolean = false,
    val people: List<PersonOption> = emptyList(),
    val payerId: String? = null,
    val payeeId: String? = null,
    val draft: String = "",
    val note: String = "",
    /** Largest allowed amount in paise; 0 means no limit. */
    val maxPaise: Long = 0,
) {
    val amountPaise: Long? get() = Money.parseToPaise(draft)?.takeIf { it > 0 }

    val amountError: String?
        get() {
            if (draft.isEmpty()) return null
            val amount = amountPaise ?: return "Enter at least ₹1"
            return if (maxPaise > 0 && amount > maxPaise) "That's more than the ${Money.format(maxPaise)} still open" else null
        }

    /** Why it can't be saved yet, in one line; null when it can. */
    val blockedReason: String?
        get() = when {
            payerId == null -> "Pick who pays in this trip."
            payeeId == null -> "Pick who gets paid in this trip."
            payerId == payeeId -> "Pick two different people."
            else -> null
        }

    val canSubmit: Boolean
        get() = page == BringPage.Confirm && amountPaise != null && amountError == null && blockedReason == null

    /** Only typed-in details are worth a "discard?" question; picks are quick to redo. */
    val dirty: Boolean get() = byHand && (draft.isNotEmpty() || note.isNotBlank())

    val confirmText: String
        get() = amountPaise?.let { "Bring in ${Money.format(it)}" } ?: "Bring in"
}

/** The sheet's page, kept in the SavedStateHandle as one string. */
private sealed interface BringStep {
    fun encode(): String

    data object Trips : BringStep {
        override fun encode() = "trips"
    }

    data class Lines(val tripId: String) : BringStep {
        override fun encode() = "lines|$tripId"
    }

    data class Line(val tripId: String, val fromId: String, val toId: String, val amount: Long) : BringStep {
        override fun encode() = "line|$tripId|$fromId|$toId|$amount"
    }

    data object ByHand : BringStep {
        override fun encode() = "hand"
    }

    companion object {
        fun decode(raw: String): BringStep? {
            val parts = raw.split('|')
            return when (parts.firstOrNull()) {
                "trips" -> Trips
                "hand" -> ByHand
                "lines" -> parts.getOrNull(1)?.let { Lines(it) }
                "line" -> if (parts.size == 5) {
                    parts[4].toLongOrNull()?.let { Line(parts[1], parts[2], parts[3], it) }
                } else {
                    null
                }
                else -> null
            }
        }
    }
}

private data class BringForm(
    val step: BringStep?,
    val payer: String?,
    val payee: String?,
    val draft: String,
    val note: String,
)

private data class SheetSpec(val mode: SheetMode, val fromId: String, val toId: String, val maxPaise: Long) {
    fun encode(): String = listOf(mode.name, fromId, toId, maxPaise.toString()).joinToString("|")

    /** Paying "a different amount" or a new contribution starts empty; confirming a debt starts at the full amount. */
    val initialDraft: String
        get() = when (mode) {
            SheetMode.Record, SheetMode.Claim, SheetMode.ClaimReceived, SheetMode.ChangePayer ->
                if (maxPaise > 0) Money.toRupees(maxPaise).toString() else ""
            else -> ""
        }

    companion object {
        fun decode(raw: String): SheetSpec? {
            val parts = raw.split('|')
            if (parts.size != 4) return null
            val mode = SheetMode.entries.firstOrNull { it.name == parts[0] } ?: return null
            return SheetSpec(mode, parts[1], parts[2], parts[3].toLongOrNull() ?: 0L)
        }
    }
}

private data class Identity(val me: String?, val isManager: Boolean)

private data class FormState(
    val spec: SheetSpec?,
    val draft: String,
    val contributor: String?,
    val askPaid: PendingPayment?,
)

// ---------------------------------------------------------------------------------------------
// ViewModel
// ---------------------------------------------------------------------------------------------

class SettleUpViewModel(
    private val tripId: String,
    focusMemberId: String?,
    container: AppContainer,
    private val handle: SavedStateHandle,
) : FeatureViewModel() {
    private val repository = container.repository
    private val prefs = container.userPreferences

    private val identity: Flow<Identity> = prefs.identities
        .map { Identity(repository.myMemberId(tripId), repository.isManager(tripId)) }
        .distinctUntilChanged()

    private val focus = handle.getStateFlow(KEY_FOCUS, focusMemberId.orEmpty())

    private val data: Flow<SettleData?> = combine(
        repository.observeTripBundle(tripId),
        identity,
        focus,
        prefs.upiId,
    ) { bundle, id, focusId, profileUpi ->
        bundle?.let { buildData(it, id, focusId.ifBlank { null }, profileUpi) }
    }.flowOn(Dispatchers.Default)

    private val form: Flow<FormState> = combine(
        handle.getStateFlow(KEY_SHEET, ""),
        handle.getStateFlow(KEY_DRAFT, ""),
        handle.getStateFlow(KEY_CONTRIBUTOR, ""),
        handle.getStateFlow(KEY_ASK_PAID, false),
        handle.getStateFlow(KEY_PENDING, ""),
    ) { sheet, draft, contributor, ask, pending ->
        FormState(
            spec = SheetSpec.decode(sheet),
            draft = draft,
            contributor = contributor.ifBlank { null },
            askPaid = if (ask) PendingPayment.decode(pending) else null,
        )
    }

    private val bringForm: Flow<BringForm> = combine(
        handle.getStateFlow(KEY_BRING, ""),
        handle.getStateFlow(KEY_BRING_PAYER, ""),
        handle.getStateFlow(KEY_BRING_PAYEE, ""),
        handle.getStateFlow(KEY_BRING_DRAFT, ""),
        handle.getStateFlow(KEY_BRING_NOTE, ""),
    ) { step, payer, payee, draft, note ->
        BringForm(BringStep.decode(step), payer.ifBlank { null }, payee.ifBlank { null }, draft, note)
    }

    /** Your other trips with open payments. Only read while the sheet is open; null while loading. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val oldTrips: Flow<List<OldTrip>?> = handle.getStateFlow(KEY_BRING, "")
        .map { it.isNotEmpty() }
        .distinctUntilChanged()
        .flatMapLatest { open ->
            if (!open) {
                flowOf<List<OldTrip>?>(emptyList())
            } else {
                combine(
                    repository.observeTrips(),
                    repository.observeAllMembers(),
                    repository.observeAllExpenses(),
                    repository.observeAllSettlements(),
                    prefs.identities,
                ) { trips, members, expenses, settlements, identities ->
                    CarryOver.openTrips(tripId, trips, members, expenses, settlements, identities)
                }.onStart<List<OldTrip>?> { emit(null) }
            }
        }
        .flowOn(Dispatchers.Default)

    private val bring: Flow<Pair<BringForm, List<OldTrip>?>> = combine(bringForm, oldTrips) { f, old -> f to old }

    val state: StateFlow<SettleUiState> = combine(data, form, busy, bring) { d, f, saving, (bf, old) ->
        if (d == null) {
            SettleUiState(loading = false, tripGone = true)
        } else {
            SettleUiState(
                loading = false,
                data = d,
                sheet = f.spec?.let { sheetUi(it, f, d) },
                askPaid = f.askPaid,
                saving = saving,
                bringIn = bringUi(bf, old, d),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettleUiState())

    // ------------------------------------------------------------------ focus and sheets

    fun clearFocus() {
        handle[KEY_FOCUS] = ""
    }

    fun openSheet(mode: SheetMode, fromId: String, toId: String, maxPaise: Long) {
        val spec = SheetSpec(mode, fromId, toId, maxPaise)
        handle[KEY_SHEET] = spec.encode()
        handle[KEY_DRAFT] = spec.initialDraft
        handle[KEY_CONTRIBUTOR] = ""
    }

    fun setDraft(text: String) {
        handle[KEY_DRAFT] = Money.sanitizeInput(text)
    }

    fun setContributor(memberId: String) {
        handle[KEY_CONTRIBUTOR] = memberId
    }

    fun closeSheet() {
        handle[KEY_SHEET] = ""
        handle[KEY_DRAFT] = ""
        handle[KEY_CONTRIBUTOR] = ""
    }

    /** Confirms the open sheet. Paying a different amount is started by the screen (it opens the UPI app). */
    fun confirmSheet() {
        val sheet = state.value.sheet ?: return
        if (!sheet.canSubmit) return
        val amount = sheet.amountPaise ?: return
        when (sheet.mode) {
            SheetMode.PayOther -> Unit
            SheetMode.Record -> runAction {
                val settlement = repository.recordSettlement(tripId, sheet.fromId, sheet.toId, amount)
                closeSheet()
                snack("Payment recorded", "Undo") { undoRecorded(settlement) }
            }
            SheetMode.Contribute -> {
                val contributor = sheet.contributorId ?: return
                runAction {
                    val settlement = repository.contributeToKitty(tripId, contributor, amount)
                    closeSheet()
                    snack("Contribution added", "Undo") { undoRecorded(settlement) }
                }
            }
            SheetMode.ChangePayer -> {
                val newPayer = sheet.contributorId ?: return
                runAction {
                    val settlement = repository.changeWhoPays(tripId, sheet.fromId, newPayer, amount)
                    closeSheet()
                    snack("Who pays changed", "Undo") { undoRecorded(settlement) }
                }
            }
            SheetMode.Claim, SheetMode.ClaimReceived, SheetMode.KittyMine -> runAction {
                val me = requireMe()
                val description = when (sheet.mode) {
                    SheetMode.KittyMine -> "Added to the kitty"
                    SheetMode.ClaimReceived -> "Payment from ${nameFor(sheet.fromId)}"
                    else -> "Payment to ${nameFor(sheet.toId)}"
                }
                repository.submitRequest(
                    settlementRequest(tripId, me, sheet.fromId, sheet.toId, amount, description),
                )
                closeSheet()
                snack("Sent to the manager to confirm")
            }
        }
    }

    // ------------------------------------------------------------------ UPI

    /** Remembered before the UPI app opens so the result still applies after process death. */
    fun beginUpiPayment(fromId: String, toId: String, amountPaise: Long) {
        handle[KEY_PENDING] = PendingPayment(fromId, toId, amountPaise).encode()
        handle[KEY_ASK_PAID] = false
        closeSheet()
    }

    /** For confirmations that happen in the UI, such as copying a UPI ID. */
    fun showMessage(text: String) = snack(text)

    fun onUpiUnavailable() {
        handle[KEY_PENDING] = ""
        snack("No UPI app found. UPI ID copied.")
    }

    fun onUpiResult(result: UpiResult) {
        val payment = PendingPayment.decode(handle.get<String>(KEY_PENDING).orEmpty()) ?: return
        if (result is UpiResult.Success) {
            handle[KEY_PENDING] = ""
            completePayment(payment, result.ref)
        } else {
            handle[KEY_ASK_PAID] = true
        }
    }

    /** Answer to "Did the payment go through?". */
    fun answerPaid(paid: Boolean) {
        val payment = PendingPayment.decode(handle.get<String>(KEY_PENDING).orEmpty())
        handle[KEY_ASK_PAID] = false
        handle[KEY_PENDING] = ""
        if (paid && payment != null) completePayment(payment, null)
    }

    private fun completePayment(payment: PendingPayment, ref: String?) {
        // Never dropped, even if another change is still running.
        runAction(ignoreIfBusy = false) {
            if (repository.isManager(tripId)) {
                val settlement = repository.recordSettlement(
                    tripId, payment.fromId, payment.toId, payment.amount,
                    note = "Paid with UPI", upiRef = ref,
                )
                snack("Payment recorded", "Undo") { undoRecorded(settlement) }
            } else {
                val me = requireMe()
                val description = if (repository.getMember(payment.toId)?.isKitty == true) {
                    "Added to the kitty"
                } else {
                    "Payment to ${nameFor(payment.toId)}"
                }
                repository.submitRequest(
                    settlementRequest(
                        tripId, me, payment.fromId, payment.toId, payment.amount,
                        description = description, notes = "Paid with UPI", upiRef = ref,
                    ),
                )
                snack("Payment sent. The manager will confirm it.")
            }
        }
    }

    // ------------------------------------------------------------------ history

    fun removePayment(settlementId: String) = runAction {
        val removed = repository.undoSettlement(settlementId)
        if (removed.isEmpty()) return@runAction
        snack(if (removed.size > 1) "Removed from both trips" else "Payment removed", "Undo") {
            runAction(ignoreIfBusy = false) { repository.restoreSettlements(removed) }
        }
    }

    // ------------------------------------------------------------------ bring in old balance

    fun openBringIn() = setBring(BringStep.Trips)

    fun bringFromTrip(oldTripId: String) = setBring(BringStep.Lines(oldTripId))

    fun bringByHand() = setBring(BringStep.ByHand)

    /** Picks an open payment from another trip; the same people here start picked. */
    fun bringLine(line: BringLineUi) = setBring(
        BringStep.Line(line.tripId, line.fromId, line.toId, line.amount),
        payer = line.suggestedPayerId,
        payee = line.suggestedPayeeId,
        draft = Money.toRupees(line.amount).toString(),
    )

    /** One page back; closes from the first page. */
    fun bringBack() {
        when (val step = currentBringStep()) {
            is BringStep.Line -> setBring(BringStep.Lines(step.tripId))
            is BringStep.Lines, BringStep.ByHand -> setBring(BringStep.Trips)
            else -> closeBringIn()
        }
    }

    fun setBringPayer(memberId: String) {
        handle[KEY_BRING_PAYER] = memberId
    }

    fun setBringPayee(memberId: String) {
        handle[KEY_BRING_PAYEE] = memberId
    }

    fun setBringDraft(text: String) {
        handle[KEY_BRING_DRAFT] = Money.sanitizeInput(text)
    }

    fun setBringNote(text: String) {
        handle[KEY_BRING_NOTE] = text.take(MAX_NOTE_LENGTH)
    }

    fun closeBringIn() {
        handle[KEY_BRING] = ""
        handle[KEY_BRING_PAYER] = ""
        handle[KEY_BRING_PAYEE] = ""
        handle[KEY_BRING_DRAFT] = ""
        handle[KEY_BRING_NOTE] = ""
    }

    fun confirmBringIn() {
        val ui = state.value.bringIn ?: return
        if (!ui.canSubmit) return
        val amount = ui.amountPaise ?: return
        val payer = ui.payerId ?: return
        val payee = ui.payeeId ?: return
        val step = currentBringStep()
        runAction {
            val saved = when (step) {
                is BringStep.Line -> repository.carryOver(step.tripId, step.fromId, step.toId, tripId, payer, payee, amount)
                BringStep.ByHand -> repository.addOwedByHand(tripId, payer, payee, amount, ui.note)
                else -> return@runAction
            }
            closeBringIn()
            snack(if (step is BringStep.Line) "Brought into this trip" else "Added", "Undo") { undoRecorded(saved) }
        }
    }

    private fun currentBringStep(): BringStep? = BringStep.decode(handle.get<String>(KEY_BRING).orEmpty())

    private fun setBring(step: BringStep, payer: String? = null, payee: String? = null, draft: String = "") {
        handle[KEY_BRING] = step.encode()
        handle[KEY_BRING_PAYER] = payer.orEmpty()
        handle[KEY_BRING_PAYEE] = payee.orEmpty()
        handle[KEY_BRING_DRAFT] = draft
        handle[KEY_BRING_NOTE] = ""
    }

    private fun undoRecorded(settlement: Settlement) = runAction(ignoreIfBusy = false) {
        repository.undoSettlement(settlement.id)
    }

    // ------------------------------------------------------------------ helpers

    private fun requireMe(): String =
        repository.myMemberId(tripId) ?: throw RepositoryException("This phone isn't linked to anyone in this trip.")

    private suspend fun nameFor(memberId: String): String =
        repository.getMember(memberId).objectName(null)

    private fun sheetUi(spec: SheetSpec, form: FormState, d: SettleData): AmountSheetUi {
        val me = d.myMemberId
        val from = d.members[spec.fromId]
        val to = d.members[spec.toId]
        val max = if (spec.maxPaise > 0) Money.format(spec.maxPaise) else ""
        val (title, message) = when (spec.mode) {
            SheetMode.PayOther ->
                "Pay a different amount" to "You owe ${to.objectName(me)} $max. Pay part of it now and the rest later."
            SheetMode.Record ->
                "Record a payment" to "${from.subjectName(me)} paid ${to.objectName(me)}. Change the amount if it was only part of $max."
            SheetMode.Claim ->
                "I've paid" to "Tell the manager how much you paid ${to.objectName(me)}. They'll confirm it."
            SheetMode.ClaimReceived ->
                "I got paid" to "Tell the manager how much ${from.objectName(me)} paid you. They'll confirm it."
            SheetMode.Contribute ->
                "Add contribution" to "Who put money in the kitty, and how much?"
            SheetMode.KittyMine ->
                "I added money to the kitty" to "Tell the manager how much you added. They'll confirm it."
            SheetMode.ChangePayer ->
                "Change who pays" to
                    "${from.subjectName(me)} ${if (spec.fromId == me) "owe" else "owes"} ${to.objectName(me)} $max. Who pays it instead?"
        }
        return AmountSheetUi(
            mode = spec.mode,
            fromId = spec.fromId,
            toId = spec.toId,
            title = title,
            message = message,
            draft = form.draft,
            initialDraft = spec.initialDraft,
            maxPaise = spec.maxPaise,
            contributorId = form.contributor,
            choices = when (spec.mode) {
                SheetMode.Contribute -> d.people
                SheetMode.ChangePayer -> d.people.filter { it.id != spec.fromId && it.id != spec.toId }
                else -> emptyList()
            },
            choicesLabel = when (spec.mode) {
                SheetMode.Contribute -> "Who added money"
                SheetMode.ChangePayer -> "Who pays instead"
                else -> null
            },
        )
    }

    private fun bringUi(form: BringForm, old: List<OldTrip>?, d: SettleData): BringInUi? {
        val step = form.step ?: return null
        return when (step) {
            BringStep.Trips -> BringInUi(
                page = BringPage.Trips,
                title = "Bring in old balance",
                message = "Move what someone still owes from another trip into this one, or add it by hand.",
                loading = old == null,
                trips = old.orEmpty().map { t ->
                    val count = t.lines.size
                    BringTripUi(
                        id = t.id,
                        name = t.name,
                        subtitle = "${if (count == 1) "1 open payment" else "$count open payments"} · ${Money.format(t.lines.sumOf { it.amount })}",
                    )
                },
            )
            is BringStep.Lines -> linesPage(step.tripId, old, d, null)
            is BringStep.Line -> {
                val t = old?.firstOrNull { it.id == step.tripId }
                val open = t?.lines?.firstOrNull { it.fromMemberId == step.fromId && it.toMemberId == step.toId }?.amount
                if (old != null && open == null) {
                    linesPage(step.tripId, old, d, "That payment changed in the meantime. Pick it again.")
                } else {
                    BringInUi(
                        page = BringPage.Confirm,
                        title = "From ${t?.name ?: "another trip"}",
                        message = t?.let {
                            "${lineSentence(it, step.fromId, step.toId)} ${Money.format(open ?: step.amount)} in ${it.name}. " +
                                "Pick who pays whom in this trip."
                        },
                        people = d.people,
                        payerId = form.payer,
                        payeeId = form.payee,
                        draft = form.draft,
                        // What is still open now, in case that trip changed after the payment was picked.
                        maxPaise = open ?: step.amount,
                    )
                }
            }
            BringStep.ByHand -> BringInUi(
                page = BringPage.Confirm,
                title = "Add by hand",
                message = "For money owed outside any trip, like an old loan.",
                byHand = true,
                people = d.people,
                payerId = form.payer,
                payeeId = form.payee,
                draft = form.draft,
                note = form.note,
            )
        }
    }

    private fun linesPage(oldTripId: String, old: List<OldTrip>?, d: SettleData, notice: String?): BringInUi {
        val t = old?.firstOrNull { it.id == oldTripId }
        return BringInUi(
            page = BringPage.Lines,
            title = t?.name ?: "Bring in old balance",
            message = when {
                old != null && t == null -> "Nothing is left to bring in from this trip."
                notice != null -> notice
                else -> "Which payment do you want to bring in?"
            },
            loading = old == null,
            lines = t?.let { trip ->
                trip.lines.map { tx ->
                    BringLineUi(
                        tripId = trip.id,
                        fromId = tx.fromMemberId,
                        toId = tx.toMemberId,
                        sentence = lineSentence(trip, tx.fromMemberId, tx.toMemberId),
                        amount = tx.amount,
                        suggestedPayerId = trip.members[tx.fromMemberId]
                            ?.let { CarryOver.matchPerson(it, trip.me, d.members.values, d.myMemberId) },
                        suggestedPayeeId = trip.members[tx.toMemberId]
                            ?.let { CarryOver.matchPerson(it, trip.me, d.members.values, d.myMemberId) },
                    )
                }
            }.orEmpty(),
        )
    }

    /** "Devang pays you" in the other trip's words. */
    private fun lineSentence(t: OldTrip, fromId: String, toId: String): String {
        val from = t.members[fromId]
        val to = t.members[toId]
        return if (fromId == t.me) "You pay ${to.objectName(t.me)}" else "${from.subjectName(t.me)} pays ${to.objectName(t.me)}"
    }

    private fun buildData(bundle: TripBundle, id: Identity, focusId: String?, profileUpi: String): SettleData {
        val me = id.me
        val byId = bundle.members.associateBy { it.id }
        val balances = bundle.balances
        val focusMember = focusId?.let { byId[it] }
        val kittyHolderId = bundle.trip.kittyHolderId
        val kittyHolder = byId[kittyHolderId]

        val pendingByPair: Map<Pair<String, String>, Long> = bundle.requests
            .filter { it.status == ExpenseRequestStatus.PENDING && it.isSettlement }
            .groupBy { (it.paidBy.firstOrNull()?.memberId.orEmpty()) to (it.splitAmong.firstOrNull()?.memberId.orEmpty()) }
            .mapValues { (_, list) -> list.sumOf { it.totalAmount } }

        val debts = bundle.debts
            .filter { focusMember == null || it.fromMemberId == focusMember.id || it.toMemberId == focusMember.id }
            .map { tx ->
                val from = byId[tx.fromMemberId]
                val to = byId[tx.toMemberId]
                val toKitty = to?.isKitty == true
                // The kitty holder pays out of the kitty, and receives money paid into it.
                val payee = if (toKitty) kittyHolder else to
                val holdsKitty = me != null && kittyHolderId == me
                val iAmDebtor = me != null && (tx.fromMemberId == me || (from?.isKitty == true && holdsKitty))
                val upi = payee?.takeIf { it.id != me }?.upiId?.trim()?.takeIf { isValidUpiId(it) }
                DebtUi(
                    key = "${tx.fromMemberId}>${tx.toMemberId}",
                    fromId = tx.fromMemberId,
                    toId = tx.toMemberId,
                    fromName = from.label(),
                    toName = to.label(),
                    fromAvatarKey = from?.avatarKey() ?: avatarKey(from.label()),
                    toAvatarKey = to?.avatarKey() ?: avatarKey(to.label()),
                    sentence = if (tx.fromMemberId == me) {
                        "You pay ${to.objectName(me)}"
                    } else {
                        "${from.subjectName(me)} pays ${to.objectName(me)}"
                    },
                    amount = tx.amount,
                    iAmDebtor = iAmDebtor,
                    iAmCreditor = me != null && tx.toMemberId == me,
                    payeeName = payee?.cleanName ?: to.label(),
                    creditorUpi = upi,
                    awaitingConfirmation = pendingByPair[tx.fromMemberId to tx.toMemberId] ?: 0L,
                    toKitty = toKitty,
                    fromKitty = from?.isKitty == true,
                )
            }

        val people = bundle.members.filter { !it.isKitty }
        val kittyMember = bundle.members.firstOrNull { it.isKitty }
        val kitty = if (bundle.trip.hasKitty && kittyMember != null) {
            val contributed = bundle.settlements
                .filter { it.toMemberId == kittyMember.id }
                .groupBy { it.fromMemberId }
                .mapValues { (_, list) -> list.sumOf { it.amount } }
            KittyUi(
                id = kittyMember.id,
                holderName = kittyHolder?.displayName(me) ?: "No one yet",
                remaining = -(balances[kittyMember.id] ?: 0L),
                added = contributed.values.sum(),
                spent = SpendTotals.amountPaid(bundle.expenses, kittyMember.id),
                paidOut = bundle.settlements.filter { it.fromMemberId == kittyMember.id }.sumOf { it.amount },
                contributions = people
                    .map { ContributionUi(it.id, it.displayName(me), it.cleanName, it.avatarKey(), contributed[it.id] ?: 0L) }
                    .sortedByDescending { it.amount },
            )
        } else {
            null
        }

        val history = bundle.settlements.sortedByDescending { it.settledAt }.map { s ->
            val from = byId[s.fromMemberId]
            val to = byId[s.toMemberId]
            PaymentUi(
                id = s.id,
                fromId = s.fromMemberId,
                toKitty = to?.isKitty == true,
                title = s.describeMove({ byId[it].label() }, me) ?: if (to?.isKitty == true) {
                    "${from.subjectName(me)} added to the kitty"
                } else {
                    "${from.subjectName(me)} paid ${to.objectName(me)}"
                },
                subtitle = Dates.dateTime(s.settledAt),
                amount = s.amount,
                upiRef = s.upiRef?.takeIf { it.isNotBlank() },
                linkedTripName = s.linkedTripName?.takeIf { s.linkId != null && it.isNotBlank() },
            )
        }

        val myUpi = byId[me]?.upiId?.takeIf { it.isNotBlank() } ?: profileUpi.takeIf { it.isNotBlank() }

        return SettleData(
            tripName = bundle.trip.name,
            isManager = id.isManager,
            myMemberId = me,
            myUpiId = myUpi,
            allSettled = SettlementEngine.isAllSettled(balances),
            focusId = focusMember?.id,
            focusName = focusMember?.label(),
            focusIsMe = focusMember != null && focusMember.id == me,
            debts = debts,
            kitty = kitty,
            people = people.map { PersonOption(it.id, it.displayName(me)) },
            history = history,
            members = byId,
        )
    }

    private companion object {
        const val KEY_FOCUS = "settle.focus"
        const val KEY_SHEET = "settle.sheet"
        const val KEY_DRAFT = "settle.draft"
        const val KEY_CONTRIBUTOR = "settle.contributor"
        const val KEY_PENDING = "settle.pendingUpi"
        const val KEY_ASK_PAID = "settle.askPaid"
        const val KEY_BRING = "settle.bring"
        const val KEY_BRING_PAYER = "settle.bringPayer"
        const val KEY_BRING_PAYEE = "settle.bringPayee"
        const val KEY_BRING_DRAFT = "settle.bringDraft"
        const val KEY_BRING_NOTE = "settle.bringNote"
        const val MAX_NOTE_LENGTH = 60
    }
}
