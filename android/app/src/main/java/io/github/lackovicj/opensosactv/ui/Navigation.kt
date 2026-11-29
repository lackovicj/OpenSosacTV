package io.github.lackovicj.opensosactv.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.lackovicj.opensosactv.api.MediaItem
import io.github.lackovicj.opensosactv.data.AppModel

enum class Tab(val label: String, val icon: ImageVector) {
    Search("Hledat", Icons.Filled.Search),
    Home("Domů", Icons.Filled.Home),
    Movies("Filmy", Icons.Filled.Star),
    Serials("Seriály", Icons.AutoMirrored.Filled.List),
    MyList("Můj seznam", Icons.Filled.Favorite),
    Profile("Profil", Icons.Filled.Person),
}

sealed interface Route {
    val id: String

    data class Detail(val item: MediaItem) : Route {
        override val id get() = "detail-${item.key}"
    }

    data class Play(val item: MediaItem, val fromStart: Boolean = false) : Route {
        override val id get() = "play-${item.key}"
    }

    data object Login : Route {
        override val id get() = "login"
    }
}

/**
 * Kam se vrátit fokusem, když se obrazovka znovu objeví (návrat z detailu
 * nebo přehrávače). Karty se podle klíče samy přihlásí o fokus.
 */
class FocusMemory {
    var lastKey: String? = null
    var restorePending = true
}

/** Záložka v bočním menu a nad ní zásobník obrazovek (detail, přehrávač, přihlášení). */
class Navigator {
    var tab by mutableStateOf(Tab.Home)
        private set
    val stack = mutableStateListOf<Route>()
    private val memories = HashMap<String, FocusMemory>()

    val top: Route? get() = stack.lastOrNull()

    fun memory(screen: String): FocusMemory = memories.getOrPut(screen) { FocusMemory() }

    fun selectTab(t: Tab) {
        tab = t
        memory("tab-${t.name}").restorePending = true
    }

    fun push(r: Route) {
        stack.add(r)
    }

    fun pop() {
        val removed = stack.removeLastOrNull() ?: return
        memories.remove(removed.id)
        // Obrazovka pod ní (nebo záložka) si znovu vezme fokus.
        val below = stack.lastOrNull()?.id ?: "tab-${tab.name}"
        memory(below).restorePending = true
    }

    fun replace(r: Route) {
        stack.removeLastOrNull()?.let { memories.remove(it.id) }
        stack.add(r)
    }
}

val LocalApp = staticCompositionLocalOf<AppModel> { error("AppModel chybí") }
val LocalNav = staticCompositionLocalOf<Navigator> { error("Navigator chybí") }
val LocalFocusMemory = staticCompositionLocalOf { FocusMemory() }
