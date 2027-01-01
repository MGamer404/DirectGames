package com.directgames.ui

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.directgames.MainActivity
import com.directgames.core.GameEntry
import com.directgames.core.Mods
import com.directgames.core.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Beside "Mods" in a game's options. */
@Composable
internal fun modsSay(game: GameEntry): String {
    val all by produceState<List<Mods.Switch>?>(null, game.exe) { value = withContext(Dispatchers.IO) { runCatching { Mods.switches(File(game.exe)) }.getOrDefault(emptyList()) } }
    val l = all ?: return ""
    return if (l.isEmpty()) "None" else if (l.none { it.on }) "Off" else Words.of("{#} found", "${l.size}")
}

private class ModsSeen(val switches: List<Mods.Switch>, val added: List<Mods.Added>)

/** Every mod file with a switch, and the mods that were brought in here. [files]: asks for access to the storage first. */
@Composable
internal fun ModsSheet(activity: MainActivity, game: GameEntry, onClose: () -> Unit, files: (() -> Unit) -> Unit) {
    val exe = remember(game.exe) { File(game.exe) }
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var seen by remember { mutableStateOf<ModsSeen?>(null) }
    LaunchedEffect(version) { seen = withContext(Dispatchers.IO) { ModsSeen(runCatching { Mods.switches(exe) }.getOrDefault(emptyList()), runCatching { Mods.added(exe) }.getOrDefault(emptyList())) } }
    var busy by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var out by remember { mutableStateOf<Mods.Added?>(null) }
    fun run(title: String?, what: () -> Unit) {
        if (busy != null) return
        busy = title ?: ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching(what) }
            busy = null; version++
            r.onFailure { Toast.makeText(activity, Words.of(it.message ?: "That did not work"), Toast.LENGTH_LONG).show() }
        }
    }
    val going = busy
    val leaving = out
    when {
        !going.isNullOrEmpty() -> Sheet(going, {}) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
        picking -> FilePicker("Add a mod", { picking = false }, folder = false, accept = { it.extension.lowercase() in Mods.kinds }) { f -> picking = false; run("Adding the mod") { Mods.add(exe, f) } }
        leaving != null -> Sheet(Words.of("Remove {}?", leaving.name), { out = null }, bottom = {
            PillButton("Keep") { out = null }
            PillButton("Remove", main = true) { out = null; run("Removing the mod") { Mods.remove(exe, leaving) } }
        }) { if (leaving.had.isNotEmpty()) Text("The game's own files come back.", Modifier.padding(12.dp), color = Color.White) }
        else -> Sheet("Mods", onClose, part = seen != null, bottom = { PillButton("Add", main = true) { files { picking = true } } }) {
            val s = seen ?: return@Sheet
            if (s.switches.isNotEmpty()) {
                val on = s.switches.any { it.on }
                Line("Use mods", if (on) "On" else "Off") { run(null) { Mods.turnAll(exe, !on) } }
                for (x in s.switches) Line(x.name, if (x.on) "On" else "Off", chosen = x.on, id = x.file.path) { run(null) { Mods.turn(x, !x.on) } }
            } else if (s.added.isEmpty()) {
                Text("No mods found", Modifier.padding(start = 12.dp, top = 12.dp), color = Color.White)
                Text("Put their files into the game's folder, or tap Add.", Modifier.padding(horizontal = 12.dp), color = Color.White)
                Name(place(activity, exe.parentFile), Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            if (s.added.isNotEmpty()) { Heading("Added"); for (a in s.added) Line(a.name, id = "${a.files.hashCode()} ${a.name}") { out = a } }
        }
    }
}

/** A folder as people know it: the storage's name and what follows. */
private fun place(activity: MainActivity, dir: File?): String {
    val d = dir ?: return ""
    val s = storages(activity).filter { d.path == it.dir.path || d.path.startsWith(it.dir.path + "/") }.maxByOrNull { it.dir.path.length } ?: return d.path
    return (listOf(Words.of(s.name)) + d.path.removePrefix(s.dir.path).split('/').filter { it.isNotEmpty() }).joinToString(" / ")
}
