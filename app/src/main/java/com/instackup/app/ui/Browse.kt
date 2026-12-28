@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.instackup.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.instackup.app.DarkMode
import com.instackup.app.Screen
import com.instackup.app.data.*
import kotlinx.coroutines.delay

/** Attend une courte pause de frappe avant de lancer la recherche. */
@Composable
fun rememberQuery(text: String): Query {
    var q by remember { mutableStateOf(Query(text)) }
    LaunchedEffect(text) { if (text.trim() != q.raw) { delay(180); q = Query(text) } }
    return q
}

private val FILTERS = listOf("Tout", "Messages", "Comptes", "Publications", "J'aime", "Commentaires", "Enregistrements", "Stories", "Autres")
private val FILTER_SECTIONS = mapOf(2 to setOf(Section.PEOPLE), 4 to setOf(Section.LIKES), 5 to setOf(Section.COMMENTS), 6 to setOf(Section.SAVED), 7 to setOf(Section.STORIES),
    8 to setOf(Section.CONTENT, Section.VIEWED, Section.STATS, Section.PERSONAL, Section.SECURITY, Section.ADS, Section.OTHER))

@Composable
fun SearchTab() {
    val vm = LocalVm.current
    var text by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val q = rememberQuery(text)
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        SearchField(text, { text = it }, "Rechercher dans toute la sauvegarde", Modifier.padding(top = 4.dp))
        if (q.isEmpty) Explore() else {
            Chips(FILTERS, filter) { filter = it }
            Results(q, filter) { filter = it }
        }
    }
    androidx.activity.compose.BackHandler(text.isNotEmpty()) { text = "" }
}

@Composable
private fun Explore() {
    val vm = LocalVm.current
    val repo = LocalRepo.current
    val all by load { posts("post", "archived", "instant", "story") }
    val list = all ?: return Loader()
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gridGap()), verticalArrangement = Arrangement.spacedBy(gridGap()),
        contentPadding = PaddingValues(top = 6.dp, start = gridEdge(), end = gridEdge(), bottom = 16.dp)) {
        items(list.size, key = { list[it].id }) { i -> PostTile(list[i]) {
            val p = list[i]
            if (p.type == "story") {
                val ids = list.filter { it.type == "story" && Fmt.monthKey(it.ts) == Fmt.monthKey(p.ts) }.sortedBy { it.ts }.map { it.id }
                vm.open(Screen.Stories(ids, ids.indexOf(p.id), listOf("story")))
            } else vm.open(Screen.Feed("Publications", listOf(p.type), p.id))
        } }
    }
}

@Composable private fun gridGap() = if (LocalIg.current) 2.dp else 6.dp
@Composable private fun gridEdge() = if (LocalIg.current) 0.dp else 10.dp

@Composable
fun PostTile(p: PostRow, ratio: Float = 1f, onClick: () -> Unit) {
    val repo = LocalRepo.current
    Box(Modifier.aspectRatio(ratio).clip(RoundedCornerShape(if (LocalIg.current) 0.dp else 18.dp)).clickable(onClick = onClick)) {
        LocalImage(repo.file(p.media[0]), Modifier.fillMaxSize(), badge = true)
        if (p.media.size > 1) Icon(Icons.Outlined.Collections, "Carrousel", Modifier.align(Alignment.TopEnd).padding(6.dp).size(18.dp), Color.White)
        if (p.type == "story") Text(Fmt.monthShort(p.ts), Modifier.align(Alignment.BottomStart).padding(5.dp).clip(CircleShape).background(Color.Black.copy(.5f)).padding(horizontal = 7.dp, vertical = 2.dp), Color.White, fontSize = 10.sp)
    }
}

@Composable
private fun Results(q: Query, filter: Int, onFilter: (Int) -> Unit) {
    val vm = LocalVm.current
    val logs = vm.showLogs
    val all = filter == 0
    var limit by remember(q, filter) { mutableIntStateOf(if (all) 5 else 150) }
    val threads by load(q, filter) { if (all || filter == 1) threads().filter { Query.fold(it.title).contains(Query.fold(q.raw)) } else emptyList() }
    val messages by load(q, filter, limit, logs) { if (all || filter == 1) searchMessages(q, null, limit, logs) else emptyList() }
    val posts by load(q, filter) { if (all || filter == 3) searchPosts(q) else emptyList() }
    val people by load(q, filter, limit) {
        // Un même compte apparaît dans plusieurs listes : une seule ligne suffit.
        if (all || filter == 2) searchItems(q, setOf(Section.PEOPLE), limit * 6).distinctBy { it.username.ifEmpty { it.id.toString() } }.let { if (all) it.take(5) else it } else emptyList()
    }
    val items by load(q, filter, limit) {
        when { all -> searchItems(q, Section.entries.toSet() - Section.PEOPLE, 40); filter > 3 -> searchItems(q, FILTER_SECTIONS[filter], limit); else -> emptyList() }
    }
    val m = messages; val it2 = items; val pe = people
    if (m == null || it2 == null || pe == null || posts == null || threads == null) return Loader()
    val th = threads!!.let { if (all) it.take(4) else it }
    if (m.isEmpty() && it2.isEmpty() && pe.isEmpty() && posts!!.isEmpty() && th.isEmpty()) return Empty("Aucun résultat pour « ${q.raw} »", "La recherche ignore les accents et trouve les débuts de mots.", Icons.Outlined.SearchOff)
    val mark = MaterialTheme.colorScheme.primary.copy(.25f)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        fun head(t: String, more: Int?) = item(key = "h$t") {
            Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Label(t) }; if (more != null) TextButton({ onFilter(more) }) { Text("Tout voir") } }
        }
        if (th.isNotEmpty()) { head("Conversations", null); itemsIndexed(th, key = { _, t -> "t${t.id}" }) { i, t -> ThreadCell(t, i, th.size) { vm.open(Screen.Chat(t.id)) } } }
        if (pe.isNotEmpty()) { head("Comptes", 2.takeIf { all }); itemsIndexed(pe, key = { _, r -> "p${r.id}" }) { i, r ->
            if (!all && i == pe.lastIndex) LaunchedEffect(limit) { if (pe.size >= limit / 2) limit += 200 }
            ItemCell(r, i, pe.size, q, mark)
        } }
        if (m.isNotEmpty()) { head("Messages", 1.takeIf { all }); itemsIndexed(m, key = { _, r -> "m${r.first.id}" }) { i, (r, title) ->
            if (!all && i == m.lastIndex && m.size == limit) LaunchedEffect(limit) { limit += 300 }
            MessageHit(r, title, q, i, m.size)
        } }
        val po = posts!!
        if (po.isNotEmpty()) { head("Publications et stories", 3.takeIf { all && po.size > 3 }); itemsIndexed(if (all) po.take(3) else po, key = { _, r -> "o${r.id}" }) { i, p ->
            Cell(i, if (all) po.size.coerceAtMost(3) else po.size, { vm.open(if (p.type == "story") Screen.Stories(listOf(p.id), 0, listOf("story")) else Screen.Feed("Publications", listOf(p.type), p.id)) }) {
                LocalImage(LocalRepo.current.file(p.media[0]), Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(highlight(p.caption.ifEmpty { p.place }, q, mark, true), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(Fmt.day(p.ts), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                }
            }
        } }
        if (it2.isNotEmpty()) { head(if (all) "Le reste de ton activité" else FILTERS[filter], null); itemsIndexed(it2, key = { _, r -> "i${r.id}" }) { i, r ->
            if (!all && i == it2.lastIndex && it2.size == limit) LaunchedEffect(limit) { limit += 300 }
            ItemCell(r, i, it2.size, q, mark, true)
        } }
    }
}

/** Une ligne générique : like, commentaire, abonné, publication enregistrée… */
@Composable
fun ItemCell(r: ItemRow, i: Int, n: Int, q: Query? = null, mark: Color = Color.Transparent, showCat: Boolean = false) {
    val vm = LocalVm.current
    val repo = LocalRepo.current
    var sheet by remember { mutableStateOf(false) }
    val people = r.cat in Catalog.PEOPLE
    fun hl(s: String): AnnotatedString = if (q == null) AnnotatedString(s) else highlight(s, q, mark, true)
    val cat = Catalog.of(r.cat)
    Cell(i, n, {
        when {
            r.cat == "saved_collections" -> vm.open(Screen.Items(Catalog.COLLECTION_ITEMS, r.id, r.title))
            people && r.username.isNotEmpty() -> vm.open(Screen.Account(r.username, r.name))
            else -> sheet = true
        }
    }) {
        val who = r.username.ifEmpty { r.name.ifEmpty { r.title } }
        when {
            r.media.isNotEmpty() -> LocalImage(repo.file(r.media), Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)))
            r.username.isNotEmpty() -> Avatar(who, 48.dp)
            else -> Box(Modifier.size(48.dp).clip(if (LocalIg.current) CircleShape else RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest), Alignment.Center) { Icon(iconOf(cat), null, Modifier.size(22.dp)) }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            val head = if (r.cat == Catalog.COLLECTION_ITEMS || r.username.isNotEmpty()) r.username else r.title.ifEmpty { r.name.ifEmpty { cat.label } }
            Text(hl(head), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val body = if (people) r.name else r.text
            if (body.isNotBlank() && body != head) Text(hl(body), maxLines = if (people) 1 else 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                color = if (people) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
            val sub = listOfNotNull(cat.label.takeIf { showCat }, Fmt.full(r.ts).takeIf { it.isNotEmpty() }).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when (r.cat) { "liked_comments", "story_likes", "liked_posts" -> Icon(Icons.Outlined.Favorite, null, Modifier.size(18.dp), IgRed) }
    }
    if (sheet) DetailSheet(r) { sheet = false }
}

@Composable
private fun DetailSheet(r: ItemRow, onClose: () -> Unit) {
    val vm = LocalVm.current
    val repo = LocalRepo.current
    val ctx = LocalContext.current
    val detail by load(r.id) { detail(r.id) }
    ModalBottomSheet(onClose) {
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp)) {
            item {
                Text(Catalog.of(r.cat).label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                Text(r.username.ifEmpty { r.title.ifEmpty { r.name } }, style = MaterialTheme.typography.titleLarge)
                if (r.ts > 0) Text(Fmt.full(r.ts), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                if (r.media.isNotEmpty()) LocalImage(repo.file(r.media), Modifier.padding(top = 12.dp).fillMaxWidth().height(240.dp).clip(RoundedCornerShape(18.dp)).clickable { onClose(); vm.open(Screen.Viewer(listOf(r.media), 0)) })
                Row(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
                    if (r.url.startsWith("http")) Button({ openUrl(ctx, r.url) }) { Text("Ouvrir le lien") }
                    if (r.username.isNotEmpty()) FilledTonalButton({ onClose(); vm.open(Screen.Account(r.username, r.name)) }) { Text("Voir ce compte") }
                }
            }
            val d = detail.orEmpty()
            itemsIndexed(d) { i, (g, l, v) ->
                Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                    if (g.isNotEmpty() && (i == 0 || d[i - 1].first != g)) Text(Catalog.field(g), Modifier.padding(top = 6.dp, bottom = 6.dp), MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    if (l.isNotEmpty()) Text(Catalog.field(l), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(linkify(v, MaterialTheme.colorScheme.primary), style = MaterialTheme.typography.bodyLarge) }
                }
            }
        }
    }
}

fun iconOf(c: Category): ImageVector = when (c.key) {
    "liked_posts" -> Icons.Outlined.FavoriteBorder
    "liked_comments" -> Icons.Outlined.ThumbUp
    "story_likes" -> Icons.Outlined.HistoryToggleOff
    "saved_music" -> Icons.Outlined.MusicNote
    "saved_collections", "saved_collection_items" -> Icons.Outlined.CollectionsBookmark
    "polls" -> Icons.Outlined.Poll
    "quizzes", "questions" -> Icons.Outlined.QuestionMark
    "reposts" -> Icons.Outlined.Repeat
    "close_friends" -> Icons.Outlined.StarOutline
    "blocked_profiles", "restricted_profiles" -> Icons.Outlined.Block
    "synced_contacts" -> Icons.Outlined.Contacts
    else -> when (c.section) {
        Section.LIKES -> Icons.Outlined.FavoriteBorder; Section.COMMENTS -> Icons.Outlined.ModeComment; Section.SAVED -> Icons.Outlined.BookmarkBorder
        Section.STORIES -> Icons.Outlined.HistoryToggleOff; Section.PEOPLE -> Icons.Outlined.PeopleOutline; Section.CONTENT -> Icons.Outlined.GridOn
        Section.VIEWED -> Icons.Outlined.Visibility; Section.STATS -> Icons.Outlined.BarChart; Section.PERSONAL -> Icons.Outlined.Badge
        Section.SECURITY -> Icons.Outlined.Lock; Section.ADS -> Icons.Outlined.Campaign; Section.OTHER -> Icons.Outlined.FolderOpen
    }
}

@Composable
private fun CategoryCell(c: Category, count: Int, i: Int, n: Int) {
    val vm = LocalVm.current
    Cell(i, n, { vm.open(Screen.Items(c.key)) }) {
        Icon(iconOf(c), null, Modifier.padding(vertical = 6.dp).size(26.dp), if (LocalIg.current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary)
        Text(c.label, Modifier.weight(1f).padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge)
        Text(Fmt.num(count), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CategoryList(sections: Set<Section>) {
    val cats by load { categories().filter { it.first.key != Catalog.COLLECTION_ITEMS } }
    val by = remember(cats) { cats.orEmpty().filter { it.first.section in sections }.groupBy { it.first.section } }
    if (cats == null) return Loader()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        for ((s, l) in by) {
            item(key = s.name) { Label(s.label) }
            itemsIndexed(l, key = { _, c -> c.first.key }) { i, (c, n) -> CategoryCell(c, n, i, l.size) }
        }
    }
}

@Composable
fun ActivityTab() = Column(Modifier.fillMaxSize()) {
    TopBar("Ton activité")
    CategoryList(setOf(Section.LIKES, Section.COMMENTS, Section.SAVED, Section.STORIES, Section.VIEWED))
}

@Composable
fun AllDataScreen() = Column(Modifier.fillMaxSize()) {
    BackBar("Toutes les données")
    CategoryList(Section.entries.toSet())
}

@Composable
fun PagedItems(cat: String, parent: Long, filter: String) {
    val repo = LocalRepo.current
    val rows = remember(cat, parent, filter) { mutableStateListOf<ItemRow>() }
    var end by remember(cat, parent, filter) { mutableStateOf(false) }
    var want by remember(cat, parent, filter) { mutableIntStateOf(1) }
    LaunchedEffect(cat, parent, filter, want) {
        if (filter.isNotEmpty() && want == 1) delay(180)
        val next = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { repo.items(cat, parent, filter, (want - 1) * 200, 200) }
        rows.addAll(next); end = next.size < 200
    }
    if (rows.isEmpty()) { if (end) Empty("Rien ici") else Loader(); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = 40.dp)) {
        itemsIndexed(rows, key = { _, r -> r.id }) { i, r ->
            if (i == rows.size - 40 || (i == rows.lastIndex)) LaunchedEffect(rows.size) { if (!end && rows.size == want * 200) want++ }
            ItemCell(r, i, if (end) rows.size else Int.MAX_VALUE)
        }
    }
}

@Composable
fun ItemsScreen(s: Screen.Items) {
    val c = Catalog.of(s.cat)
    val n by load(s) { if (s.parent == 0L) count(s.cat) else 0 }
    var filter by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().imePadding()) {
        BackBar(s.title ?: c.label, n?.takeIf { it > 0 }?.let { Fmt.num(it) + if (it > 1) " éléments" else " élément" } ?: "")
        SearchField(filter, { filter = it }, "Filtrer")
        PagedItems(s.cat, s.parent, filter.trim())
    }
}

@Composable
fun PeopleScreen(start: Int) {
    val repo = LocalRepo.current
    var tab by rememberSaveable { mutableIntStateOf(start) }
    var filter by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().imePadding()) {
        BackBar(repo.username)
        Chips(listOf("Abonnés", "Abonnements", "Ne te suivent pas", "Tu ne suis pas", "Amis proches"), tab) { tab = it }
        SearchField(filter, { filter = it }, "Rechercher")
        when (tab) {
            0 -> PagedItems("followers", 0, filter.trim())
            1 -> PagedItems("following", 0, filter.trim())
            4 -> PagedItems("close_friends", 0, filter.trim())
            else -> key(tab) { OneWayList(tab == 2, filter.trim()) }
        }
    }
}

@Composable
private fun OneWayList(following: Boolean, filter: String) {
    val rows by load(following) { if (following) oneWay("following", "followers") else oneWay("followers", "following") }
    val all = rows
    if (all == null) { Loader(); return }
    val shown = remember(all, filter) { all.filter { it.username.contains(filter, true) } }
    Text("${Fmt.num(shown.size)} comptes", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) { itemsIndexed(shown, key = { _, r -> r.id }) { i, r -> ItemCell(r, i, shown.size) } }
}

/** Tout ce que la sauvegarde contient à propos d'un compte. */
@Composable
fun AccountScreen(s: Screen.Account) {
    val vm = LocalVm.current
    val ctx = LocalContext.current
    val rows by load(s) { byUsername(s.username) }
    val name = remember(rows) { s.name.ifEmpty { rows.orEmpty().firstOrNull { it.name.isNotEmpty() }?.name.orEmpty() } }
    val threads by load(name) { threads().filter { !it.group && (it.title.equals(s.username, true) || (name.isNotEmpty() && it.title.equals(name, true))) } }
    Column(Modifier.fillMaxSize()) {
        BackBar(s.username)
        val all = rows
        if (all == null) { Loader(); return@Column }
        val (rel, act) = remember(all) { all.partition { it.cat in Catalog.PEOPLE } }
        val groups = remember(act) { act.groupBy { it.cat }.toList() }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(s.username, 96.dp)
                    if (name.isNotEmpty()) Text(name, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
                        threads?.firstOrNull()?.let { t -> Button({ vm.open(Screen.Chat(t.id)) }) { Text("Conversation") } }
                        FilledTonalButton({ openUrl(ctx, "https://www.instagram.com/${s.username}/") }) { Text("Ouvrir dans Instagram") }
                    }
                }
            }
            if (rel.isNotEmpty()) {
                item { Label("Relation") }
                itemsIndexed(rel, key = { _, r -> r.id }) { i, r -> Cell(i, rel.size, null) {
                    Icon(iconOf(Catalog.of(r.cat)), null, Modifier.size(22.dp)); Text(Catalog.of(r.cat).label, Modifier.weight(1f).padding(start = 14.dp)); Text(Fmt.day(r.ts), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                } }
            }
            for ((cat, l) in groups) {
                item(key = cat) { Label("${Catalog.of(cat).label} (${l.size})") }
                itemsIndexed(l, key = { _, r -> r.id }) { i, r -> ItemCell(r, i, l.size) }
            }
        }
    }
}

@Composable
fun ProfileTab() {
    val vm = LocalVm.current
    val repo = LocalRepo.current
    val ig = LocalIg.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val types = listOf(listOf("post"), listOf("story"), listOf("archived"), listOf("instant", "profile"))
    val icons = listOf(Icons.Outlined.GridOn to "Publications", Icons.Outlined.HistoryToggleOff to "Stories", Icons.Outlined.Archive to "Archives", Icons.Outlined.CameraAlt to "Instants et photos de profil")
    val posts by load(tab) { posts(*types[tab].toTypedArray()) }
    val counts by load { Triple(posts("post").size, count("followers"), count("following")) }
    Column(Modifier.fillMaxSize()) {
        TopBar(repo.username) {
            IconButton({ vm.open(Screen.AllData) }) { Icon(Icons.Outlined.Folder, "Toutes les données") }
            IconButton({ vm.open(Screen.Settings) }) { Icon(Icons.Outlined.Menu, "Réglages") }
        }
        val list = posts.orEmpty()
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gridGap()), verticalArrangement = Arrangement.spacedBy(gridGap()),
            contentPadding = PaddingValues(start = gridEdge(), end = gridEdge(), bottom = 24.dp)) {
            item(span = { GridItemSpan(3) }) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(repo.username, if (ig) 88.dp else 108.dp, repo.photo, Modifier.clickable(null, null) { repo.meta["photo"]?.let { vm.open(Screen.Viewer(listOf(it), 0)) } })
                        Row(Modifier.weight(1f).padding(start = 12.dp), Arrangement.SpaceEvenly) {
                            Stat(counts?.first, "publications") { tab = 0 }
                            Stat(counts?.second, "abonnés") { vm.open(Screen.People(0)) }
                            Stat(counts?.third, "suivi(e)s") { vm.open(Screen.People(1)) }
                        }
                    }
                    Text(repo.fullName, Modifier.padding(top = 10.dp), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    if (repo.bio.isNotEmpty()) Text(linkify(repo.bio, MaterialTheme.colorScheme.primary), style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.padding(top = 14.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton({ vm.open(Screen.Items("saved_posts")) }, Modifier.weight(1f), shape = if (ig) RoundedCornerShape(9.dp) else CircleShape) { Text("Enregistrements", maxLines = 1, fontSize = 13.sp) }
                        FilledTonalButton({ vm.open(Screen.Items("reposts")) }, Modifier.weight(1f), shape = if (ig) RoundedCornerShape(9.dp) else CircleShape) { Text("Republications", maxLines = 1, fontSize = 13.sp) }
                    }
                }
            }
            item(span = { GridItemSpan(3) }) {
                if (ig) Row(Modifier.fillMaxWidth()) {
                    icons.forEachIndexed { i, (ic, l) ->
                        Column(Modifier.weight(1f).clickable(null, null) { tab = i }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(ic, l, Modifier.padding(10.dp).size(24.dp), if (tab == i) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                            Box(Modifier.fillMaxWidth().height(1.5.dp).background(if (tab == i) MaterialTheme.colorScheme.onSurface else Color.Transparent))
                        }
                    }
                } else Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    icons.forEachIndexed { i, (ic, l) ->
                        ToggleButton(tab == i, { tab = i }, Modifier.weight(1f), shapes = when (i) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes(); icons.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes(); else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        }) { Icon(ic, l) }
                    }
                }
            }
            if (posts != null && list.isEmpty()) item(span = { GridItemSpan(3) }) { Text("Rien dans cette sauvegarde", Modifier.padding(40.dp), MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
            items(list.size, key = { list[it].id }) { i ->
                val p = list[i]
                PostTile(p, if (tab == 1) 0.62f else 0.8f) {
                    when (p.type) {
                        "story" -> {
                            val ids = list.filter { Fmt.monthKey(it.ts) == Fmt.monthKey(p.ts) }.sortedBy { it.ts }.map { it.id }
                            vm.open(Screen.Stories(ids, ids.indexOf(p.id), listOf("story")))
                        }
                        "profile" -> vm.open(Screen.Viewer(p.media, 0))
                        else -> vm.open(Screen.Feed(icons[tab].second, listOf(p.type), p.id))
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(n: Int?, label: String, onClick: () -> Unit) = Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(n?.let(Fmt::num) ?: "–", fontWeight = FontWeight.Bold, fontSize = if (LocalIg.current) 17.sp else 20.sp)
    Text(label, fontSize = 13.sp, maxLines = 1)
}

@Composable
fun SettingsScreen() {
    val vm = LocalVm.current
    val repo = LocalRepo.current
    val pick = rememberZipPicker(vm)
    var confirm by remember { mutableStateOf(false) }
    val size by load { dir.walk().filter { it.isFile }.sumOf { it.length() } }
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        BackBar("Réglages")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 48.dp)) {
            Label("Thème")
            Box(Modifier.padding(horizontal = 16.dp)) { SkinPicker(vm) }
            Label("Apparence")
            val modes = listOf(DarkMode.SYSTEM to "Système", DarkMode.LIGHT to "Clair", DarkMode.DARK to "Sombre")
            Chips(modes.map { it.second }, modes.indexOfFirst { it.first == vm.dark }) { vm.chooseDark(modes[it].first) }
            Spacer(Modifier.height(8.dp))
            val expressive = !LocalIg.current && android.os.Build.VERSION.SDK_INT >= 31
            if (expressive) Toggle("Couleurs du fond d'écran", "Material You", vm.dynamicColor, 0, 2, vm::chooseDynamic)
            Toggle("Notifications de réaction", "Affiche « a aimé un message » dans les conversations", vm.showLogs, if (expressive) 1 else 0, if (expressive) 2 else 1, vm::chooseLogs)
            Label("Sauvegarde")
            Cell(0, 3, { vm.open(Screen.AllData) }) { Icon(Icons.Outlined.Folder, null); Text("Parcourir toutes les données", Modifier.weight(1f).padding(start = 14.dp, top = 8.dp, bottom = 8.dp)) }
            Cell(1, 3, pick) { Icon(Icons.Outlined.FolderZip, null); Column(Modifier.weight(1f).padding(start = 14.dp)) { Text("Importer un autre .zip"); Text("Remplace la sauvegarde actuelle", color = c.onSurfaceVariant, fontSize = 12.sp) } }
            Cell(2, 3, { confirm = true }) { Icon(Icons.Outlined.DeleteOutline, null, tint = c.error); Text("Effacer les données de l'application", Modifier.weight(1f).padding(start = 14.dp, top = 8.dp, bottom = 8.dp), c.error) }
            Text("${repo.username} · ${size?.let { "%.2f Go".format(java.util.Locale.FRENCH, it / 1e9) } ?: "…"} dans l'application · importé le ${Fmt.day(repo.meta["imported"]?.toLongOrNull() ?: 0)}\n\n" +
                "Le .zip d'origine n'est plus nécessaire. Désinstaller l'application efface ces données.\n\nInstackup n'a pas la permission d'accéder à Internet : rien ne quitte ton téléphone. Application indépendante, non affiliée à Instagram.",
                Modifier.padding(16.dp), c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (confirm) AlertDialog({ confirm = false }, { TextButton({ confirm = false; vm.deleteAll() }) { Text("Effacer", color = c.error) } }, dismissButton = { TextButton({ confirm = false }) { Text("Annuler") } },
        title = { Text("Effacer la sauvegarde ?") }, text = { Text("Les messages, photos et vidéos importés seront supprimés de l'application. Il faudra le .zip pour les retrouver.") })
}

@Composable
private fun Toggle(title: String, sub: String, on: Boolean, i: Int, n: Int, onChange: (Boolean) -> Unit) = Cell(i, n, { onChange(!on) }) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(title); Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
    Switch(on, onChange)
}
