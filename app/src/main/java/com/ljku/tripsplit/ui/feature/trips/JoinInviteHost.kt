package com.ljku.tripsplit.ui.feature.trips

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.design.GlassButton
import com.ljku.tripsplit.ui.design.GlassDefaults
import com.ljku.tripsplit.ui.design.Motion
import com.ljku.tripsplit.ui.design.Radius
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.design.liquidGlass
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------
// State
// ---------------------------------------------------------------------------------------------

internal sealed interface JoinHostState {
    data object Hidden : JoinHostState
    data object Working : JoinHostState
    data class Joined(val tripName: String?, val memberName: String?) : JoinHostState
    data class Problem(
        val title: String,
        val message: String,
        val canRetry: Boolean,
        val openTripId: String?,
    ) : JoinHostState
}

internal sealed interface JoinHostEvent {
    data class Open(val tripId: String) : JoinHostEvent
}

/**
 * Lives at activity scope (the host is outside the NavHost), so a join in progress survives
 * rotation even though the pending token itself is not kept by the activity.
 */
internal class JoinInviteViewModel(container: AppContainer) : ViewModel() {
    private val joinUseCase = JoinUseCase(container)

    private val _state = MutableStateFlow<JoinHostState>(JoinHostState.Hidden)
    val state: StateFlow<JoinHostState> = _state.asStateFlow()

    private val _events = Channel<JoinHostEvent>(Channel.BUFFERED)
    val events: Flow<JoinHostEvent> = _events.receiveAsFlow()

    private var job: Job? = null
    private var activeToken: String? = null

    /** Starts handling [token] unless that token is already being handled or shown. */
    fun start(token: String) {
        val busyWithSame = token == activeToken &&
            (job?.isActive == true || _state.value != JoinHostState.Hidden)
        if (busyWithSame) return
        activeToken = token
        run(token)
    }

    fun retry() {
        activeToken?.let(::run)
    }

    /** Closes the card. Cancels a join that is still running. */
    fun dismiss() {
        job?.cancel()
        job = null
        activeToken = null
        _state.value = JoinHostState.Hidden
    }

    private fun run(rawToken: String) {
        job?.cancel()
        job = viewModelScope.launch {
            val token = joinUseCase.parseToken(rawToken)
            if (token == null) {
                _state.value = problem(JoinOutcome.Invalid)
                return@launch
            }
            // Already here as the same person: just open it, no card at all.
            when (val local = joinUseCase.findLocal(token)) {
                is JoinOutcome.Joined -> {
                    activeToken = null
                    _state.value = JoinHostState.Hidden
                    _events.send(JoinHostEvent.Open(local.tripId))
                    return@launch
                }
                null -> Unit
                else -> {
                    _state.value = problem(local)
                    return@launch
                }
            }
            _state.value = JoinHostState.Working
            when (val outcome = joinUseCase.joinRemote(token)) {
                is JoinOutcome.Joined -> {
                    if (outcome.alreadyOnDevice) {
                        // This phone's own link again: just open the trip, no card.
                        activeToken = null
                        _state.value = JoinHostState.Hidden
                    } else {
                        _state.value = JoinHostState.Joined(outcome.tripName, outcome.memberName)
                    }
                    _events.send(JoinHostEvent.Open(outcome.tripId))
                }
                else -> _state.value = problem(outcome)
            }
        }
    }

    private fun problem(outcome: JoinOutcome) = JoinHostState.Problem(
        title = outcome.problemTitle(),
        message = outcome.problemMessage(fromDeepLink = true),
        canRetry = outcome.canRetry,
        openTripId = (outcome as? JoinOutcome.AlreadyInTrip)?.tripId,
    )
}

// ---------------------------------------------------------------------------------------------
// UI
// ---------------------------------------------------------------------------------------------

/**
 * Handles invite links opened from outside the app. Rendered at the app root above every
 * screen (not inside a scaffold), so its card uses the solid glass fallback.
 */
@Composable
fun JoinInviteHost(
    token: String?,
    onConsumed: () -> Unit,
    onJoined: (tripId: String) -> Unit,
) {
    val viewModel = appViewModel(key = "join-invite-host") { container, _ -> JoinInviteViewModel(container) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val currentOnJoined by rememberUpdatedState(onJoined)
    val currentOnConsumed by rememberUpdatedState(onConsumed)

    LaunchedEffect(token) {
        if (token != null) viewModel.start(token)
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is JoinHostEvent.Open -> {
                    currentOnJoined(event.tripId)
                    currentOnConsumed()
                }
            }
        }
    }

    val close: () -> Unit = {
        viewModel.dismiss()
        currentOnConsumed()
    }

    // The confirmation is informational only; it also has a Done button.
    if (state is JoinHostState.Joined) {
        LaunchedEffect(state) {
            delay(4_000)
            close()
        }
    }

    // Composed only while the card shows, so its callback is registered after any screen's own
    // BackHandler and wins (a handler that merely toggles `enabled` keeps its old, lower priority).
    if (state != JoinHostState.Hidden) {
        BackHandler { close() }
    }

    JoinStatusCard(
        state = state,
        onClose = close,
        onRetry = viewModel::retry,
        onOpenTrip = { tripId ->
            viewModel.dismiss()
            currentOnJoined(tripId)
            currentOnConsumed()
        },
    )
}

@Composable
private fun JoinStatusCard(
    state: JoinHostState,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onOpenTrip: (String) -> Unit,
) {
    val colors = Ts.colors
    val reducedMotion = Ts.reducedMotion
    val visible = state != JoinHostState.Hidden
    // A stray tap outside the card must not cancel a join that is running; Cancel does that.
    val onScrimClick: () -> Unit = if (state == JoinHostState.Working) ({}) else onClose
    // Keep showing the last visible state while the card animates out.
    val shown = remember { mutableStateOf<JoinHostState>(JoinHostState.Hidden) }
    if (visible) shown.value = state

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = Motion.fade()),
            exit = fadeOut(animationSpec = Motion.fade()),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.scrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = "Close",
                        onClick = onScrimClick,
                    ),
            )
        }
        AnimatedVisibility(
            visible = visible,
            enter = if (reducedMotion) {
                fadeIn(animationSpec = Motion.fade())
            } else {
                fadeIn(animationSpec = Motion.fade()) + scaleIn(animationSpec = Motion.move(), initialScale = 0.92f)
            },
            exit = if (reducedMotion) {
                fadeOut(animationSpec = Motion.fade())
            } else {
                fadeOut(animationSpec = Motion.fade()) + scaleOut(animationSpec = Motion.fade(), targetScale = 0.96f)
            },
        ) {
            val current = shown.value
            val title = when (current) {
                JoinHostState.Working -> "Joining the trip"
                is JoinHostState.Joined -> "You're in"
                is JoinHostState.Problem -> current.title
                JoinHostState.Hidden -> ""
            }
            Column(
                modifier = Modifier
                    .padding(horizontal = Spacing.xxl)
                    .widthIn(max = 400.dp)
                    .fillMaxWidth()
                    .liquidGlass(RoundedCornerShape(Radius.xl), GlassDefaults.sheet())
                    .pointerInput(Unit) { detectTapGestures { } }
                    .semantics { paneTitle = title }
                    .padding(Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                when (current) {
                    JoinHostState.Working -> WorkingContent(title = title, onCancel = onClose)
                    is JoinHostState.Joined -> JoinedContent(title = title, state = current, onDone = onClose)
                    is JoinHostState.Problem -> ProblemContent(
                        state = current,
                        onClose = onClose,
                        onRetry = onRetry,
                        onOpenTrip = onOpenTrip,
                    )
                    JoinHostState.Hidden -> Unit
                }
            }
        }
    }
}

@Composable
private fun WorkingContent(title: String, onCancel: () -> Unit) {
    val colors = Ts.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(Spacing.xl),
            color = colors.accent,
            strokeWidth = 2.dp,
            trackColor = Color.Transparent,
        )
        Text(
            text = title,
            style = Ts.type.title3,
            color = colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
    }
    Text(
        text = "Getting the trip details. This can take a few seconds.",
        style = Ts.type.body,
        color = colors.textSecondary,
    )
    Spacer(Modifier.height(Spacing.sm))
    GlassButton(text = "Cancel", onClick = onCancel, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun JoinedContent(title: String, state: JoinHostState.Joined, onDone: () -> Unit) {
    val colors = Ts.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = colors.positive,
            modifier = Modifier.size(Spacing.xl),
        )
        Text(
            text = title,
            style = Ts.type.title3,
            color = colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
    }
    val trip = state.tripName?.takeIf { it.isNotBlank() } ?: "the trip"
    val message = if (!state.memberName.isNullOrBlank()) {
        "You joined $trip as ${state.memberName}. Expenses and balances stay in sync on this phone."
    } else {
        "You joined $trip. Expenses and balances stay in sync on this phone."
    }
    Text(text = message, style = Ts.type.body, color = colors.textSecondary)
    Spacer(Modifier.height(Spacing.sm))
    GlassButton(text = "Done", onClick = onDone, prominent = true, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun ProblemContent(
    state: JoinHostState.Problem,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onOpenTrip: (String) -> Unit,
) {
    val colors = Ts.colors
    Text(
        text = state.title,
        style = Ts.type.title3,
        color = colors.textPrimary,
        modifier = Modifier.semantics { heading() },
    )
    Text(text = state.message, style = Ts.type.body, color = colors.textSecondary)
    Spacer(Modifier.height(Spacing.sm))
    val openTripId = state.openTripId
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        GlassButton(text = "Close", onClick = onClose, modifier = Modifier.weight(1f))
        when {
            state.canRetry -> GlassButton(
                text = "Try again",
                onClick = onRetry,
                prominent = true,
                modifier = Modifier.weight(1f),
            )
            openTripId != null -> GlassButton(
                text = "Open trip",
                onClick = { onOpenTrip(openTripId) },
                prominent = true,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
