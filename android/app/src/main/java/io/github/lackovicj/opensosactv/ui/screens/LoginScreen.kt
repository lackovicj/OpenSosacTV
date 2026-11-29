package io.github.lackovicj.opensosactv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.lackovicj.opensosactv.api.ApiException
import io.github.lackovicj.opensosactv.api.Credentials
import io.github.lackovicj.opensosactv.api.SosacApi
import io.github.lackovicj.opensosactv.api.StreamujApi
import io.github.lackovicj.opensosactv.api.sosacPasswordHash
import io.github.lackovicj.opensosactv.api.streamujPasswordHash
import io.github.lackovicj.opensosactv.data.Session
import io.github.lackovicj.opensosactv.ui.Accent
import io.github.lackovicj.opensosactv.ui.Ink2
import io.github.lackovicj.opensosactv.ui.LocalApp
import io.github.lackovicj.opensosactv.ui.LocalNav
import io.github.lackovicj.opensosactv.ui.components.Spinner
import io.github.lackovicj.opensosactv.ui.components.TvTextField
import kotlinx.coroutines.launch

/** Účet Sosáč (katalog, rozkoukané, Chci vidět) a Streamuj.tv (přehrávání). */
@Composable
fun LoginScreen() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val current = app.session
    var sosacUser by remember { mutableStateOf(current.sosac?.username.orEmpty()) }
    var sosacPass by remember { mutableStateOf("") }
    var streamUser by remember { mutableStateOf(current.streamuj?.username.orEmpty()) }
    var streamPass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }

    fun close() {
        app.onboarded = true
        nav.pop()
    }

    BackHandler(enabled = !busy) { close() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }

    fun submit() {
        if (busy) return
        error = null
        busy = true
        scope.launch {
            try {
                val sosac = credentials(sosacUser, sosacPass, current.sosac) { u, p -> sosacPasswordHash(u, p) }
                val streamuj = credentials(streamUser, streamPass, current.streamuj) { _, p -> streamujPasswordHash(p) }
                if (sosac != null) {
                    try {
                        SosacApi(app.settings.sosacDomain, sosac).verify()
                    } catch (e: ApiException) {
                        throw IllegalStateException(if (e.kind == ApiException.Kind.Unauthorized) "Špatné jméno nebo heslo k Sosáči." else "Sosáč: ${e.message}")
                    }
                }
                if (streamuj != null) {
                    val account = StreamujApi(app.settings.streamingProvider, streamuj).checkUser()
                    if (!account.valid) throw IllegalStateException(account.message ?: "Špatné jméno nebo heslo ke Streamuj.tv.")
                }
                app.saveSession(Session(sosac, streamuj))
                app.loadQueue()
                close()
            } catch (e: Exception) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(520.dp).verticalScroll(rememberScrollState()).padding(vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Přihlášení", style = MaterialTheme.typography.headlineMedium)
            Text("Účet Sosáč: katalog, rozkoukané a Chci vidět.", style = MaterialTheme.typography.bodyMedium, color = Ink2, modifier = Modifier.padding(top = 8.dp))
            TvTextField(sosacUser, { sosacUser = it }, "Jméno Sosáč", Modifier.focusRequester(first))
            TvTextField(sosacPass, { sosacPass = it }, if (current.sosac != null) "Heslo Sosáč (beze změny)" else "Heslo Sosáč", password = true)
            Text("Účet Streamuj.tv: přehrávání (celé filmy s VIP).", style = MaterialTheme.typography.bodyMedium, color = Ink2, modifier = Modifier.padding(top = 12.dp))
            TvTextField(streamUser, { streamUser = it }, "Jméno Streamuj")
            TvTextField(
                streamPass,
                { streamPass = it },
                if (current.streamuj != null) "Heslo Streamuj (beze změny)" else "Heslo Streamuj",
                password = true,
                imeAction = ImeAction.Done,
                onImeAction = ::submit,
            )
            error?.let { Text(it, color = Accent, style = MaterialTheme.typography.bodyMedium) }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                Button(onClick = ::submit, enabled = !busy) { Text("Přihlásit") }
                OutlinedButton(onClick = ::close, enabled = !busy) { Text(if (app.isLoggedIn) "Zrušit" else "Přeskočit") }
                if (busy) Spinner(size = 28.dp)
            }
            Text("Hesla se neukládají, v zařízení zůstává jen jejich otisk.", style = MaterialTheme.typography.bodySmall, color = Ink2, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** Prázdné jméno = bez účtu. Prázdné heslo u stejného jména = ponechat uložený otisk. */
private fun credentials(user: String, pass: String, existing: Credentials?, hash: (String, String) -> String): Credentials? {
    val u = user.trim()
    if (u.isEmpty()) return null
    if (pass.isNotEmpty()) return Credentials(u, hash(u, pass))
    if (existing != null && existing.username == u) return existing
    throw IllegalStateException("Zadej heslo pro účet $u.")
}
