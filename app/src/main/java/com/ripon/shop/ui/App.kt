package com.ripon.shop.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import kotlinx.coroutines.launch

private val light = lightColorScheme(primary = Color(0xFF00695C), secondary = Color(0xFF3949AB), primaryContainer = Color(0xFFB2DFDB), secondaryContainer = Color(0xFFD7E8E5))
private val dark = darkColorScheme(primary = Color(0xFF80CBC4), secondary = Color(0xFF9FA8DA), primaryContainer = Color(0xFF004D40))

fun NavHostController.go(route: String) = navigate(route) { launchSingleTop = true }

@Composable
fun ShopApp(vm: Vm = viewModel()) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val data by vm.data.collectAsStateWithLifecycle()
    val useDark = when (prefs.theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val nav = rememberNavController()
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        vm.message.collect { m ->
            if (m != null) {
                vm.message.value = null
                snack.currentSnackbarData?.dismiss()
                launch { snack.showSnackbar(m) }
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS) }

    MaterialTheme(colorScheme = if (useDark) dark else light) {
        val tabs = listOf(
            Triple("home", "হোম", Icons.Default.Home),
            Triple("docs/SALE", "বিক্রয়", Icons.Default.ShoppingCart),
            Triple("accounts", "হিসাব", Icons.Default.AccountBalanceWallet),
            Triple("stock", "স্টক", Icons.Default.Inventory2),
            Triple("settings", "সেটিংস", Icons.Default.Settings),
        )
        Scaffold(
            snackbarHost = { SnackbarHost(snack) },
            bottomBar = {
                if (route?.startsWith("editor") != true) NavigationBar {
                    tabs.forEach { (target, label, icon) ->
                        val entry = nav.currentBackStackEntry
                        val current = if (route == "docs/{type}") "docs/${entry?.arguments?.getString("type")}" else route
                        NavigationBarItem(current == target, {
                            nav.navigate(target) { popUpTo("home"); launchSingleTop = true }
                        }, { Icon(icon, label) }, label = { Text(label) })
                    }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                if (!data.loaded) CircularProgressIndicator(Modifier.align(Alignment.Center))
                else NavHost(nav, "home") {
                    val back: () -> Unit = { nav.popBackStack() }
                    composable("home") { Home(vm, data, prefs, nav) }
                    composable("docs/{type}") { e -> DocList(data, e.arguments?.getString("type") ?: "SALE", nav) }
                    composable("editor/{type}/{id}") { e ->
                        DocEditor(vm, data, prefs, e.arguments?.getString("type") ?: "SALE", e.arguments?.getString("id")?.toLong() ?: 0, nav)
                    }
                    composable("doc/{id}") { e -> DocDetail(vm, data, prefs, e.arguments?.getString("id")?.toLong() ?: 0, nav) }
                    composable("stock") { Stock(vm, data, nav) }
                    composable("product/{id}") { e -> ProductDetail(vm, data, e.arguments?.getString("id")?.toLong() ?: 0, back) }
                    composable("accounts") { Accounts(data, nav) }
                    composable("cashbook") { Cashbook(vm, data, prefs, back) }
                    composable("expenses") { Expenses(vm, data, prefs, false, back) }
                    composable("expenses/new") { Expenses(vm, data, prefs, true, back) }
                    composable("parties/{type}") { e -> Parties(vm, data, e.arguments?.getString("type") ?: "C", false, nav) }
                    composable("due/{type}") { e -> Parties(vm, data, e.arguments?.getString("type") ?: "C", true, nav) }
                    composable("party/{id}") { e -> PartyLedger(vm, data, prefs, e.arguments?.getString("id")?.toLong() ?: 0, nav) }
                    composable("reports") { Reports(vm, data, prefs, back) }
                    composable("settings") { SettingsScreen(vm, data, prefs) }
                }
            }
        }
    }
}
