package com.instackup.app.data

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import java.io.File
import java.text.Normalizer
import java.util.TimeZone

class ThreadRow(
    val id: Long, val title: String, val folder: String, val group: Boolean, val participants: List<String>,
    val photo: String?, val lastTs: Long, val lastText: String, val lastMine: Boolean, val count: Int, val visible: Int,
)

class MessageRow(
    val id: Long, val threadId: Long, val ts: Long, val sender: String, val mine: Boolean, val text: String, val system: Boolean,
    val shareUrl: String, val shareText: String, val shareOwner: String, val media: List<String>, val reactions: List<Pair<String, String>>,
    val pos: Int,
)

class PostRow(
    val id: Long, val type: String, val ts: Long, val caption: String, val likes: Int, val place: String,
    val tags: String, val media: List<String>, val stats: List<Pair<String, String>>,
)

class ItemRow(
    val id: Long, val cat: String, val ts: Long, val title: String, val username: String, val name: String,
    val url: String, val text: String, val media: String, val parent: Long,
)

class Dim(val w: Int, val h: Int, val durationMs: Int) { val ratio: Float get() = if (w > 0 && h > 0) w.toFloat() / h else 1f }

object Schema {
    /** Les documents de recherche partagent un seul index : l'identifiant encode la table d'origine. */
    const val ITEM_BASE = 10_000_000_000L
    const val POST_BASE = 20_000_000_000L

    fun create(db: SQLiteDatabase) = listOf(
        "CREATE TABLE meta(k TEXT PRIMARY KEY, v TEXT)",
        "CREATE TABLE dims(path TEXT PRIMARY KEY, w INT, h INT, dur INT) WITHOUT ROWID",
        "CREATE TABLE threads(id INTEGER PRIMARY KEY, title TEXT, folder TEXT, grp INT, participants TEXT, photo TEXT, last_ts INT, last_text TEXT, last_mine INT, cnt INT, visible INT)",
        // pos : rang dans la conversation (0 = le plus récent) ; posv : idem sans les notifications « a aimé un message ».
        "CREATE TABLE messages(id INTEGER PRIMARY KEY, thread INT, ts INT, sender TEXT, mine INT, text TEXT, sys INT, surl TEXT, stext TEXT, sowner TEXT, media TEXT, reactions TEXT, pos INT, posv INT)",
        "CREATE TABLE posts(id INTEGER PRIMARY KEY, type TEXT, ts INT, caption TEXT, likes INT, place TEXT, tags TEXT, media TEXT, stats TEXT)",
        "CREATE TABLE items(id INTEGER PRIMARY KEY, cat TEXT, ts INT, title TEXT, username TEXT COLLATE NOCASE, name TEXT, url TEXT, text TEXT, media TEXT, parent INT, detail TEXT)",
        "CREATE VIRTUAL TABLE fts USING fts4(content=\"\", body, tokenize=unicode61)",
    ).forEach(db::execSQL)

    fun index(db: SQLiteDatabase) = listOf(
        "CREATE INDEX m_pos ON messages(thread, pos)",
        "CREATE INDEX m_posv ON messages(thread, posv)",
        "CREATE INDEX m_media ON messages(thread, ts) WHERE media != ''",
        "CREATE INDEX i_cat ON items(cat, ts)",
        "CREATE INDEX i_user ON items(username)",
        "CREATE INDEX i_parent ON items(parent) WHERE parent != 0",
        "CREATE INDEX p_type ON posts(type, ts)",
    ).forEach(db::execSQL)
}

fun strings(json: String?): List<String> =
    if (json.isNullOrEmpty()) emptyList() else JSONArray(json).let { a -> List(a.length()) { a.getString(it) } }

fun pairs(json: String?): List<Pair<String, String>> =
    if (json.isNullOrEmpty()) emptyList() else JSONArray(json).let { a -> List(a.length()) { val p = a.getJSONArray(it); p.getString(0) to p.getString(1) } }

private inline fun <T> Cursor.map(f: (Cursor) -> T): List<T> = use { c -> ArrayList<T>(c.count).also { while (c.moveToNext()) it.add(f(c)) } }

/** Recherche insensible aux accents et à la casse, avec repli sur LIKE pour le chinois, les emoji, etc. */
class Query(raw: String) {
    val raw = raw.trim()
    val tokens: List<String> = fold(this.raw).split(Regex("[^\\p{L}\\p{N}\\p{Co}]+")).filter { it.isNotEmpty() }
    private val ideographic = this.raw.codePoints().anyMatch { Character.isIdeographic(it) || it in 0x3040..0x30FF || it in 0xAC00..0xD7A3 }
    val useLike = tokens.isEmpty() || ideographic
    val match: String get() = tokens.joinToString(" ") { "$it*" }
    val like: String get() = "%" + this.raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
    val isEmpty get() = raw.isEmpty()

    companion object {
        private val MARKS = Regex("\\p{Mn}+")
        fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase()
    }
}

/** Accès en lecture à une sauvegarde importée. */
class Repo(val dir: File) {
    private val db: SQLiteDatabase =
        SQLiteDatabase.openDatabase(File(dir, "data.db").path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
    val meta: Map<String, String> = db.rawQuery("SELECT k,v FROM meta", null).map { it.getString(0) to it.getString(1) }.toMap()
    val username get() = meta["username"].orEmpty()
    val fullName get() = meta["name"].orEmpty()
    val bio get() = meta["bio"].orEmpty()
    val photo get() = meta["photo"]?.takeIf { it.isNotEmpty() }?.let(::file)
    private val dims: Map<String, Dim> = db.rawQuery("SELECT path,w,h,dur FROM dims", null)
        .map { it.getString(0) to Dim(it.getInt(1), it.getInt(2), it.getInt(3)) }.toMap()

    fun file(uri: String) = File(dir, "media/$uri")
    fun dim(uri: String): Dim? = dims[uri]
    fun close() = db.close()

    private fun q(sql: String, vararg a: Any): Cursor = db.rawQuery(sql, a.map { it.toString() }.toTypedArray())
    private fun int(sql: String, vararg a: Any): Int = q(sql, *a).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    // Conversations
    private val tCols = "id,title,folder,grp,participants,photo,last_ts,last_text,last_mine,cnt,visible"
    private fun thread(c: Cursor) = ThreadRow(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3) == 1, strings(c.getString(4)),
        c.getString(5), c.getLong(6), c.getString(7), c.getInt(8) == 1, c.getInt(9), c.getInt(10))

    fun threads(): List<ThreadRow> = q("SELECT $tCols FROM threads ORDER BY last_ts DESC").map(::thread)
    fun thread(id: Long): ThreadRow? = q("SELECT $tCols FROM threads WHERE id=?", id).map(::thread).firstOrNull()

    private fun mCols(all: Boolean) = "m.id,m.thread,m.ts,m.sender,m.mine,m.text,m.sys,m.surl,m.stext,m.sowner,m.media,m.reactions,m.${if (all) "pos" else "posv"}"
    private fun message(c: Cursor) = MessageRow(c.getLong(0), c.getLong(1), c.getLong(2), c.getString(3), c.getInt(4) == 1, c.getString(5),
        c.getInt(6) == 1, c.getString(7), c.getString(8), c.getString(9), strings(c.getString(10)), pairs(c.getString(11)), c.getInt(12))

    fun messages(thread: Long, from: Int, count: Int, all: Boolean): List<MessageRow> {
        val p = if (all) "pos" else "posv"
        return q("SELECT ${mCols(all)} FROM messages m WHERE m.thread=? AND m.$p>=? AND m.$p<? ORDER BY m.$p", thread, from, from + count).map(::message)
    }

    /** Position du premier message envoyé à partir de cette date. */
    fun positionAt(thread: Long, ts: Long, all: Boolean): Int {
        val p = if (all) "pos" else "posv"
        return int("SELECT max($p) FROM messages WHERE thread=? AND ts>=?", thread, ts).coerceAtLeast(0)
    }

    fun threadMedia(thread: Long): List<Pair<Long, List<String>>> =
        q("SELECT ts,media FROM messages WHERE thread=? AND media!='' ORDER BY ts DESC", thread).map { it.getLong(0) to strings(it.getString(1)) }

    fun threadLinks(thread: Long, all: Boolean): List<MessageRow> =
        q("SELECT ${mCols(all)} FROM messages m WHERE m.thread=? AND m.surl!='' ORDER BY m.ts DESC LIMIT 3000", thread).map(::message)

    fun threadSenders(thread: Long): List<Pair<String, Int>> =
        q("SELECT sender,count(*) c FROM messages WHERE thread=? AND posv>=0 GROUP BY sender ORDER BY c DESC", thread).map { it.getString(0) to it.getInt(1) }

    fun threadStart(thread: Long): Long = q("SELECT min(ts) FROM messages WHERE thread=?", thread).use { if (it.moveToFirst()) it.getLong(0) else 0 }

    // Publications et stories
    private val pCols = "p.id,p.type,p.ts,p.caption,p.likes,p.place,p.tags,p.media,p.stats"
    private fun post(c: Cursor) = PostRow(c.getLong(0), c.getString(1), c.getLong(2), c.getString(3), c.getInt(4), c.getString(5),
        c.getString(6), strings(c.getString(7)), pairs(c.getString(8)))

    fun posts(vararg types: String): List<PostRow> =
        q("SELECT $pCols FROM posts p WHERE p.type IN (${types.joinToString { "'$it'" }}) ORDER BY p.ts DESC").map(::post)

    // Tout le reste
    private val iCols = "i.id,i.cat,i.ts,i.title,i.username,i.name,i.url,i.text,i.media,i.parent"
    private fun item(c: Cursor) = ItemRow(c.getLong(0), c.getString(1), c.getLong(2), c.getString(3), c.getString(4), c.getString(5),
        c.getString(6), c.getString(7), c.getString(8), c.getLong(9))

    fun categories(): List<Pair<Category, Int>> =
        q("SELECT cat,count(*) FROM items GROUP BY cat").map { Catalog.of(it.getString(0)) to it.getInt(1) }.sortedWith(compareBy({ it.first.section }, { -it.second }))

    fun count(cat: String): Int = int("SELECT count(*) FROM items WHERE cat=?", cat)

    fun items(cat: String, parent: Long = 0, filter: String = "", offset: Int, limit: Int): List<ItemRow> {
        val where = StringBuilder("i.cat=?")
        val args = arrayListOf<Any>(cat)
        if (parent != 0L) { where.append(" AND i.parent=?"); args.add(parent) }
        if (filter.isNotBlank()) {
            where.append(" AND (i.username LIKE ? ESCAPE '\\' OR i.name LIKE ? ESCAPE '\\' OR i.title LIKE ? ESCAPE '\\' OR i.text LIKE ? ESCAPE '\\')")
            repeat(4) { args.add(Query(filter).like) }
        }
        return q("SELECT $iCols FROM items i WHERE $where ORDER BY i.ts DESC, i.id LIMIT $limit OFFSET $offset", *args.toTypedArray()).map(::item)
    }

    /** Abonnements qui ne suivent pas en retour, ou l'inverse. */
    fun oneWay(from: String, notIn: String): List<ItemRow> =
        q("SELECT $iCols FROM items i WHERE i.cat=? AND i.username NOT IN (SELECT username FROM items WHERE cat=?) ORDER BY i.ts DESC", from, notIn).map(::item)

    fun detail(id: Long): List<Triple<String, String, String>> =
        q("SELECT detail FROM items WHERE id=?", id).use { c ->
            if (!c.moveToFirst()) emptyList()
            else JSONArray(c.getString(0).ifEmpty { "[]" }).let { a -> List(a.length()) { val f = a.getJSONArray(it); Triple(f.getString(0), f.getString(1), f.getString(2)) } }
        }

    fun byUsername(u: String): List<ItemRow> = q("SELECT $iCols FROM items i WHERE i.username=? ORDER BY i.ts DESC LIMIT 5000", u).map(::item)

    fun perMonth(thread: Long): List<Pair<String, Int>> {
        val shift = TimeZone.getDefault().rawOffset / 1000
        return q("SELECT strftime('%Y-%m', ts/1000+$shift, 'unixepoch') y, count(*) FROM messages WHERE thread=? AND posv>=0 GROUP BY y ORDER BY y", thread)
            .map { it.getString(0) to it.getInt(1) }
    }

    // Recherche
    fun searchMessages(query: Query, thread: Long?, limit: Int, all: Boolean): List<Pair<MessageRow, String>> {
        val cols = "${mCols(all)}, t.title"
        val inThread = if (thread != null) " AND m.thread=$thread" else ""
        val sql = if (query.useLike)
            "SELECT $cols FROM messages m JOIN threads t ON t.id=m.thread WHERE (m.text LIKE ? ESCAPE '\\' OR m.stext LIKE ? ESCAPE '\\') AND m.posv>=0$inThread ORDER BY m.ts DESC LIMIT $limit"
        else
            "SELECT $cols FROM fts f CROSS JOIN messages m ON m.id=f.docid CROSS JOIN threads t ON t.id=m.thread WHERE f.body MATCH ? AND f.docid<${Schema.ITEM_BASE}$inThread ORDER BY m.ts DESC LIMIT $limit"
        return (if (query.useLike) q(sql, query.like, query.like) else q(sql, query.match)).map { message(it) to it.getString(13) }
    }

    fun searchItems(query: Query, sections: Set<Section>?, limit: Int): List<ItemRow> {
        val cats = if (sections == null) "" else categories().filter { it.first.section in sections }
            .joinToString(",", " AND i.cat IN (", ")") { "'" + it.first.key.replace("'", "''") + "'" }
        val sql = if (query.useLike)
            "SELECT $iCols FROM items i WHERE (i.text LIKE ? ESCAPE '\\' OR i.name LIKE ? ESCAPE '\\' OR i.title LIKE ? ESCAPE '\\')$cats ORDER BY i.ts DESC LIMIT $limit"
        else
            "SELECT $iCols FROM fts f CROSS JOIN items i ON i.id=f.docid-${Schema.ITEM_BASE} WHERE f.body MATCH ? AND f.docid BETWEEN ${Schema.ITEM_BASE} AND ${Schema.POST_BASE - 1}$cats ORDER BY i.ts DESC LIMIT $limit"
        return (if (query.useLike) q(sql, query.like, query.like, query.like) else q(sql, query.match)).map(::item)
    }

    fun searchPosts(query: Query): List<PostRow> = (if (query.useLike)
        q("SELECT $pCols FROM posts p WHERE p.caption LIKE ? ESCAPE '\\' ORDER BY p.ts DESC", query.like)
    else q("SELECT $pCols FROM fts f CROSS JOIN posts p ON p.id=f.docid-${Schema.POST_BASE} WHERE f.body MATCH ? AND f.docid>=${Schema.POST_BASE} ORDER BY p.ts DESC", query.match)).map(::post)
}
