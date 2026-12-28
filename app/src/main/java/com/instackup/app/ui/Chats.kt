@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.instackup.app.ui

import android.content.ClipData
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.instackup.app.Screen
import com.instackup.app.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

@Composable
fun InboxTab() {
    val vm = LocalVm.current
    val repo = LocalRepo.current
    val threads by load { threads() }
    var folder by rememberSaveable { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        TopBar(if (LocalIg.current) repo.username else "Messages")
        val all = threads
        if (all == null) { Loader(); return@Column }
        SearchField(filter, { filter = it }, "Rechercher une conversation")
        val kinds = remember(all) {
            listOf<Pair<String, (ThreadRow) -> Boolean>>(
                "Tous" to { it.folder != "message_requests" }, "Groupes" to { it.group && it.folder != "message_requests" },
                "Privés" to { !it.group && it.folder == "inbox" }, "Demandes" to { it.folder == "message_requests" },
                "Canaux" to { it.folder == "broadcast" }, "Archivés" to { it.folder == "archived_threads" },
            ).filter { (_, f) -> all.any(f) }
        }
        Chips(kinds.map { it.first }, folder) { folder = it }
        val shown = remember(all, folder, filter) {
            val q = Query.fold(filter.trim())
            all.filter { t -> kinds[folder].second(t) && (q.isEmpty() || Query.fold(t.title).contains(q) || t.participants.any { Query.fold(it).contains(q) }) }
        }
        if (shown.isEmpty()) Empty("Aucune conversation")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)) {
            itemsIndexed(shown, key = { _, t -> t.id }) { i, t -> ThreadCell(t, i, shown.size) { vm.open(Screen.Chat(t.id)) } }
        }
    }
}

@Composable
fun ThreadCell(t: ThreadRow, i: Int, n: Int, onClick: () -> Unit) {
    val repo = LocalRepo.current
    Cell(i, n, onClick) {
        Avatar(t.title, 56.dp, t.photo?.let(repo::file))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (LocalIg.current) FontWeight.Normal else FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
            Row {
                Text((if (t.lastMine) "Vous : " else "") + t.lastText.replace('\n', ' '), Modifier.weight(1f, false), MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Text(" · ${Fmt.ago(t.lastTs)}", color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private const val PAGE = 80

@Composable
fun ChatScreen(s: Screen.Chat) {
    val vm = LocalVm.current
    val repo = LocalRepo.current
    val scope = rememberCoroutineScope()
    val logs = vm.showLogs
    val thread by load(s.thread) { thread(s.thread) }
    // Pages de messages indexées par position : 30 000 messages ou 30, même fluidité.
    val pages = remember(s.thread, logs) { mutableStateMapOf<Int, List<MessageRow>>() }
    val asked = remember(s.thread, logs) { HashSet<Int>() }
    fun request(p: Int) {
        if (p < 0 || !asked.add(p)) return
        scope.launch { pages[p] = withContext(Dispatchers.IO) { repo.messages(s.thread, p * PAGE, PAGE, logs) } }
    }
    val state = rememberLazyListState((s.jump - 3).coerceAtLeast(0))
    var picker by remember { mutableStateOf(false) }
    var flash by remember { mutableIntStateOf(if (s.highlight.isNotEmpty()) s.jump else -1) }
    LaunchedEffect(flash) { if (flash >= 0) { delay(2500); flash = -1 } }

    Column(Modifier.fillMaxSize()) {
        val t = thread
        TopAppBar({
            if (t != null) Row(Modifier.clickable(null, null) { vm.open(Screen.ChatInfo(t.id)) }, verticalAlignment = Alignment.CenterVertically) {
                Avatar(t.title, 38.dp, t.photo?.let(repo::file))
                Column(Modifier.padding(start = 10.dp)) {
                    Text(t.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 20.sp)
                    Text(if (t.group) "${t.participants.size} participants" else "${Fmt.num(t.visible)} messages", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 15.sp)
                }
            }
        }, navigationIcon = { IconButton(vm::back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") } }, actions = {
            IconButton({ vm.open(Screen.ChatSearch(s.thread)) }) { Icon(Icons.Outlined.Search, "Rechercher") }
            IconButton({ picker = true }) { Icon(Icons.Outlined.CalendarMonth, "Aller à une date") }
        }, colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
        if (LocalIg.current) HorizontalDivider(thickness = 0.5.dp)
        if (t == null) { Loader(); return@Column }
        val count = if (logs) t.count else t.visible
        fun at(pos: Int): MessageRow? = pages[pos / PAGE]?.getOrNull(pos % PAGE)
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(horizontal = 12.dp, vertical = 12.dp), reverseLayout = true) {
                items(count, key = { it }) { pos ->
                    val m = at(pos)
                    if (m == null) { LaunchedEffect(pos / PAGE, logs) { request(pos / PAGE) }; Spacer(Modifier.height(44.dp)) }
                    else {
                        LaunchedEffect(m.id) { request((pos + 25) / PAGE); request((pos - 25) / PAGE) }
                        MessageItem(m, at(pos + 1), if (pos > 0) at(pos - 1) else null, t.group, pos == flash)
                    }
                }
                item(key = "start") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(t.title, 96.dp, t.photo?.let(repo::file))
                        Text(t.title, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                        Text("Début de la conversation", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            val far by remember { derivedStateOf { state.firstVisibleItemIndex > 12 } }
            if (far) SmallFloatingActionButton({ scope.launch { state.scrollToItem(0) } }, Modifier.align(Alignment.BottomEnd).padding(16.dp)) { Icon(Icons.Outlined.KeyboardArrowDown, "Derniers messages") }
        }
        Row(Modifier.fillMaxWidth().hairlineTop(MaterialTheme.colorScheme.outlineVariant).navigationBarsPadding().padding(10.dp), Arrangement.Center, Alignment.CenterVertically) {
            Icon(Icons.Outlined.Inventory2, null, Modifier.size(14.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            Text("  Sauvegarde en lecture seule", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
    }

    if (picker) {
        val dp = rememberDatePickerState(at0(state.firstVisibleItemIndex, pages)?.ts)
        DatePickerDialog({ picker = false }, {
            TextButton({
                picker = false
                dp.selectedDateMillis?.let { utc ->
                    // Le sélecteur renvoie minuit UTC ; on veut minuit local.
                    val start = java.time.Instant.ofEpochMilli(utc).atZone(java.time.ZoneOffset.UTC).toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    scope.launch {
                        val pos = withContext(Dispatchers.IO) { repo.positionAt(s.thread, start, logs) }
                        state.scrollToItem((pos - 3).coerceAtLeast(0)); flash = pos
                    }
                }
            }) { Text("Aller à cette date") }
        }, dismissButton = { TextButton({ picker = false }) { Text("Annuler") } }) { DatePicker(dp) }
    }
}

private fun at0(pos: Int, pages: Map<Int, List<MessageRow>>) = pages[pos / PAGE]?.getOrNull(pos % PAGE)

private val EMOJI_ONLY = Regex("""^(?:[\p{So}\p{Sk}\u200d\ufe0f\u20e3]|[\ud83c-\ud83e][\udc00-\udfff]|\s){1,12}$""")

@Composable
private fun MessageItem(m: MessageRow, older: MessageRow?, newer: MessageRow?, group: Boolean, flash: Boolean) {
    val c = MaterialTheme.colorScheme
    val ig = LocalIg.current
    val gap = older == null || m.ts - older.ts > 3_600_000 || !Fmt.sameDay(m.ts, older.ts)
    val newerGap = newer == null || newer.ts - m.ts > 3_600_000 || newer.sender != m.sender || newer.system
    val first = gap || older?.sender != m.sender || older.system
    var showTime by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(if (flash) c.primary.copy(.16f) else Color.Transparent)) {
        if (gap || showTime) Text(Fmt.full(m.ts), Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), c.onSurfaceVariant, textAlign = TextAlign.Center, fontSize = 12.sp)
        if (m.system) {
            Text(m.text, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), c.onSurfaceVariant, textAlign = TextAlign.Center, fontSize = 12.sp)
            return@Column
        }
        if (group && first && !m.mine) Text(m.sender, Modifier.padding(start = 48.dp, top = 6.dp, bottom = 2.dp), c.onSurfaceVariant, fontSize = 12.sp, maxLines = 1)
        Row(Modifier.fillMaxWidth().padding(top = if (first) 3.dp else 1.dp, bottom = 1.dp), if (m.mine) Arrangement.End else Arrangement.Start, Alignment.Bottom) {
            if (!m.mine) Box(Modifier.width(38.dp)) { if (newerGap) Avatar(m.sender, 30.dp) }
            Column(Modifier.widthIn(max = 280.dp), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val big = if (ig) 20.dp else 24.dp
                val small = if (ig) 5.dp else 8.dp
                val shape = if (m.mine) RoundedCornerShape(big, if (first) big else small, if (newerGap) big else small, big)
                else RoundedCornerShape(if (first) big else small, big, big, if (newerGap) big else small)
                m.media.forEach { MediaBubble(it, m) }
                if (m.shareUrl.isNotEmpty() || m.shareText.isNotEmpty()) ShareCard(m)
                if (m.text.isNotEmpty()) {
                    val jumbo = m.text.length <= 24 && EMOJI_ONLY.matches(m.text) && m.text.any { it.isSurrogate() || it.code > 0x2000 }
                    if (jumbo) Text(m.text, Modifier.clickable(null, null) { showTime = !showTime }, fontSize = 38.sp, lineHeight = 46.sp)
                    else Bubble(m, shape, { showTime = !showTime })
                } else if (m.media.isEmpty() && m.shareUrl.isEmpty() && m.shareText.isEmpty())
                    Text("Message non disponible dans la sauvegarde", Modifier.border(1.dp, c.outlineVariant, shape).padding(horizontal = 14.dp, vertical = 9.dp), c.onSurfaceVariant,
                        fontStyle = FontStyle.Italic, fontSize = 13.sp)
                if (m.reactions.isNotEmpty()) Reactions(m)
            }
        }
    }
}

@Composable
private fun Bubble(m: MessageRow, shape: Shape, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val clip = LocalContext.current.getSystemService(android.content.ClipboardManager::class.java)
    val (bg, fg) = when {
        m.mine && LocalIg.current -> Brush.linearGradient(listOf(Color(0xFF6A3DF0), Color(0xFF3F5BF6))) to Color.White
        m.mine -> SolidColor(c.primary) to c.onPrimary
        LocalIg.current -> SolidColor(c.surfaceContainerHigh) to c.onSurface
        else -> SolidColor(c.surfaceContainerHighest) to c.onSurface
    }
    Text(remember(m.text, fg) { linkify(m.text, fg) }, Modifier.clip(shape).background(bg)
        .combinedClickable(onClick = onClick, onLongClickLabel = "Copier", onLongClick = { clip.setPrimaryClip(ClipData.newPlainText("message", m.text)) })
        .padding(horizontal = 13.dp, vertical = 8.dp), fg, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Reactions(m: MessageRow) {
    val c = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Row(Modifier.offset(y = (-6).dp).clip(CircleShape).background(c.background).padding(2.dp).clip(CircleShape).background(c.surfaceContainerHigh)
        .clickable { open = true }.padding(horizontal = 7.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(m.reactions.map { it.first }.distinct().take(4).joinToString(""), fontSize = 13.sp, lineHeight = 17.sp)
        if (m.reactions.size > 1) Text(" ${m.reactions.size}", fontSize = 12.sp, color = c.onSurfaceVariant)
    }
    if (open) ModalBottomSheet({ open = false }) {
        Text("Réactions", Modifier.fillMaxWidth().padding(bottom = 12.dp), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
        m.reactions.forEachIndexed { i, (e, who) ->
            Cell(i, m.reactions.size, null) { Avatar(who, 44.dp); Text(who, Modifier.weight(1f).padding(start = 12.dp)); Text(e, fontSize = 22.sp) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun MediaBubble(uri: String, m: MessageRow) {
    val vm = LocalVm.current
    val repo = LocalRepo.current
    val c = MaterialTheme.colorScheme
    if (uri.startsWith("http") || uri.startsWith("data:") || !repo.file(uri).exists()) {
        Text(if (kindOf(uri) == Kind.AUDIO) "Message vocal absent de la sauvegarde" else "Média absent de la sauvegarde",
            Modifier.clip(RoundedCornerShape(18.dp)).border(1.dp, c.outlineVariant, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 9.dp), c.onSurfaceVariant, fontStyle = FontStyle.Italic, fontSize = 13.sp)
        return
    }
    val dim = repo.dim(uri)
    if (kindOf(uri) == Kind.AUDIO) { VoiceBubble(uri, m.mine, dim?.durationMs ?: 0); return }
    val ratio = (dim?.ratio ?: 0.8f).coerceIn(0.55f, 1.9f)
    Box(Modifier.width(if (ratio < 1) 200.dp else 250.dp).aspectRatio(ratio).clip(RoundedCornerShape(if (LocalIg.current) 18.dp else 26.dp)).clickable { vm.open(Screen.Viewer(m.media.filter { kindOf(it) != Kind.AUDIO && !it.startsWith("http") }, m.media.filter { kindOf(it) != Kind.AUDIO && !it.startsWith("http") }.indexOf(uri).coerceAtLeast(0))) }) {
        LocalImage(repo.file(uri), Modifier.fillMaxSize())
        if (kindOf(uri) == Kind.VIDEO) PlayBadge(Modifier.align(Alignment.Center))
    }
}

@Composable
private fun VoiceBubble(uri: String, mine: Boolean, duration: Int) {
    val repo = LocalRepo.current
    val a = LocalVm.current.audio
    val c = MaterialTheme.colorScheme
    val ig = LocalIg.current
    val active = a.current == uri
    val bg: Brush = if (mine) (if (ig) Brush.linearGradient(listOf(Color(0xFF6A3DF0), Color(0xFF3F5BF6))) else SolidColor(c.primary)) else SolidColor(if (ig) c.surfaceContainerHigh else c.surfaceContainerHighest)
    val fg = if (mine) (if (ig) Color.White else c.onPrimary) else c.onSurface
    Row(Modifier.clip(RoundedCornerShape(24.dp)).background(bg).padding(horizontal = 6.dp, vertical = 4.dp).width(230.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ a.toggle(uri, repo.file(uri)) }, Modifier.size(42.dp)) { Icon(if (active && a.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Lire le message vocal", Modifier.size(30.dp), fg) }
        val pos = if (active) a.position else 0f
        val seek = Modifier.weight(1f).pointerInput(active) { detectTapGestures { if (active) a.seek(it.x / size.width) } }
        if (ig) Box(seek.height(36.dp), Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(fg.copy(.35f)))
            Box(Modifier.fillMaxWidth(pos.coerceIn(0f, 1f)).height(3.dp).clip(CircleShape).background(fg))
        }
        else LinearWavyProgressIndicator({ pos }, seek, color = fg, trackColor = fg.copy(.3f), amplitude = { if (active && a.playing) 1f else 0f })
        Text(Fmt.dur(if (active && pos > 0) (duration * pos).toInt() else duration), Modifier.padding(start = 8.dp, end = 8.dp), fg, fontSize = 12.sp)
    }
}

@Composable
fun ShareCard(m: MessageRow) {
    val c = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val url = m.shareUrl
    val (icon, kind) = when {
        "giphy" in url || url.endsWith(".gif") -> Icons.Outlined.Gif to "GIF en ligne"
        "/reel/" in url -> Icons.Outlined.Movie to "Reel"
        "/stories/" in url -> Icons.Outlined.HistoryToggleOff to "Story"
        "instagram.com/p/" in url || "instagram.com/tv/" in url -> Icons.Outlined.Image to "Publication"
        "instagram.com/" in url -> Icons.Outlined.AlternateEmail to "Instagram"
        url.isEmpty() -> Icons.Outlined.Link to "Partage"
        else -> Icons.Outlined.Link to (android.net.Uri.parse(url).host ?: "Lien")
    }
    Column(Modifier.width(250.dp).clip(RoundedCornerShape(if (LocalIg.current) 18.dp else 24.dp)).background(if (LocalIg.current) c.surfaceContainerHigh else c.secondaryContainer)
        .clickable(url.isNotEmpty()) { openUrl(ctx, url) }.padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (m.shareOwner.isNotEmpty()) { Avatar(m.shareOwner, 26.dp); Text(m.shareOwner, Modifier.weight(1f).padding(start = 8.dp), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            else Text(kind, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
            Icon(icon, kind, Modifier.size(20.dp), c.onSurfaceVariant)
        }
        val body = m.shareText.trim().takeIf { it.isNotEmpty() && it != url }
        if (body != null) Text(body, Modifier.padding(top = 6.dp), maxLines = 5, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, lineHeight = 17.sp)
        if (url.isNotEmpty()) Text("Ouvrir le lien", Modifier.padding(top = 6.dp), c.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun ChatSearchScreen(thread: Long) {
    val vm = LocalVm.current
    val t by load(thread) { thread(thread) }
    var text by rememberSaveable { mutableStateOf("") }
    val q = rememberQuery(text)
    var limit by remember(q) { mutableIntStateOf(200) }
    val logs = vm.showLogs
    val hits by load(q, limit, logs) { if (q.isEmpty) emptyList() else searchMessages(q, thread, limit, logs) }
    Column(Modifier.fillMaxSize().imePadding()) {
        BackBar(t?.title ?: "")
        SearchField(text, { text = it }, "Rechercher dans la conversation")
        val h = hits.orEmpty()
        if (q.isEmpty) Empty("Cherche un mot, une phrase ou un emoji") else if (hits != null && h.isEmpty()) Empty("Aucun résultat")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            itemsIndexed(h, key = { _, r -> r.first.id }) { i, (m, _) ->
                if (i == h.lastIndex && h.size == limit) LaunchedEffect(limit) { limit += 300 }
                MessageHit(m, null, q, i, h.size)
            }
        }
    }
}

@Composable
fun MessageHit(m: MessageRow, title: String?, q: Query, i: Int, n: Int) {
    val vm = LocalVm.current
    Cell(i, n, { vm.open(Screen.Chat(m.threadId, m.pos, q.raw)) }) {
        Avatar(m.sender, 44.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row {
                Text(if (m.mine) "Vous" else m.sender, Modifier.weight(1f, false), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (title != null && title != m.sender) Text(" · $title", Modifier.weight(1f, false), MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(highlight(listOf(m.text, m.shareText, m.shareOwner).filter { it.isNotEmpty() }.joinToString(" — "), q, MaterialTheme.colorScheme.primary.copy(.25f), true),
                maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Text(Fmt.full(m.ts), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
    }
}

@Composable
fun ChatInfoScreen(id: Long) {
    val vm = LocalVm.current
    val repo = LocalRepo.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val t by load(id) { thread(id) }
    val media by load(id) { threadMedia(id).flatMap { it.second }.filter { !it.startsWith("http") && !it.startsWith("data:") } }
    val senders by load(id) { threadSenders(id) }
    val start by load(id) { threadStart(id) }
    val months by load(id) { perMonth(id) }
    val logs = vm.showLogs
    val links by load(id, logs) { threadLinks(id, logs) }
    Column(Modifier.fillMaxSize()) {
        BackBar("Détails")
        val th = t ?: return@Column
        val visual = remember(media) { media.orEmpty().filter { kindOf(it) != Kind.AUDIO } }
        val audio = remember(media) { media.orEmpty().count { kindOf(it) == Kind.AUDIO } }
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item(span = { GridItemSpan(3) }) {
                Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(th.title, 104.dp, th.photo?.let(repo::file))
                    Text(th.title, Modifier.padding(horizontal = 24.dp, vertical = 10.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    Text("${Fmt.num(th.visible)} messages · ${visual.size} photos et vidéos · $audio vocaux", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    start?.let { Text("Depuis le ${Fmt.day(it)}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            item(span = { GridItemSpan(3) }) { Chips(listOf("Médias", "Liens", "Statistiques"), tab) { tab = it } }
            when (tab) {
                0 -> items(visual.size, key = { visual[it] + it }) { i ->
                    LocalImage(repo.file(visual[i]), Modifier.aspectRatio(1f).clickable { vm.open(Screen.Viewer(visual, i)) }, badge = true)
                }
                1 -> items(links?.size ?: 0, span = { GridItemSpan(3) }) { i ->
                    val m = links!![i]
                    Cell(i, links!!.size, { vm.open(Screen.Chat(m.threadId, m.pos, " ")) }) {
                        Column(Modifier.weight(1f)) {
                            Text(m.shareOwner.ifEmpty { m.shareText.ifEmpty { m.shareUrl } }, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text(m.shareUrl, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
                            Text("${m.sender} · ${Fmt.full(m.ts)}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        }
                    }
                }
                else -> {
                    item(span = { GridItemSpan(3) }) { Activity(months.orEmpty()) }
                    val s = senders.orEmpty()
                    val max = s.maxOfOrNull { it.second } ?: 1
                    items(s.size, span = { GridItemSpan(3) }) { i ->
                        val (who, n) = s[i]
                        Cell(i, s.size, null) {
                            Avatar(who, 40.dp)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Row { Text(who, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); Text(Fmt.num(n), fontWeight = FontWeight.SemiBold) }
                                Box(Modifier.padding(top = 6.dp).fillMaxWidth(n.toFloat() / max).height(if (LocalIg.current) 4.dp else 10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Nombre de messages par mois, mois vides compris. */
@Composable
private fun Activity(months: List<Pair<String, Int>>) {
    if (months.size < 2) return
    val c = MaterialTheme.colorScheme.primary
    val bars = remember(months) {
        val by = months.toMap()
        var m = java.time.YearMonth.parse(months.first().first); val end = java.time.YearMonth.parse(months.last().first)
        buildList { while (m <= end) { add(by[m.toString()] ?: 0); m = m.plusMonths(1) } }
    }
    val max = bars.max()
    Column(Modifier.padding(16.dp)) {
        Text("Messages par mois (max. ${Fmt.num(max)})", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        Canvas(Modifier.fillMaxWidth().height(90.dp).padding(vertical = 8.dp)) {
            val w = size.width / bars.size
            bars.forEachIndexed { i, v -> val h = size.height * v / max; drawRect(c, androidx.compose.ui.geometry.Offset(i * w, size.height - h), androidx.compose.ui.geometry.Size((w * .8f).coerceAtLeast(1f), h)) }
        }
        Row { Text(months.first().first, Modifier.weight(1f), fontSize = 11.sp); Text(months.last().first, fontSize = 11.sp) }
    }
}
