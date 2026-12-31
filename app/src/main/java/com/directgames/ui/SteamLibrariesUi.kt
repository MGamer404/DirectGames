package com.directgames.ui

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.directgames.MainActivity
import com.directgames.core.Words
import com.directgames.stores.Downloads
import com.directgames.stores.SteamLibraries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/** The sheet of library folders is up, and how often the folders have changed: Home looks through them anew then. */
internal var steamLibraries by mutableStateOf(false)
internal var librariesChanged by mutableIntStateOf(0)

/** The folders: add one, choose where to install first, or take one off the list. */
@Composable
internal fun SteamLibrariesSheet(activity: MainActivity, onClose: () -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf(false) }
    val folders = remember(version) { SteamLibraries.folders() }
    val usual = remember(version) { SteamLibraries.usual }
    fun changed() { version++; librariesChanged++ }
    fun say(what: String) = Toast.makeText(activity, Words.of(what), Toast.LENGTH_LONG).show()
    if (picking) {
        FilePicker("Steam library folder", { picking = false }, folder = true, accept = { false }) { dir: File ->
            picking = false
            activity.lifecycleScope.launch(Dispatchers.Main) {
                val wrong = SteamLibraries.add(dir)
                if (wrong != null) say(wrong) else changed()
            }
        }
        return
    }
    Sheet("Steam library folders", onClose) {
        if (folders.isEmpty()) Text("Add the folder that holds your Steam games, or an empty one.", Modifier.padding(12.dp), color = Color.White)
        // A press makes it the one the installer points at first.
        for (f in folders) Line(f.path, if (f == usual) "Install here" else if (f.isDirectory) Words.of("{} free", Words.of(size(Downloads.free(f)))) else "Not there now", chosen = f == usual) {
            SteamLibraries.usual = if (f == usual) null else f; version++
        }
        Line("Add a folder") {
            if (Environment.isExternalStorageManager()) picking = true
            else activity.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${activity.packageName}")))
        }
        if (folders.isNotEmpty()) Fold("Remove a folder", "") {
            // Only the list forgets it; what lies in it stays.
            for (f in folders) Line(f.path, warn = true) { SteamLibraries.remove(f); changed() }
        }
    }
}
