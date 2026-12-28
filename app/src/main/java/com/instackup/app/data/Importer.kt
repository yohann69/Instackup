package com.instackup.app.data

import android.content.ContentResolver
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.BufferedInputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

class ImportException(message: String) : Exception(message)

data class Progress(val step: String, val fraction: Float?)

/**
 * Copie tout le contenu utile du .zip dans le stockage privé de l'application.
 * Une fois l'import terminé, le .zip d'origine n'est plus jamais relu.
 */
class Importer(private val ctx: Context, private val report: (Progress) -> Unit) {

    /**
     * Tout l'import reste sur un seul thread : une transaction SQLite appartient au thread qui l'ouvre,
     * et une coroutine sur Dispatchers.IO peut en changer à chaque suspension (interblocage garanti).
     */
    suspend fun run(uris: List<Uri>, dir: File) =
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { withContext(it) { import(uris, dir) } }

    private suspend fun import(uris: List<Uri>, dir: File) {
        val media = File(dir, "media").apply { mkdirs() }
        val text = File(dir, "text").apply { mkdirs() }
        extract(uris, media, text)
        val db = SQLiteDatabase.openOrCreateDatabase(File(dir, "data.db"), null)
        try {
            db.rawQuery("PRAGMA journal_mode=OFF", null).use { it.moveToFirst() }
            db.execSQL("PRAGMA synchronous=OFF")
            Schema.create(db)
            Indexer(db, media, text).run()
            measure(db, media)
            report(Progress("Finalisation…", null))
            Schema.index(db)
            db.execSQL("INSERT INTO fts(fts) VALUES('optimize')")
        } finally { db.close() }
        text.deleteRecursively()
    }

    private suspend fun extract(uris: List<Uri>, media: File, text: File) {
        val sizes = uris.map { size(ctx.contentResolver, it) }
        val total = sizes.sum()
        val free = StatFs(ctx.filesDir.path).availableBytes
        if (total > 0 && total + 200_000_000 > free) throw ImportException(
            "Espace insuffisant : il faut environ ${gb(total)} libres sur le téléphone, il en reste ${gb(free)}.")
        var done = 0L
        var lastShown = 0L
        var known = 0
        val buf = ByteArray(1 shl 17)
        for (uri in uris) {
            val input = ctx.contentResolver.openInputStream(uri) ?: throw ImportException("Impossible d'ouvrir ce fichier.")
            ZipInputStream(BufferedInputStream(input, 1 shl 17)).use { zip ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = normalize(e.name) ?: continue
                    val ext = name.substringAfterLast('/').substringAfterLast('.', "").lowercase()
                    val root = if (ext == "html" || ext == "json") text else media
                    val out = File(root, name)
                    if (!out.canonicalPath.startsWith(root.canonicalPath + File.separator)) continue // chemin piégé
                    if (ROOTS.any { name.startsWith("$it/") }) known++
                    out.parentFile!!.mkdirs()
                    out.outputStream().use { o ->
                        while (true) {
                            val n = zip.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            done += n
                            if (done - lastShown > 8_000_000) {
                                lastShown = done
                                currentCoroutineContext().ensureActive()
                                report(Progress("Copie dans l'application… ${gb(done)}" + if (total > 0) " sur ${gb(total)}" else "",
                                    if (total > 0) (done.toFloat() / total).coerceAtMost(1f) * 0.6f else null))
                            }
                        }
                    }
                }
            }
        }
        if (known == 0) throw ImportException("Ce fichier n'est pas un export Instagram. Choisis le .zip reçu depuis « Télécharger tes informations ».")
    }

    /** Certains exports ajoutent un dossier racine : on repart toujours du premier dossier connu. */
    private fun normalize(raw: String): String? {
        val name = raw.replace('\\', '/').trimStart('/')
        val parts = name.split('/')
        if (parts.any { it == ".." }) return null
        val at = parts.indexOfFirst { it in ROOTS }
        return if (at in 1..2) parts.drop(at).joinToString("/") else name
    }

    private fun size(cr: ContentResolver, uri: Uri): Long = runCatching {
        cr.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else 0L } ?: 0L
    }.getOrDefault(0L)

    private fun gb(b: Long) = if (b < 1_000_000_000) "${b / 1_000_000} Mo" else String.format(java.util.Locale.FRENCH, "%.2f Go", b / 1e9)

    /** Dimensions et durées : évite que les conversations « sautent » pendant le défilement. */
    private suspend fun measure(db: SQLiteDatabase, media: File) = coroutineScope {
        val files = media.walk().filter { it.isFile && "files/" != it.parentFile?.name }.toList()
        val gate = Semaphore(4)
        var n = 0
        val dims = files.chunked(64).map { chunk ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    chunk.map { f -> f.relativeTo(media).path to dim(f) }.also {
                        synchronized(this@Importer) { n += chunk.size }
                        report(Progress("Analyse des médias… $n sur ${files.size}", 0.85f + 0.14f * n / files.size))
                    }
                }
            }
        }.awaitAll().flatten()
        db.beginTransaction()
        db.compileStatement("INSERT OR REPLACE INTO dims VALUES(?,?,?,?)").use { st ->
            for ((p, d) in dims) if (d != null) {
                st.bindString(1, p); st.bindLong(2, d.w.toLong()); st.bindLong(3, d.h.toLong()); st.bindLong(4, d.durationMs.toLong()); st.executeInsert()
            }
        }
        db.setTransactionSuccessful(); db.endTransaction()
    }

    private fun dim(f: File): Dim? = runCatching {
        when (kindOf(f.path)) {
            Kind.IMAGE -> {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.path, o)
                val turned = f.extension.lowercase() in setOf("jpg", "jpeg", "webp", "") &&
                    ExifInterface(f).rotationDegrees % 180 != 0
                if (turned) Dim(o.outHeight, o.outWidth, 0) else Dim(o.outWidth, o.outHeight, 0)
            }
            else -> MediaMetadataRetriever().use { r ->
                r.setDataSource(f.path)
                fun v(k: Int) = r.extractMetadata(k)?.toIntOrNull() ?: 0
                val w = v(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                val h = v(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                val turned = v(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
                Dim(if (turned) h else w, if (turned) w else h, v(MediaMetadataRetriever.METADATA_KEY_DURATION))
            }
        }
    }.getOrNull()

    private inner class Indexer(val db: SQLiteDatabase, val media: File, val text: File) {
        private val insMsg = db.compileStatement("INSERT INTO messages VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
        private val insThread = db.compileStatement("INSERT INTO threads VALUES(?,?,?,?,?,?,?,?,?,?,?)")
        private val insPost = db.compileStatement("INSERT INTO posts(type,ts,caption,likes,place,tags,media,stats) VALUES(?,?,?,?,?,?,?,?)")
        private val insItem = db.compileStatement("INSERT INTO items(cat,ts,title,username,name,url,text,media,parent,detail) VALUES(?,?,?,?,?,?,?,?,?,?)")
        private val insFts = db.compileStatement("INSERT INTO fts(docid,body) VALUES(?,?)")
        private val meta = HashMap<String, String>()

        suspend fun run() {
            val all = text.walk().filter { it.isFile }.sortedBy { it.path }.toList()
            val rel = all.associateBy { it.relativeTo(text).path }
            val threads = rel.keys.filter { THREAD.matches(it) }.groupBy { it.substringBeforeLast('/') }
            val others = rel.filterKeys { !THREAD.matches(it) && !it.startsWith("start_here") && !it.startsWith("index") && Catalog.keyOf(it) !in SKIP }
            db.beginTransaction()
            try {
                // L'identité d'abord : elle sert à savoir quels messages sont « les miens ».
                others.entries.firstOrNull { Catalog.keyOf(it.key) == "personal_information" }?.let { identity(it.value) }
                threads(threads, rel)
                report(Progress("Lecture de l'activité…", 0.78f))
                posts(others)
                val done = POSTS + "posts"
                var i = 0
                for ((path, f) in others) {
                    currentCoroutineContext().ensureActive()
                    val key = Catalog.keyOf(path)
                    report(Progress("Lecture : ${Catalog.of(key).label}…", 0.78f + 0.07f * i++ / others.size))
                    if (key !in done) runCatching { items(key, f) }.onFailure { android.util.Log.w("Instackup", "Ignoré : $path", it) }
                }
                db.compileStatement("INSERT OR REPLACE INTO meta VALUES(?,?)").use { st ->
                    meta["imported"] = System.currentTimeMillis().toString()
                    for ((k, v) in meta) { st.bindString(1, k); st.bindString(2, v); st.executeInsert() }
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }

        private fun records(f: File, onRec: (Rec) -> Unit) {
            val s = f.readText()
            if (f.extension == "json") JsonRecords.parse(s, onRec) else HtmlRecords.parse(s, onRec)
        }

        private fun identity(f: File) = runCatching {
            records(f) { r ->
                r.username?.let { meta["username"] = it }
                r.name?.let { meta["name"] = it }
                r.root.first("Bio", "Biographie")?.let { meta["bio"] = it.value }
                r.media.firstOrNull()?.let { meta["photo"] = it }
            }
        }

        private suspend fun threads(threads: Map<String, List<String>>, rel: Map<String, File>) = coroutineScope {
            // Lecture en parallèle par petits lots, écriture séquentielle.
            val senders = HashMap<String, Int>()
            val keys = threads.keys.toList()
            var threadId = 0L
            var msgId = 0L
            var done = 0
            for (batch in keys.chunked(12)) {
                currentCoroutineContext().ensureActive()
                val pages = batch.map { dir ->
                    async(Dispatchers.Default) {
                        val files = threads.getValue(dir).sortedBy { it.substringAfterLast('_').substringBefore('.').toIntOrNull() ?: 0 }
                        files.mapNotNull { p ->
                            runCatching {
                                val s = rel.getValue(p).readText()
                                if (p.endsWith("json")) Messages.parseJson(s) else Messages.parseHtml(s)
                            }.onFailure { android.util.Log.w("Instackup", "Ignoré : $p", it) }.getOrNull()
                        }
                    }
                }.awaitAll()
                batch.forEachIndexed { i, dir ->
                    val p = pages[i]
                    val msgs = p.flatMap { it.messages }.sortedByDescending { it.ts } // tri stable : garde l'ordre de l'export
                    msgs.mapTo(HashSet()) { it.sender }.forEach { senders.merge(it, 1, Int::plus) }
                    threadId++
                    msgId = write(threadId, dir, p, msgs, msgId)
                }
                done += batch.size
                report(Progress("Lecture des conversations… $done sur ${keys.size}", 0.6f + 0.18f * done / keys.size))
            }
            // Pseudo changé depuis l'export : on prend alors l'expéditeur présent dans le plus de conversations.
            val me = meta["name"]?.takeIf { it in senders }
                ?: meta["username"]?.takeIf { it in senders }
                ?: senders.maxByOrNull { it.value }?.key.orEmpty()
            meta["me"] = me
            db.execSQL("UPDATE messages SET mine=1 WHERE sender=?", arrayOf(me))
            db.execSQL("UPDATE threads SET last_mine=1 WHERE id IN (SELECT thread FROM messages WHERE posv=0 AND mine=1)")
        }

        private fun write(tid: Long, dir: String, pages: List<ThreadPage>, msgs: List<Msg>, firstId: Long): Long {
            var id = firstId
            var posv = 0
            var last: Msg? = null
            msgs.forEachIndexed { pos, m ->
                id++
                val log = Messages.isLog(m.text) && m.media.isEmpty() && m.shareUrl.isEmpty()
                insMsg.run {
                    bindLong(1, id); bindLong(2, tid); bindLong(3, m.ts); bindString(4, m.sender); bindLong(5, 0); bindString(6, m.text)
                    bindLong(7, if (Messages.isSystem(m.text)) 1 else 0); bindString(8, m.shareUrl); bindString(9, m.shareText); bindString(10, m.shareOwner)
                    bindString(11, json(m.media)); bindString(12, json2(m.reactions)); bindLong(13, pos.toLong()); bindLong(14, if (log) -1 else posv.toLong())
                    executeInsert()
                }
                if (!log) {
                    if (last == null) last = m
                    posv++
                    fts(id, listOf(m.text, m.shareText, m.shareOwner).filter { it.isNotEmpty() }.joinToString("\n"))
                }
            }
            val names = pages.firstOrNull { it.participants.isNotEmpty() }?.participants.orEmpty()
            val l = last ?: msgs.firstOrNull()
            insThread.run {
                bindLong(1, tid)
                bindString(2, pages.firstOrNull { it.title.isNotBlank() }?.title ?: dir.substringAfterLast('/').substringBeforeLast('_'))
                bindString(3, dir.substringAfter("messages/").substringBefore('/'))
                bindLong(4, if (names.isNotEmpty()) 1 else 0)
                bindString(5, json(names))
                val photo = pages.firstNotNullOfOrNull { it.photo }
                if (photo == null) bindNull(6) else bindString(6, photo)
                bindLong(7, l?.ts ?: 0); bindString(8, l?.let { preview(it) }.orEmpty()); bindLong(9, 0)
                bindLong(10, msgs.size.toLong()); bindLong(11, posv.toLong())
                executeInsert()
            }
            return id
        }

        private fun preview(m: Msg): String = when {
            m.text.isNotEmpty() -> m.text.take(120)
            m.media.isNotEmpty() -> when (kindOf(m.media[0])) { Kind.AUDIO -> "Message vocal"; Kind.VIDEO -> "Vidéo"; Kind.IMAGE -> "Photo" }
            m.shareUrl.isNotEmpty() || m.shareText.isNotEmpty() -> "Contenu partagé"
            else -> "Message non disponible"
        }

        private fun posts(files: Map<String, File>) {
            val by = files.entries.groupBy { Catalog.keyOf(it.key) }
            fun load(key: String, only: (String) -> Boolean = { true }): List<Rec> = buildList {
                by[key]?.filter { only(it.key) }?.forEach { e -> runCatching { records(e.value) { r -> add(r) } } }
            }
            // posts.html (sans numéro) répète les publications avec plus de détails (lieu, hashtags).
            val rich = load("posts") { !NUMBERED.matches(it) }
            val extra = rich.associateBy { it.ts }
            val stats = HashMap<String, List<Pair<String, String>>>()
            for (k in listOf("insights_stories", "insights_posts")) for (r in load(k)) {
                val s = r.root.all().flatMap { it.fields }.filter { it.value.toLongOrNull() != null }.map { Catalog.field(it.label) to it.value }
                r.media.forEach { stats[it] = s }
            }
            val seen = HashSet<Long>()
            fun put(type: String, r: Rec) {
                if (r.media.isEmpty()) return
                val x = extra[r.ts]
                val caption = r.title.ifEmpty { r.caption ?: x?.caption ?: "" }
                val place = x?.root?.named("Place", "Lieu")?.first(*Rec.NAME)?.value.orEmpty()
                val tags = (r.root.first("Tagged users", "Personnes identifiées") ?: x?.root?.first("Tagged users", "Personnes identifiées"))
                    ?.value.orEmpty().lines().joinToString(", ") { it.substringBefore(" (") }
                val likes = r.root.first("Likes", "J'aime", "J’aime")?.value?.toLongOrNull() ?: -1
                insPost.run {
                    bindString(1, type); bindLong(2, r.ts); bindString(3, caption); bindLong(4, likes); bindString(5, place); bindString(6, tags)
                    bindString(7, json(r.media)); bindString(8, json2(r.media.firstNotNullOfOrNull { stats[it] }.orEmpty()))
                    fts(Schema.POST_BASE + executeInsert(), listOf(caption, place, tags).filter { it.isNotEmpty() }.joinToString("\n"))
                }
            }
            for (r in load("posts") { NUMBERED.matches(it) }) { seen.add(r.ts); put("post", r) }
            for (r in load("archived_posts")) { seen.add(r.ts); put("archived", r) }
            for (r in rich) if (r.ts !in seen) put("post", r)
            for ((key, type) in listOf("stories" to "story", "profile_photos" to "profile", "your_instants" to "instant", "igtv_videos" to "post", "recently_deleted_content" to "deleted"))
                load(key).forEach { put(type, it) }
            by["reels"]?.filter { "/media/" in it.key || "content" in it.key }?.forEach { e -> records(e.value) { put("post", it) } }
        }

        private fun items(key: String, f: File) = records(f) { r ->
            if (key == "saved_collections") {
                // Un sous-groupe avec un lien Instagram = une publication rangée dans la collection.
                val saved = r.root.all().filter { g -> g !== r.root && g.fields.any { it.href?.contains("instagram.com/") == true } }
                val label = when (saved.size) { 0 -> "Vide"; 1 -> "1 publication"; else -> "${saved.size} publications" }
                val id = item(key, r, r.name ?: r.title, r.root, r.ts, 0, shallow = true, summary = label)
                saved.forEach { g ->
                    val sub = Rec("", r.ts, g)
                    item(Catalog.COLLECTION_ITEMS, sub, r.name.orEmpty(), g, r.ts, id)
                }
            } else item(key, r, r.title, r.root, r.ts, 0)
        }

        private fun item(cat: String, r: Rec, title: String, root: Group, ts: Long, parent: Long, shallow: Boolean = false, summary: String? = null): Long {
            val groups = if (shallow) listOf(root) else root.all()
            val url = if (shallow) "" else r.url.orEmpty()
            val texts = groups.flatMap { it.texts }.filter { Dates.parse(it) == null }
            val links = groups.flatMap { it.links }
            val user = when {
                shallow -> ""
                r.username != null -> r.username!!
                cat == "liked_comments" || cat == "liked_posts" || cat == "following" -> title
                cat in Catalog.PEOPLE -> links.firstNotNullOfOrNull { it.href?.let(::handle) } ?: title
                else -> ""
            }.trim()
            val main = groups.asSequence().flatMap { it.fields }.firstOrNull { f -> f.value.isNotBlank() && MAIN.any { it.equals(f.label, true) } }?.value
            // Pour un commentaire aimé, l'export ne donne qu'un « 👍 » : le type de contenu est plus parlant.
            val liked = if (cat == "liked_comments") (if ("/reel/" in url) "Commentaire aimé sur un Reel" else "Commentaire aimé sur une publication") else null
            val body = summary ?: liked ?: main ?: r.takeIf { !shallow }?.caption
                ?: (texts + links.map { it.value }.filter { !it.startsWith("http") && it != user }).joinToString(" ").ifEmpty { null }
                ?: groups.flatMap { it.fields }.filter { f -> !f.value.startsWith("http") && f.value != user && f.value != r.name && Dates.parse(f.value) == null }
                    .take(3).joinToString(" · ") { "${Catalog.field(it.label)} : ${it.value}" }
            val detail = JSONArray()
            var size = 0
            var dropped = 0
            for (g in groups) {
                val fields = g.fields.map { it } + g.links.map { Field("Lien", it.value, it.href) } +
                    g.texts.filter { it.isNotBlank() && it != "Name" && it != "Nom" }.map { Field("", it) }
                for (x in fields) {
                    if (x.value.isBlank()) continue
                    size += x.value.length + 60
                    if (size > 400_000) { dropped++; continue } // une ligne SQLite doit rester lisible d'un bloc
                    detail.put(JSONArray().put(g.name).put(x.label).put(localDate(x.value)))
                }
            }
            if (dropped > 0) detail.put(JSONArray().put("").put("").put("… et $dropped autres champs"))
            val name = if (shallow) "" else r.name.orEmpty()
            insItem.run {
                bindString(1, cat); bindLong(2, ts); bindString(3, title); bindString(4, user); bindString(5, name); bindString(6, url)
                bindString(7, body.take(4000)); bindString(8, groups.firstNotNullOfOrNull { it.media.firstOrNull() }.orEmpty())
                bindLong(9, parent); bindString(10, detail.toString())
                val id = executeInsert()
                val words = LinkedHashSet<String>().apply {
                    add(title); add(user); add(name)
                    groups.forEach { g ->
                        g.fields.forEach { if (!it.value.startsWith("https://www.instagram.com/")) add(it.value) }
                        addAll(g.texts); g.links.forEach { if (!it.value.startsWith("http")) add(it.value) }
                    }
                }
                fts(Schema.ITEM_BASE + id, words.filter { it.isNotBlank() }.joinToString("\n"))
                return id
            }
        }

        private fun localDate(v: String): String = Dates.parse(v)?.let { if (it > 1262304000000L) com.instackup.app.ui.Fmt.full(it) else v } ?: v

        private fun handle(href: String): String? = PROFILE.find(href)?.groupValues?.get(1)

        private fun fts(id: Long, body: String) {
            if (body.isBlank()) return
            insFts.bindLong(1, id); insFts.bindString(2, body); insFts.executeInsert()
        }
    }

    companion object {
        private val ROOTS = setOf("your_instagram_activity", "connections", "personal_information", "media", "logged_information",
            "ads_information", "preferences", "security_and_login_information", "apps_and_websites_off_of_instagram")
        private val THREAD = Regex(""".*messages/(?:inbox|message_requests|archived_threads|broadcast|e2ee_cutover|filtered_threads)/[^/]+/message_\d+\.(?:html|json)""")
        private val NUMBERED = Regex(""".*_\d+\.\w+$""")
        private val SKIP = setOf("chats", "igd_broadcast_chats", "threads_app_chats", "reported_conversations", "secret_conversations")
        private val POSTS = setOf("archived_posts", "stories", "profile_photos", "your_instants", "igtv_videos", "recently_deleted_content")
        private val MAIN = listOf("Comment", "Commentaire", "Question", "Answer", "Réponse", "Search query", "Search", "Recherche", "Title", "Titre", "New value")
        private val PROFILE = Regex("""instagram\.com/(?:_u/)?([\w.]+)/?$""")

        private fun json(l: List<String>) = if (l.isEmpty()) "" else JSONArray(l).toString()
        private fun json2(l: List<Pair<String, String>>) =
            if (l.isEmpty()) "" else JSONArray().apply { l.forEach { put(JSONArray().put(it.first).put(it.second)) } }.toString()
    }
}

enum class Kind { IMAGE, VIDEO, AUDIO }

fun kindOf(path: String): Kind {
    val ext = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()
    return when {
        "/audio/" in path || ext in setOf("aac", "m4a", "ogg", "mp3", "wav", "opus") -> Kind.AUDIO
        ext in setOf("mp4", "mov", "webm", "mkv", "m4v") -> Kind.VIDEO
        else -> Kind.IMAGE
    }
}
