package com.instackup.app

import android.app.Application
import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.instackup.app.data.ImportException
import com.instackup.app.data.Importer
import com.instackup.app.data.Progress
import com.instackup.app.data.Repo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Skin { INSTAGRAM, EXPRESSIVE }
enum class DarkMode { SYSTEM, LIGHT, DARK }

sealed interface Screen {
    data object Tabs : Screen
    data class Chat(val thread: Long, val jump: Int = 0, val highlight: String = "") : Screen
    data class ChatInfo(val thread: Long) : Screen
    data class ChatSearch(val thread: Long) : Screen
    data class Feed(val title: String, val types: List<String>, val startId: Long) : Screen
    data class Stories(val ids: List<Long>, val start: Int, val types: List<String>) : Screen
    data class Viewer(val media: List<String>, val index: Int) : Screen
    data class Items(val cat: String, val parent: Long = 0, val title: String? = null) : Screen
    data class People(val start: Int) : Screen
    data class Account(val username: String, val name: String) : Screen
    data object AllData : Screen
    data object Settings : Screen
}

class Entry(val id: Int, val screen: Screen)

class AppVm(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var skin by mutableStateOf(runCatching { Skin.valueOf(prefs.getString("skin", "")!!) }.getOrDefault(Skin.INSTAGRAM)); private set
    var dark by mutableStateOf(runCatching { DarkMode.valueOf(prefs.getString("dark", "")!!) }.getOrDefault(DarkMode.SYSTEM)); private set
    var dynamicColor by mutableStateOf(prefs.getBoolean("dynamic", false)); private set
    /** Affiche aussi les notifications du type « a aimé un message » dans les conversations. */
    var showLogs by mutableStateOf(prefs.getBoolean("logs", false)); private set

    var repo by mutableStateOf<Repo?>(null); private set
    var loading by mutableStateOf(true); private set
    var progress by mutableStateOf<Progress?>(null); private set
    var error by mutableStateOf<String?>(null)
    var justImported by mutableStateOf(false)
    private var job: Job? = null

    val stack = mutableStateListOf(Entry(0, Screen.Tabs))
    private var nextId = 1
    var tab by mutableStateOf(0)
    val audio = AudioPlayer(viewModelScope)

    init {
        viewModelScope.launch {
            repo = withContext(Dispatchers.IO) {
                val active = prefs.getString("dataset", null)
                // Nettoie les imports interrompus.
                root().listFiles()?.filter { it.name != active }?.forEach { it.deleteRecursively() }
                active?.let { runCatching { Repo(File(root(), it)) }.getOrNull() }
            }
            loading = false
        }
    }

    private fun root() = File(getApplication<Application>().filesDir, "datasets")

    fun chooseSkin(s: Skin) { skin = s; prefs.edit { putString("skin", s.name) } }
    fun chooseDark(d: DarkMode) { dark = d; prefs.edit { putString("dark", d.name) } }
    fun chooseDynamic(b: Boolean) { dynamicColor = b; prefs.edit { putBoolean("dynamic", b) } }
    fun chooseLogs(b: Boolean) { showLogs = b; prefs.edit { putBoolean("logs", b) } }

    fun open(s: Screen) { audio.pause(); stack.add(Entry(nextId++, s)) }
    fun back() { audio.pause(); if (stack.size > 1) stack.removeAt(stack.size - 1) }

    fun import(uris: List<Uri>) {
        if (uris.isEmpty() || job?.isActive == true) return
        error = null
        progress = Progress("Préparation…", null)
        job = viewModelScope.launch {
            val name = "d" + System.currentTimeMillis()
            val dir = File(root(), name)
            try {
                Importer(getApplication()) { p -> viewModelScope.launch { if (progress != null) progress = p } }.run(uris, dir)
                val fresh = withContext(Dispatchers.IO) { Repo(dir) }
                val old = repo
                // L'ancienne sauvegarde n'est remplacée qu'une fois la nouvelle complète.
                prefs.edit(commit = true) { putString("dataset", name) }
                stack.clear(); stack.add(Entry(nextId++, Screen.Tabs)); tab = 0
                repo = fresh
                justImported = true
                withContext(Dispatchers.IO) { old?.let { delay(500); it.close(); it.dir.deleteRecursively() } }
            } catch (e: CancellationException) {
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { dir.deleteRecursively() }
                throw e
            } catch (e: Exception) {
                android.util.Log.e("Instackup", "Import", e)
                withContext(Dispatchers.IO) { dir.deleteRecursively() }
                error = (e as? ImportException)?.message ?: "L'import a échoué : ${e.message ?: e.javaClass.simpleName}"
            } finally { progress = null }
        }
    }

    fun cancelImport() { job?.cancel() }

    fun deleteAll() {
        audio.stop()
        val old = repo ?: return
        prefs.edit { remove("dataset") }
        stack.clear(); stack.add(Entry(nextId++, Screen.Tabs)); tab = 0
        repo = null
        viewModelScope.launch(Dispatchers.IO) { delay(500); old.close(); old.dir.deleteRecursively() }
    }

    override fun onCleared() { audio.stop(); repo?.close() }
}

/** Un seul message vocal à la fois. */
class AudioPlayer(private val scope: CoroutineScope) {
    var current by mutableStateOf<String?>(null); private set
    var playing by mutableStateOf(false); private set
    var position by mutableFloatStateOf(0f); private set
    private var mp: MediaPlayer? = null
    private var ticker: Job? = null

    fun toggle(uri: String, file: File) {
        if (current == uri && mp != null) { if (playing) pause() else resume(); return }
        stop()
        runCatching {
            mp = MediaPlayer().apply {
                setDataSource(file.path); prepare()
                setOnCompletionListener { this@AudioPlayer.playing = false; position = 0f; it.seekTo(0) }
            }
            current = uri
            resume()
        }.onFailure { stop() }
    }

    fun seek(f: Float) { mp?.let { it.seekTo((it.duration * f).toInt()); position = f } }

    private fun resume() {
        mp?.start(); playing = true
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive && playing) { mp?.let { if (it.duration > 0) position = it.currentPosition.toFloat() / it.duration }; delay(60) }
        }
    }

    fun pause() { if (playing) { mp?.pause(); playing = false } }
    fun stop() { ticker?.cancel(); mp?.release(); mp = null; current = null; playing = false; position = 0f }
}
