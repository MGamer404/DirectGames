package com.directgames.ui

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.directgames.MainActivity
import com.directgames.core.GameEntry
import com.directgames.core.Words
import com.directgames.stores.Shelf
import com.directgames.stores.SteamAccounts
import com.directgames.stores.StoreId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The switcher is up; opened wherever Steam's account shows. */
internal var steamSwitcher by mutableStateOf(false)

/** Changes the account unless something holds on to it; [then] runs when it is done. */
private fun change(activity: MainActivity, what: () -> Unit, then: () -> Unit) {
    if (SteamAccounts.busy()) { Toast.makeText(activity, Words.of("Finish downloads and close games first"), Toast.LENGTH_LONG).show(); return }
    activity.lifecycleScope.launch {
        withContext(Dispatchers.IO) { runCatching(what) }
            // The list of games may take a while; nobody waits for it here.
            .onSuccess { activity.lifecycleScope.launch(Dispatchers.IO) { runCatching { Shelf.refresh(StoreId.STEAM) } }; then() }
            .onFailure { Toast.makeText(activity, it.message?.let { m -> Words.of(m) } ?: Words.of("That did not work"), Toast.LENGTH_LONG).show() }
    }
}

/** The kept accounts: switch with a press, add one, or forget one. */
@Composable
internal fun SteamAccountsSheet(activity: MainActivity, onClose: () -> Unit) {
    var again by remember { mutableIntStateOf(0) }
    val kept by produceState<Pair<List<SteamAccounts.Account>, String>?>(null, again) {
        value = withContext(Dispatchers.IO) { runCatching { SteamAccounts.list() to SteamAccounts.current() }.getOrDefault(emptyList<SteamAccounts.Account>() to "") }
    }
    // While another one signs in: who was in use before.
    var before by remember { mutableStateOf<String?>(null) }
    // An expired account that is to sign in again.
    var signIn by remember { mutableStateOf<SteamAccounts.Account?>(null) }
    signIn?.let { a ->
        SignInSheet(activity, StoreId.STEAM, { signIn = null }, prefill = a.login) {
            signIn = null; onClose()
            activity.lifecycleScope.launch(Dispatchers.IO) { Shelf.signedIn(StoreId.STEAM) }
        }
        return
    }
    before?.let { was ->
        SignInSheet(activity, StoreId.STEAM, { before = null; change(activity, { SteamAccounts.use(was.ifEmpty { null }) }) {} }) {
            before = null; onClose()
            activity.lifecycleScope.launch(Dispatchers.IO) { Shelf.signedIn(StoreId.STEAM) }
        }
        return
    }
    Sheet("Steam accounts", onClose) {
        val (accounts, current) = kept ?: run { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)); return@Sheet }
        for (a in accounts) if (a.expired) Line(a.name, "Sign in") { signIn = a }
        else Line(a.name, if (a.id == current) "In use" else null, chosen = a.id == current) {
            if (a.id != current) change(activity, { SteamAccounts.use(a.id) }, onClose)
        }
        Line("Add account") { change(activity, { SteamAccounts.use(null) }) { before = current } }
        if (accounts.isNotEmpty()) Fold("Remove an account", "") {
            for (a in accounts) Line(a.name, warn = true) { change(activity, { SteamAccounts.remove(a.id) }) { again++ } }
        }
    }
}

/** On the sign-in sheet, while nobody is signed in: the accounts that are kept. */
@Composable
internal fun KeptSteamAccounts(onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val kept by produceState(emptyList<SteamAccounts.Account>()) {
        value = withContext(Dispatchers.IO) { runCatching { if (SteamAccounts.current().isEmpty()) SteamAccounts.list().filter { !it.expired } else emptyList() }.getOrDefault(emptyList()) }
    }
    for (a in kept) Line(Words.of("Use {}", a.name)) {
        scope.launch { if (withContext(Dispatchers.IO) { runCatching { SteamAccounts.use(a.id) } }.isSuccess) onDone() }
    }
}

/** SteamLite is to start a game the account in use does not have; [owner]: another kept one that does, if any. */
@Composable
internal fun OtherAccountSheet(activity: MainActivity, game: GameEntry, owner: SteamAccounts.Account?, onClose: () -> Unit, play: () -> Unit) {
    Sheet(game.name, onClose) {
        Text(
            if (owner != null) Words.of("This game belongs to {}, another of your Steam accounts.", owner.name) else Words.of("None of your saved Steam accounts owns this game."),
            Modifier.padding(12.dp), color = Color.White,
        )
        if (owner != null) Line("Switch account and launch") { change(activity, { SteamAccounts.use(owner.id) }) { onClose(); play() } }
        Line("Launch anyway") { onClose(); play() }
    }
}
