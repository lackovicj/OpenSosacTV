package io.github.lackovicj.opensosactv.ui.screens

import io.github.lackovicj.opensosactv.api.SUBTITLE_LANGUAGES
import io.github.lackovicj.opensosactv.api.subtitleLanguageName

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.lackovicj.opensosactv.BuildConfig
import io.github.lackovicj.opensosactv.api.StreamujAccount
import io.github.lackovicj.opensosactv.data.Session
import io.github.lackovicj.opensosactv.ui.Ink2
import io.github.lackovicj.opensosactv.ui.Ink3
import io.github.lackovicj.opensosactv.ui.LocalApp
import io.github.lackovicj.opensosactv.ui.LocalNav
import io.github.lackovicj.opensosactv.ui.Route
import io.github.lackovicj.opensosactv.ui.components.Chip
import io.github.lackovicj.opensosactv.ui.components.ContentStart
import io.github.lackovicj.opensosactv.ui.components.rememberFocus

@Composable
fun ProfileScreen() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val session = app.session
    val prefs = app.preferences
    var account by remember(session) { mutableStateOf<StreamujAccount?>(null) }
    LaunchedEffect(session) {
        if (session.streamuj != null) account = runCatching { app.streamuj.checkUser() }.getOrNull()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = ContentStart, top = 28.dp, end = 40.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Profil", style = MaterialTheme.typography.headlineMedium)

        Section("Účty")
        Text("Sosáč: " + (session.sosac?.username ?: "nepřihlášeno"), style = MaterialTheme.typography.bodyLarge)
        val streamLine = when {
            session.streamuj == null -> "nepřipojeno, videa se nepřehrají"
            account == null -> session.streamuj.username
            account!!.vip -> "${session.streamuj.username} · VIP" + (account!!.vipUntil?.let { " do $it" } ?: "")
            else -> "${session.streamuj.username} · bez VIP, přehraje se jen ukázka"
        }
        Text("Streamuj.tv: $streamLine", style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 6.dp)) {
            Button(onClick = { nav.push(Route.Login) }, modifier = Modifier.rememberFocus("accounts", isDefault = true)) {
                Text(if (session.sosac == null && session.streamuj == null) "Přihlásit" else "Změnit účty")
            }
            if (session.sosac != null || session.streamuj != null) {
                OutlinedButton(onClick = { app.saveSession(Session(null, null)) }) { Text("Odhlásit") }
            }
        }

        Section("Přehrávání")
        Label("Jazyk zvuku")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (lang in listOf("CZ", "SK", "EN")) {
                Chip(lang, selected = prefs.languages.firstOrNull() == lang, onClick = {
                    app.savePreferences(prefs.copy(languages = listOf(lang) + prefs.languages.filter { it != lang }))
                })
            }
        }
        Label("Kvalita")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((id, label) in listOf("UHD" to "4K", "FHD" to "Full HD", "HD" to "HD", "SD" to "SD")) {
                Chip(label, selected = prefs.quality == id, onClick = { app.savePreferences(prefs.copy(quality = id)) })
            }
        }
        Label("Titulky automaticky u cizího zvuku")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Chip("Zapnuto", selected = prefs.autoSubtitles, onClick = { app.savePreferences(prefs.copy(autoSubtitles = true)) })
            Chip("Vypnuto", selected = !prefs.autoSubtitles, onClick = { app.savePreferences(prefs.copy(autoSubtitles = false)) })
        }
        Label("Jazyk titulků")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (code in SUBTITLE_LANGUAGES) {
                Chip(subtitleLanguageName(code), selected = prefs.subtitleLanguage == code, onClick = {
                    app.savePreferences(prefs.copy(subtitleLanguage = code))
                })
            }
        }

        Text("OpenSosacTV ${BuildConfig.VERSION_NAME} · neoficiální klient pro Sosáč a Streamuj.tv", style = MaterialTheme.typography.bodySmall, color = Ink3, modifier = Modifier.padding(top = 28.dp))
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 18.dp))
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = Ink2, modifier = Modifier.padding(top = 6.dp))
}
