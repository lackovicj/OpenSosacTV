package io.github.lackovicj.opensosactv.ui

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.Icon
import androidx.tv.material3.ModalNavigationDrawer
import androidx.tv.material3.NavigationDrawerItem
import androidx.tv.material3.Text
import androidx.tv.material3.rememberDrawerState
import io.github.lackovicj.opensosactv.api.Kind
import io.github.lackovicj.opensosactv.data.AppModel
import io.github.lackovicj.opensosactv.ui.screens.BrowseScreen
import io.github.lackovicj.opensosactv.ui.screens.DetailScreen
import io.github.lackovicj.opensosactv.ui.screens.LoginScreen
import io.github.lackovicj.opensosactv.ui.screens.PlayerScreen
import io.github.lackovicj.opensosactv.ui.screens.ProfileScreen
import io.github.lackovicj.opensosactv.ui.screens.RowsScreen
import io.github.lackovicj.opensosactv.ui.screens.SearchScreen
import io.github.lackovicj.opensosactv.ui.screens.homeRows
import io.github.lackovicj.opensosactv.ui.screens.myListRows

@Composable
fun App(model: AppModel) {
    val nav = remember { Navigator() }
    LaunchedEffect(Unit) {
        model.refreshSettings()
        model.loadQueue()
        if (!model.isLoggedIn && !model.onboarded) nav.push(Route.Login)
    }
    CompositionLocalProvider(LocalApp provides model, LocalNav provides nav) {
        // Stav obrazovek pod vrchní (posun seznamů, vybraná série) přežije
        // otevření přehrávače, takže po návratu jde fokus na stejnou kartu.
        val states = rememberSaveableStateHolder()
        val known = remember { mutableSetOf<String>() }
        Box(Modifier.fillMaxSize().background(Bg)) {
            val top = nav.top
            val id = top?.id ?: "root"
            known += id
            states.SaveableStateProvider(id) {
                if (top == null) {
                    Root(nav)
                } else {
                    CompositionLocalProvider(LocalFocusMemory provides nav.memory(top.id)) {
                        when (top) {
                            is Route.Detail -> DetailScreen(top.item)
                            is Route.Play -> PlayerScreen(top)
                            is Route.Login -> LoginScreen()
                        }
                    }
                }
            }
        }
        LaunchedEffect(nav.stack.size, nav.top) {
            val live = nav.stack.map { it.id }.toSet() + "root"
            known.filter { it !in live }.forEach {
                known.remove(it)
                states.removeState(it)
            }
        }
    }
}

/** Boční menu jako na Netflixu: sbalené ikony vlevo, při fokusu se rozbalí. */
@Composable
private fun Root(nav: Navigator) {
    val app = LocalApp.current
    val activity = LocalContext.current as? Activity
    val holder = rememberSaveableStateHolder()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val drawerFocus = remember { FocusRequester() }
    var inDrawer by remember { mutableStateOf(false) }

    var exitArmedAt by remember { mutableLongStateOf(0L) }

    // Zpět: z obsahu do menu, z menu na Domů, z Domů pryč z aplikace, ale
    // jen na druhé stisknutí (jedno omylem aplikaci nezavře).
    BackHandler {
        val now = System.currentTimeMillis()
        when {
            !inDrawer -> runCatching { drawerFocus.requestFocus() }
            nav.tab != Tab.Home -> nav.selectTab(Tab.Home)
            now - exitArmedAt < 2500 -> activity?.finish()
            else -> {
                exitArmedAt = now
                activity?.let { Toast.makeText(it, "Pro ukončení stiskni Zpět ještě jednou", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        scrimBrush = Brush.horizontalGradient(listOf(Color(0xF0050505), Color.Transparent)),
        drawerContent = {
            Column(
                Modifier
                    .fillMaxHeight()
                    .padding(horizontal = 12.dp, vertical = 24.dp)
                    .selectableGroup()
                    .onFocusChanged { inDrawer = it.hasFocus },
                verticalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.CenterVertically),
            ) {
                for (tab in Tab.entries) {
                    val selected = nav.tab == tab
                    NavigationDrawerItem(
                        selected = selected,
                        onClick = { nav.selectTab(tab) },
                        leadingContent = { Icon(tab.icon, contentDescription = null) },
                        modifier = if (selected) Modifier.focusRequester(drawerFocus) else Modifier,
                    ) { Text(tab.label) }
                }
            }
        },
    ) {
        Box(Modifier.fillMaxSize()) {
            val tab = nav.tab
            CompositionLocalProvider(LocalFocusMemory provides nav.memory("tab-${tab.name}")) {
                holder.SaveableStateProvider(tab.name) {
                    when (tab) {
                        Tab.Home -> RowsScreen("home", homeRows(app.settings.currentTopic, app.isLoggedIn), "Nepodařilo se načíst katalog.")
                        Tab.Movies -> BrowseScreen(Kind.Movie)
                        Tab.Serials -> BrowseScreen(Kind.Serial)
                        Tab.MyList -> if (app.isLoggedIn) {
                            RowsScreen("my", myListRows, "Tvůj seznam je zatím prázdný.")
                        } else {
                            ProfileScreen()
                        }
                        Tab.Search -> SearchScreen()
                        Tab.Profile -> ProfileScreen()
                    }
                }
            }
        }
    }
}
