package com.example.footballpredict.ui.navigation

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.footballpredict.R
import com.example.footballpredict.data.settings.AppStrings
import com.example.footballpredict.ui.picks.MyPicksScreen
import com.example.footballpredict.ui.picks.MyPicksViewModel
import com.example.footballpredict.ui.predictions.PredictionsScreen
import com.example.footballpredict.ui.predictions.PredictionsViewModel
import com.example.footballpredict.ui.settings.SettingsScreen
import com.example.footballpredict.ui.standings.StandingsScreen
import com.example.footballpredict.ui.standings.StandingsViewModel
import kotlinx.coroutines.launch

object Routes {
    const val MATCHES = "matches"
    const val MY_PICKS = "my_picks"
    const val STANDINGS = "standings"
    const val SETTINGS = "settings"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    val startDestination = Routes.MATCHES
    val navBackStackEntry by navController.currentBackStackEntryAsState()

    val currentRoute = navBackStackEntry?.destination?.route ?: startDestination
    val showNavElements = true

    val currentScreenTitle = when (currentRoute) {
        Routes.MATCHES -> AppStrings.get("matches")
        Routes.MY_PICKS -> AppStrings.get("all_picks")
        Routes.STANDINGS -> AppStrings.get("live_table")
        Routes.SETTINGS -> AppStrings.get("settings")
        else -> AppStrings.get("app_title")
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        if (drawerState.isOpen) {
            drawerState.snapTo(DrawerValue.Closed)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = showNavElements,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surface
            ) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(280.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = AppStrings.get("app_title"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        HorizontalDivider()

                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.SportsSoccer, contentDescription = null) },
                            label = { Text(AppStrings.get("matches")) },
                            selected = currentRoute == Routes.MATCHES,
                            onClick = {
                                coroutineScope.launch { drawerState.close() }
                                if (currentRoute != Routes.MATCHES) {
                                    navController.navigate(Routes.MATCHES) {
                                        popUpTo(Routes.MATCHES) { inclusive = true }
                                    }
                                }
                            }
                        )

                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.List, contentDescription = null) },
                            label = { Text(AppStrings.get("all_picks")) },
                            selected = currentRoute == Routes.MY_PICKS,
                            onClick = {
                                coroutineScope.launch { drawerState.close() }
                                if (currentRoute != Routes.MY_PICKS) {
                                    navController.navigate(Routes.MY_PICKS)
                                }
                            }
                        )

                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.BarChart, contentDescription = null) },
                            label = { Text(AppStrings.get("live_table")) },
                            selected = currentRoute == Routes.STANDINGS,
                            onClick = {
                                coroutineScope.launch { drawerState.close() }
                                if (currentRoute != Routes.STANDINGS) {
                                    navController.navigate(Routes.STANDINGS)
                                }
                            }
                        )

                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                            label = { Text(AppStrings.get("settings")) },
                            selected = currentRoute == Routes.SETTINGS,
                            onClick = {
                                coroutineScope.launch { drawerState.close() }
                                if (currentRoute != Routes.SETTINGS) {
                                    navController.navigate(Routes.SETTINGS)
                                }
                            }
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        HorizontalDivider()

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.fn_dev_logo),
                                contentDescription = "FN_coding Logo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                            )
                            Text(
                                text = "FN_coding",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
            }
        }
    ) {
        Scaffold(
            topBar = {
                if (showNavElements) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        modifier = Modifier.testTag("app_compact_top_bar")
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .windowInsetsPadding(WindowInsets.statusBars)
                                    .height(52.dp)
                                    .padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = { coroutineScope.launch { drawerState.open() } },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Menu,
                                        contentDescription = AppStrings.get("nav_menu"),
                                        tint = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    text = currentScreenTitle,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                            }
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
            },
            bottomBar = {
                if (showNavElements) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        modifier = Modifier.testTag("app_compact_bottom_bar")
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                            )
                            val navItems = listOf(
                                Triple(Routes.MATCHES, AppStrings.get("matches"), Icons.Default.SportsSoccer),
                                Triple(Routes.MY_PICKS, AppStrings.get("all_picks"), Icons.Default.List),
                                Triple(Routes.STANDINGS, AppStrings.get("live_table"), Icons.Default.BarChart),
                                Triple(Routes.SETTINGS, AppStrings.get("settings"), Icons.Default.Settings)
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .windowInsetsPadding(WindowInsets.navigationBars)
                                    .height(60.dp)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                navItems.forEach { (route, label, icon) ->
                                    val selected = currentRoute == route
                                    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    Surface(
                                        onClick = {
                                            if (currentRoute != route) {
                                                if (route == Routes.MATCHES) {
                                                    navController.navigate(Routes.MATCHES) {
                                                        popUpTo(Routes.MATCHES) { inclusive = true }
                                                    }
                                                } else {
                                                    navController.navigate(route)
                                                }
                                            }
                                        },
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .padding(horizontal = 3.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxSize(),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(19.dp))
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = tint,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                composable(Routes.MATCHES) {
                    val predictionsViewModel: PredictionsViewModel = viewModel()
                    PredictionsScreen(
                        viewModel = predictionsViewModel,
                        onNavigateToStandings = {
                            navController.navigate(Routes.STANDINGS)
                        }
                    )
                }
                composable(Routes.MY_PICKS) {
                    val myPicksViewModel: MyPicksViewModel = viewModel()
                    MyPicksScreen(
                        viewModel = myPicksViewModel,
                        onNavigateToMatches = {
                            navController.navigate(Routes.MATCHES) {
                                popUpTo(Routes.MATCHES) { inclusive = true }
                            }
                        }
                    )
                }
                composable(Routes.STANDINGS) {
                    val standingsViewModel: StandingsViewModel = viewModel()
                    StandingsScreen(viewModel = standingsViewModel)
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen()
                }
            }
        }
    }
}
