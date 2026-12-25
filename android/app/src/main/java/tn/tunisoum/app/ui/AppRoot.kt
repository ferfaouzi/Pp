package tn.tunisoum.app.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import tn.tunisoum.app.R
import tn.tunisoum.app.ui.screens.*
import tn.tunisoum.app.ui.theme.TunisoumTheme
import tn.tunisoum.domain.*

/** Toutes les destinations, pour que les écrans ne construisent jamais de route eux-mêmes. */
class Nav(private val c: NavHostController) {
    fun back() { c.popBackStack() }
    fun listing(id: String) = c.navigate("listing/$id")
    fun publish(id: String? = null, kind: ListingKind? = null) = c.navigate("publish?" + listOfNotNull(id?.let { "id=$it" }, kind?.let { "kind=$it" }).joinToString("&"))
    fun published(id: String) = c.navigate("listing/$id") { popUpTo("publish?id={id}&kind={kind}") { inclusive = true } }
    fun radar(id: String? = null) = c.navigate("radar" + if (id != null) "?id=$id" else "")
    fun open(route: String) = c.navigate(route)
    /** Destination d'une notification ; l'onglet « Mon espace » se rejoint comme un onglet. */
    fun go(route: String) = if (route == "space") tab(route) else c.navigate(route) { launchSingleTop = true }
    fun negotiation(id: String) = c.navigate("negotiation/$id")
    fun conversation(id: String) = c.navigate("conversation/$id")
    fun order(id: String) = c.navigate("order/$id")
    fun seller(id: String) = c.navigate("seller/$id")
    fun login() = c.navigate("login") { launchSingleTop = true }
    fun tab(route: String) = c.navigate(route) { popUpTo(c.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }
}

private data class Tab(val route: String, val label: Int, val on: ImageVector, val off: ImageVector)
private val tabs = listOf(
    Tab("home", R.string.tab_home, Icons.Rounded.Home, Icons.Outlined.Home), Tab("explore", R.string.tab_explore, Icons.Rounded.Search, Icons.Outlined.Search),
    Tab("publish", R.string.tab_publish, Icons.Rounded.AddCircle, Icons.Rounded.AddCircle), Tab("messages", R.string.tab_messages, Icons.Rounded.Forum, Icons.Outlined.Forum),
    Tab("space", R.string.tab_space, Icons.Rounded.Person, Icons.Outlined.Person))

@Composable
fun AppRoot(vm: AppViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s = settings ?: return
    val rates by vm.rateTable.collectAsStateWithLifecycle()
    val second: (Long) -> String? = remember(rates, s.secondCurrency) { { m ->
        val code = s.secondCurrency; val t = rates
        if (code == null || t == null) null else CurrencyConverter.convert(t, Money.toDecimal(m), "TND", code)?.let { CurrencyConverter.format(it, code) }
    } }
    TunisoumTheme(s.theme) {
        val server by vm.server.collectAsStateWithLifecycle(); val catalog by vm.catalog.collectAsStateWithLifecycle()
        CompositionLocalProvider(LocalServer provides server, LocalCatalog provides catalog, LocalSecondPrice provides second) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                if (!s.onboarded) OnboardingScreen(s.theme, vm::setTheme) { vm.finishOnboarding() } else MainScaffold(vm)
            }
        }
    }
}

@Composable
private fun MainScaffold(vm: AppViewModel) {
    val controller = rememberNavController()
    val nav = remember(controller) { Nav(controller) }
    val entry by controller.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val online by vm.online.collectAsStateWithLifecycle()
    // Partagé par l'accueil et la recherche : les filtres survivent au changement d'onglet.
    val browse: BrowseViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel()
    val unread by vm.unread.collectAsStateWithLifecycle()
    val asked by vm.route.collectAsStateWithLifecycle()
    LaunchedEffect(asked) { asked?.let { vm.route.value = null; if (it == "space") nav.tab(it) else controller.navigate(it) { launchSingleTop = true } } }
    val tabRoutes = remember { tabs.map { it.route } }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (route in tabRoutes) Column {
                if (!online) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.inverseSurface).padding(horizontal = 16.dp, vertical = 7.dp), Arrangement.Center, Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CloudOff, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.inverseOnSurface); Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.offline_banner), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.inverseOnSurface)
                }
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    tabs.forEach { t ->
                        val selected = route == t.route
                        NavigationBarItem(selected, { if (t.route == "publish") nav.publish() else nav.tab(t.route) }, {
                            BadgedBox({ if (t.route == "messages" && unread > 0) Badge { Text("$unread") } }) { Icon(if (selected) t.on else t.off, null, if (t.route == "publish") Modifier.size(34.dp) else Modifier, tint = if (t.route == "publish") MaterialTheme.colorScheme.tertiary else LocalContentColor.current) }
                        }, label = { Text(stringResource(t.label), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall) })
                    }
                }
            }
        },
    ) { pad ->
        val id = listOf(navArgument("id") { type = NavType.StringType })
        val optId = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null }, navArgument("kind") { type = NavType.StringType; nullable = true; defaultValue = null })
        NavHost(controller, "home", Modifier.padding(pad).consumeWindowInsets(pad), enterTransition = { fadeIn(tween(160)) }, exitTransition = { ExitTransition.None }, popEnterTransition = { EnterTransition.None }, popExitTransition = { fadeOut(tween(160)) }) {
            composable("home") { HomeScreen(browse, vm, nav) }
            composable("explore") { ExploreScreen(browse, nav) }
            composable("categories") { CategoriesScreen(browse, nav) }
            composable("messages") { MessagesScreen(nav) }
            composable("space") { SpaceScreen(vm, nav) }
            composable("listing/{id}", id) { ListingScreen(nav) }
            composable("publish?id={id}&kind={kind}", optId) { PublishScreen(nav) }
            composable("radar?id={id}", optId.take(1)) { RadarScreen(nav) }
            composable("converter") { ConverterScreen(vm, nav) }
            composable("calculators") { CalculatorsScreen(nav) }
            composable("compare") { CompareScreen(browse, nav) }
            composable("favorites") { FavoritesScreen(browse, nav) }
            composable("mine") { MyListingsScreen(nav) }
            composable("profile") { ProfileScreen(vm, nav) }
            composable("settings") { SettingsScreen(vm, nav) }
            composable("policy") { PolicyScreen(nav) }
            composable("consultation") { ConsultationScreen(browse, nav) }
            composable("transport") { TransportScreen(browse, nav) }
            composable("login") { LoginScreen(vm, nav) }
            composable("password") { PasswordScreen(vm, nav) }
            composable("notifications") { NotificationsScreen(vm, nav) }
            composable("orders") { OrdersScreen(nav) }
            composable("order/{id}", id) { OrderScreen(it.arguments!!.getString("id")!!, nav) }
            composable("conversation/{id}", id) { ChatScreen(nav) }
            composable("seller/{id}", id) { SellerScreen(browse, nav) }
            composable("negotiation/{id}", id) { NegotiationScreen(it.arguments!!.getString("id")!!, nav) }
        }
    }
}
