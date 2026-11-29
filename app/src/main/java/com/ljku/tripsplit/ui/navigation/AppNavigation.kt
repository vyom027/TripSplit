package com.ljku.tripsplit.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material.icons.rounded.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.ljku.tripsplit.ui.design.GlassPageTransition
import com.ljku.tripsplit.ui.design.GlassTabBar
import com.ljku.tripsplit.ui.design.GlassTabItem
import com.ljku.tripsplit.ui.design.LocalGlassPageTransition
import com.ljku.tripsplit.ui.design.Motion
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.design.rememberGlassTabIndicator
import com.ljku.tripsplit.ui.feature.activity.ActivityRoute
import com.ljku.tripsplit.ui.feature.dashboard.TripDashboardRoute
import com.ljku.tripsplit.ui.feature.expense.ExpenseDetailRoute
import com.ljku.tripsplit.ui.feature.expense.ExpenseFormRoute
import com.ljku.tripsplit.ui.feature.insights.InsightsRoute
import com.ljku.tripsplit.ui.feature.members.MemberDetailRoute
import com.ljku.tripsplit.ui.feature.members.MembersRoute
import com.ljku.tripsplit.ui.feature.profile.ProfileRoute
import com.ljku.tripsplit.ui.feature.requests.RequestInboxRoute
import com.ljku.tripsplit.ui.feature.settle.SettleUpRoute
import com.ljku.tripsplit.ui.feature.stats.TripStatsRoute
import com.ljku.tripsplit.ui.feature.trips.EditTripRoute
import com.ljku.tripsplit.ui.feature.trips.JoinInviteHost
import com.ljku.tripsplit.ui.feature.trips.TripSetupRoute
import com.ljku.tripsplit.ui.feature.trips.TripsHomeRoute

/** Route strings. Arguments are path segments; optional ones are query parameters. */
object Routes {
    const val TRIPS = "trips"
    const val INSIGHTS = "insights"
    const val PROFILE = "profile"
    const val TRIP_SETUP = "tripSetup"
    const val EDIT_TRIP = "editTrip/{tripId}"
    const val DASHBOARD = "trip/{tripId}"
    const val EXPENSE_FORM = "trip/{tripId}/expenseForm?expenseId={expenseId}&requestId={requestId}&asRequest={asRequest}"
    const val EXPENSE_DETAIL = "trip/{tripId}/expense/{expenseId}"
    const val MEMBERS = "trip/{tripId}/members"
    const val MEMBER_DETAIL = "trip/{tripId}/member/{memberId}"
    const val SETTLE_UP = "trip/{tripId}/settle?memberId={memberId}"
    const val REQUESTS = "trip/{tripId}/requests"
    const val ACTIVITY = "trip/{tripId}/activity"
    const val STATS = "trip/{tripId}/stats"

    fun editTrip(tripId: String) = "editTrip/$tripId"
    fun dashboard(tripId: String) = "trip/$tripId"
    fun expenseForm(tripId: String, expenseId: String? = null, requestId: String? = null, asRequest: Boolean = false) =
        "trip/$tripId/expenseForm?expenseId=${expenseId.orEmpty()}&requestId=${requestId.orEmpty()}&asRequest=$asRequest"
    fun expenseDetail(tripId: String, expenseId: String) = "trip/$tripId/expense/$expenseId"
    fun members(tripId: String) = "trip/$tripId/members"
    fun memberDetail(tripId: String, memberId: String) = "trip/$tripId/member/$memberId"
    fun settleUp(tripId: String, memberId: String? = null) = "trip/$tripId/settle?memberId=${memberId.orEmpty()}"
    fun requests(tripId: String) = "trip/$tripId/requests"
    fun activity(tripId: String) = "trip/$tripId/activity"
    fun stats(tripId: String) = "trip/$tripId/stats"

    val tabRoutes = setOf(TRIPS, INSIGHTS, PROFILE)
}

/** Something outside navigation asked to open a screen (deep link, notification, widget). */
sealed interface ExternalTarget {
    data class OpenTrip(val tripId: String) : ExternalTarget
    data class AddExpense(val tripId: String) : ExternalTarget
}

@Composable
fun AppNavigation(
    pendingInviteToken: String?,
    onInviteConsumed: () -> Unit,
    externalTarget: ExternalTarget?,
    onExternalTargetConsumed: () -> Unit,
    navController: NavHostController = rememberNavController()
) {
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    val tabs = remember {
        listOf(
            GlassTabItem(Routes.TRIPS, "Trips", Icons.Rounded.Luggage),
            GlassTabItem(Routes.INSIGHTS, "Insights", Icons.Rounded.Insights),
            GlassTabItem(Routes.PROFILE, "Profile", Icons.Rounded.Person)
        )
    }
    val tabIndex = tabs.indexOfFirst { it.route == currentRoute }
    // Hoisted above the NavHost: each tab page has its own bar, the capsule position is shared,
    // so it keeps sliding while one page fades into the next.
    val tabIndicator = rememberGlassTabIndicator(tabIndex)
    val tabMotion = remember { TabMotion() }
    tabMotion.update(tabIndex)
    val reducedMotion = Ts.reducedMotion
    val tabBar: @Composable () -> Unit = {
        GlassTabBar(
            items = tabs,
            selectedRoute = currentRoute,
            indicator = tabIndicator,
            onSelect = { route ->
                navController.navigate(route) {
                    popUpTo(Routes.TRIPS) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        )
    }

    LaunchedEffect(externalTarget) {
        when (val target = externalTarget) {
            is ExternalTarget.OpenTrip -> {
                navController.navigate(Routes.dashboard(target.tripId)) { launchSingleTop = true }
                onExternalTargetConsumed()
            }
            is ExternalTarget.AddExpense -> {
                navController.navigate(Routes.dashboard(target.tripId)) { launchSingleTop = true }
                navController.navigate(Routes.expenseForm(target.tripId))
                onExternalTargetConsumed()
            }
            null -> Unit
        }
    }

    // Tab to tab: the pages cross-fade (the bar stays put, only the page content slides, see
    // TabPage). Everything else is a push: the new screen slides in from the end edge over the
    // old one, which drifts a quarter of the way; back reverses it. Reduced motion: fades only.
    NavHost(
        navController = navController,
        startDestination = Routes.TRIPS,
        enterTransition = {
            if (isTabSwitch() || reducedMotion) {
                fadeIn(Motion.fade())
            } else {
                slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, Motion.move())
            }
        },
        exitTransition = {
            if (isTabSwitch() || reducedMotion) {
                fadeOut(Motion.fade())
            } else {
                slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Start, Motion.move()) { it / 4 }
            }
        },
        popEnterTransition = {
            if (isTabSwitch() || reducedMotion) {
                fadeIn(Motion.fade())
            } else {
                slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.End, Motion.move()) { it / 4 }
            }
        },
        popExitTransition = {
            if (isTabSwitch() || reducedMotion) {
                fadeOut(Motion.fade())
            } else {
                slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, Motion.move())
            }
        }
    ) {
        composable(Routes.TRIPS) {
            TabPage(scope = this, direction = tabMotion.direction, reducedMotion = reducedMotion) {
                TripsHomeRoute(
                    bottomBar = tabBar,
                    onOpenTrip = { navController.navigate(Routes.dashboard(it)) },
                    onCreateTrip = { navController.navigate(Routes.TRIP_SETUP) },
                    onEditTrip = { navController.navigate(Routes.editTrip(it)) }
                )
            }
        }
        composable(Routes.INSIGHTS) {
            TabPage(scope = this, direction = tabMotion.direction, reducedMotion = reducedMotion) {
                InsightsRoute(
                    bottomBar = tabBar,
                    onOpenTrip = { navController.navigate(Routes.dashboard(it)) }
                )
            }
        }
        composable(Routes.PROFILE) {
            TabPage(scope = this, direction = tabMotion.direction, reducedMotion = reducedMotion) {
                ProfileRoute(bottomBar = tabBar)
            }
        }
        composable(Routes.TRIP_SETUP) {
            TripSetupRoute(
                onBack = { navController.popBackStack() },
                onCreated = { tripId ->
                    navController.navigate(Routes.dashboard(tripId)) {
                        popUpTo(Routes.TRIP_SETUP) { inclusive = true }
                    }
                }
            )
        }
        composable(Routes.EDIT_TRIP, arguments = listOf(stringArg("tripId"))) { entry ->
            val tripId = entry.requireString("tripId")
            EditTripRoute(
                tripId = tripId,
                onBack = { navController.popBackStack() },
                onDeleted = { navController.popBackStack(Routes.TRIPS, inclusive = false) }
            )
        }
        composable(Routes.DASHBOARD, arguments = listOf(stringArg("tripId"))) { entry ->
            val tripId = entry.requireString("tripId")
            TripDashboardRoute(
                tripId = tripId,
                onBack = { navController.popBackStack() },
                onAddExpense = { navController.navigate(Routes.expenseForm(tripId)) },
                onRequestExpense = { navController.navigate(Routes.expenseForm(tripId, asRequest = true)) },
                onOpenExpense = { navController.navigate(Routes.expenseDetail(tripId, it)) },
                onEditExpense = { navController.navigate(Routes.expenseForm(tripId, expenseId = it)) },
                onOpenMembers = { navController.navigate(Routes.members(tripId)) },
                onOpenSettleUp = { navController.navigate(Routes.settleUp(tripId, it)) },
                onOpenStats = { navController.navigate(Routes.stats(tripId)) },
                onOpenRequests = { navController.navigate(Routes.requests(tripId)) },
                onOpenActivity = { navController.navigate(Routes.activity(tripId)) },
                onEditTrip = { navController.navigate(Routes.editTrip(tripId)) },
                onTripGone = { navController.popBackStack(Routes.TRIPS, inclusive = false) }
            )
        }
        composable(
            Routes.EXPENSE_FORM,
            arguments = listOf(
                stringArg("tripId"),
                optionalStringArg("expenseId"),
                optionalStringArg("requestId"),
                navArgument("asRequest") { type = NavType.BoolType; defaultValue = false }
            )
        ) { entry ->
            val args = entry.arguments
            ExpenseFormRoute(
                tripId = entry.requireString("tripId"),
                expenseId = args?.getString("expenseId")?.ifBlank { null },
                requestId = args?.getString("requestId")?.ifBlank { null },
                asRequest = args?.getBoolean("asRequest") ?: false,
                onDone = { navController.popBackStack() },
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.EXPENSE_DETAIL, arguments = listOf(stringArg("tripId"), stringArg("expenseId"))) { entry ->
            val tripId = entry.requireString("tripId")
            val expenseId = entry.requireString("expenseId")
            ExpenseDetailRoute(
                tripId = tripId,
                expenseId = expenseId,
                onBack = { navController.popBackStack() },
                onEdit = { navController.navigate(Routes.expenseForm(tripId, expenseId = expenseId)) }
            )
        }
        composable(Routes.MEMBERS, arguments = listOf(stringArg("tripId"))) { entry ->
            val tripId = entry.requireString("tripId")
            MembersRoute(
                tripId = tripId,
                onBack = { navController.popBackStack() },
                onOpenMember = { navController.navigate(Routes.memberDetail(tripId, it)) },
                onOpenSettleUp = { navController.navigate(Routes.settleUp(tripId, it)) },
                onEditTrip = { navController.navigate(Routes.editTrip(tripId)) }
            )
        }
        composable(Routes.MEMBER_DETAIL, arguments = listOf(stringArg("tripId"), stringArg("memberId"))) { entry ->
            val tripId = entry.requireString("tripId")
            MemberDetailRoute(
                tripId = tripId,
                memberId = entry.requireString("memberId"),
                onBack = { navController.popBackStack() },
                onOpenExpense = { navController.navigate(Routes.expenseDetail(tripId, it)) },
                onOpenSettleUp = { navController.navigate(Routes.settleUp(tripId, it)) }
            )
        }
        composable(Routes.SETTLE_UP, arguments = listOf(stringArg("tripId"), optionalStringArg("memberId"))) { entry ->
            SettleUpRoute(
                tripId = entry.requireString("tripId"),
                focusMemberId = entry.arguments?.getString("memberId")?.ifBlank { null },
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.REQUESTS, arguments = listOf(stringArg("tripId"))) { entry ->
            val tripId = entry.requireString("tripId")
            RequestInboxRoute(
                tripId = tripId,
                onBack = { navController.popBackStack() },
                onReview = { requestId -> navController.navigate(Routes.expenseForm(tripId, requestId = requestId)) }
            )
        }
        composable(Routes.ACTIVITY, arguments = listOf(stringArg("tripId"))) { entry ->
            val tripId = entry.requireString("tripId")
            ActivityRoute(
                tripId = tripId,
                onBack = { navController.popBackStack() },
                onOpenExpense = { navController.navigate(Routes.expenseDetail(tripId, it)) }
            )
        }
        composable(Routes.STATS, arguments = listOf(stringArg("tripId"))) { entry ->
            TripStatsRoute(
                tripId = entry.requireString("tripId"),
                onBack = { navController.popBackStack() }
            )
        }
    }

    // Joining from a deep link or pasted link; sits above every screen.
    JoinInviteHost(
        token = pendingInviteToken,
        onConsumed = onInviteConsumed,
        onJoined = { tripId -> navController.navigate(Routes.dashboard(tripId)) { launchSingleTop = true } }
    )
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch(): Boolean =
    initialState.destination.route in Routes.tabRoutes && targetState.destination.route in Routes.tabRoutes

/**
 * Remembers which way the last tab-to-tab switch went (+1 = towards the end), so the new page's
 * content can slide in from that side. 0 for anything else (first launch, back from a detail).
 * Plain fields: [update] is idempotent and only read when a page first composes.
 */
private class TabMotion {
    private var lastIndex = -2
    var direction = 0
        private set

    fun update(tabIndex: Int) {
        if (tabIndex == lastIndex) return
        direction = if (tabIndex >= 0 && lastIndex >= 0) Integer.signum(tabIndex - lastIndex) else 0
        lastIndex = tabIndex
    }
}

/** A top-level tab page: its GlassScaffold slides the content (not the bars) in on a tab switch. */
@Composable
private fun TabPage(
    scope: AnimatedVisibilityScope,
    direction: Int,
    reducedMotion: Boolean,
    content: @Composable () -> Unit
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val sign = if (rtl) -direction else direction
    val enter = if (direction == 0 || reducedMotion) {
        EnterTransition.None
    } else {
        slideInHorizontally(Motion.move()) { fullWidth -> sign * fullWidth / 10 }
    }
    CompositionLocalProvider(
        LocalGlassPageTransition provides GlassPageTransition(scope, enter),
        content = content
    )
}

private fun stringArg(name: String) = navArgument(name) { type = NavType.StringType }

private fun optionalStringArg(name: String) = navArgument(name) {
    type = NavType.StringType
    nullable = true
    defaultValue = null
}

private fun androidx.navigation.NavBackStackEntry.requireString(name: String): String =
    arguments?.getString(name).orEmpty()
