package com.instackup.app.data

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.text.BreakIterator
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Élément HTML minimal : juste ce qu'il faut pour lire un export Instagram. */
class Node(val tag: String, val cls: String, val href: String?, val src: String?) {
    val children = ArrayList<Any>(4)
    val nodes: List<Node> get() = children.filterIsInstance<Node>()

    fun text(): String = StringBuilder().also { appendText(it) }.toString().trim()

    private fun appendText(sb: StringBuilder) {
        if (tag == "br") sb.append('\n')
        for (c in children) if (c is String) sb.append(c) else (c as Node).appendText(sb)
    }

    fun find(tag: String): Node? {
        for (n in nodes) { if (n.tag == tag) return n; n.find(tag)?.let { return it } }
        return null
    }
}

object Html {
    private val VOID = setOf("img", "br", "input", "hr", "meta", "link")

    fun title(s: String): String =
        Regex("<h1[^>]*>(.*?)</h1>", RegexOption.DOT_MATCHES_ALL).find(s)?.groupValues?.get(1)?.let(::unescape)?.trim().orEmpty()

    /** Appelle [onEntry] pour chaque enfant direct de `<main>`, sans garder toute la page en mémoire. */
    fun entries(s: String, onEntry: (Node) -> Unit) {
        val main = s.indexOf("role=\"main\"")
        if (main < 0) return
        var i = s.indexOf('>', main) + 1
        val stack = ArrayList<Node>()
        while (i < s.length) {
            val lt = s.indexOf('<', i)
            if (lt < 0) return
            if (lt > i && stack.isNotEmpty()) stack.last().children.add(unescape(s.substring(i, lt)))
            val gt = tagEnd(s, lt)
            if (gt < 0) return
            if (s[lt + 1] == '/') {
                val name = s.substring(lt + 2, gt).trim()
                if (stack.isEmpty()) return // </main>
                // Ferme jusqu'à la balise correspondante, par tolérance aux pages mal formées.
                val at = stack.indexOfLast { it.tag == name }
                if (at >= 0) {
                    while (stack.size > at + 1) stack.removeAt(stack.size - 1)
                    val done = stack.removeAt(stack.size - 1)
                    if (stack.isEmpty()) onEntry(done)
                }
            } else {
                var e = lt + 1
                while (e < gt && s[e] != ' ' && s[e] != '/') e++
                val tag = s.substring(lt + 1, e)
                val node = Node(tag, attr(s, "class", e, gt).orEmpty(), attr(s, "href", e, gt), attr(s, "src", e, gt))
                stack.lastOrNull()?.children?.add(node)
                val selfClosed = s[gt - 1] == '/' || tag in VOID
                if (!selfClosed) stack.add(node) else if (stack.isEmpty()) onEntry(node)
            }
            i = gt + 1
        }
    }

    private fun tagEnd(s: String, from: Int): Int {
        var quoted = false
        for (i in from until s.length) {
            val c = s[i]
            if (c == '"') quoted = !quoted else if (c == '>' && !quoted) return i
        }
        return -1
    }

    /** Recherche bornée à la balise : sans cela, le coût devient quadratique sur les pages de plusieurs Mo. */
    private fun attr(s: String, name: String, from: Int, to: Int): String? {
        var i = from
        while (i < to) {
            if (s[i] == ' ' && s.startsWith(name, i + 1) && s.startsWith("=\"", i + 1 + name.length)) {
                val a = i + name.length + 3
                val end = s.indexOf('"', a)
                return if (end < 0) null else unescape(s.substring(a, end))
            }
            i++
        }
        return null
    }

    fun unescape(s: String): String {
        if (s.indexOf('&') < 0) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '&') {
                val end = s.indexOf(';', i)
                if (end in i + 2..i + 10) {
                    val e = s.substring(i + 1, end)
                    val rep = when {
                        e == "amp" -> "&"; e == "lt" -> "<"; e == "gt" -> ">"; e == "quot" -> "\""
                        e == "apos" -> "'"; e == "nbsp" -> " "
                        e.startsWith("#x") -> e.drop(2).toIntOrNull(16)?.let(::cp)
                        e.startsWith("#") -> e.drop(1).toIntOrNull()?.let(::cp)
                        else -> null
                    }
                    if (rep != null) { sb.append(rep); i = end + 1; continue }
                }
            }
            sb.append(c); i++
        }
        return sb.toString()
    }

    private fun cp(v: Int) = if (Character.isValidCodePoint(v)) String(Character.toChars(v)) else null
}

object Dates {
    /** Les exports HTML affichent les dates en UTC-8 fixe, été comme hiver. */
    private val EXPORT_ZONE = ZoneOffset.ofHours(-8)
    private val MDY = Regex("""^(\p{L}+)\.? (\d{1,2}), (\d{4}),? (\d{1,2}):(\d{2})(?::(\d{2}))?\s?([AaPp])?\.?[Mm]?\.?$""")
    private val DMY = Regex("""^(\d{1,2})\.? (?:de )?(\p{L}+)\.? (?:de )?(\d{4}),?(?: à)? (\d{1,2}):(\d{2})(?::(\d{2}))?\s?([AaPp])?\.?[Mm]?\.?$""")
    private val ISO = Regex("""^\d{4}-\d\d-\d\dT\d\d:\d\d.*""")
    private val MONTHS = listOf(
        "jan,ene", "feb,fév,fev", "mar,mär", "apr,avr,abr", "may,mai", "jun,juin", "jul,juil", "aug,aoû,aou,ago",
        "sep,set", "oct,okt,out", "nov", "dec,déc,dic,dez",
    ).map { it.split(',') }

    fun parse(raw: String): Long? {
        if (raw.length !in 14..40) return null
        val s = raw.replace('\u202f', ' ').replace('\u00a0', ' ').trim()
        if (ISO.matches(s)) return runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
        MDY.find(s)?.let { m -> val g = m.groupValues; return build(g[3], g[1], g[2], g[4], g[5], g[6], g[7]) }
        DMY.find(s)?.let { m -> val g = m.groupValues; return build(g[3], g[2], g[1], g[4], g[5], g[6], g[7]) }
        return null
    }

    private fun build(y: String, mo: String, d: String, h: String, mi: String, sec: String, ap: String): Long? {
        val name = mo.lowercase()
        // « juin » / « juil » avant le préfixe à trois lettres.
        val month = when {
            name.startsWith("juil") -> 7
            name.startsWith("jui") -> 6
            else -> MONTHS.indexOfFirst { l -> l.any(name::startsWith) } + 1
        }
        if (month == 0) return null
        var hour = h.toInt()
        if (ap.equals("p", true) && hour < 12) hour += 12
        if (ap.equals("a", true) && hour == 12) hour = 0
        return runCatching {
            LocalDateTime.of(y.toInt(), month, d.toInt(), hour, mi.toInt(), sec.toIntOrNull() ?: 0)
                .toInstant(EXPORT_ZONE).toEpochMilli()
        }.getOrNull()
    }
}

class Field(val label: String, val value: String, val href: String? = null)

class Group(var name: String = "") {
    val fields = ArrayList<Field>()
    val groups = ArrayList<Group>()
    val media = ArrayList<String>()
    val links = ArrayList<Field>()
    val texts = ArrayList<String>()

    /** Parcours en largeur : le champ le plus proche de la racine gagne. */
    fun first(vararg labels: String): Field? = all().firstNotNullOfOrNull { g ->
        g.fields.firstOrNull { f -> f.value.isNotBlank() && labels.any { it.equals(f.label, true) } }
    }

    fun all(): List<Group> {
        val out = arrayListOf(this)
        var i = 0
        while (i < out.size) out.addAll(out[i++].groups)
        return out
    }

    fun named(vararg names: String): Group? = all().firstOrNull { g -> names.any { it.equals(g.name, true) } }
}

/** Une entrée de l'export, quel que soit son format d'origine (HTML ou JSON). */
class Rec(val title: String, val ts: Long, val root: Group) {
    val media: List<String> get() = root.all().flatMap { it.media }.distinct()
    val username: String? get() = root.first(*USERNAME)?.value
    val name: String? get() = root.first(*NAME)?.value
    val caption: String? get() = root.first(*CAPTION)?.value

    val url: String?
        get() {
            val urls = root.all().asSequence().flatMap { g ->
                g.links.asSequence().mapNotNull { it.href } +
                    g.fields.asSequence().mapNotNull { f -> f.href ?: f.value.takeIf { it.startsWith("http") } }
            }
            return urls.firstOrNull { "instagram.com/" in it } ?: urls.firstOrNull()
        }

    companion object {
        val USERNAME = arrayOf("Username", "Nom d'utilisateur", "Nom d’utilisateur", "Media Owner",
            "Propriétaire du média", "Propriétaire du contenu multimédia")
        val NAME = arrayOf("Name", "Nom")
        val CAPTION = arrayOf("Caption", "Légende")
    }
}

object HtmlRecords {
    fun parse(html: String, onRec: (Rec) -> Unit) = Html.entries(html) { onRec(toRec(it)) }

    fun toRec(entry: Node): Rec {
        val root = Group()
        var title = ""
        var ts: Long? = null
        for (n in entry.nodes) {
            if (n.tag == "h2") { title = n.text(); continue }
            if (n.tag == "div" && n.nodes.isEmpty()) {
                val t = n.text()
                val d = Dates.parse(t)
                if (d != null) { ts = d; continue }
            }
            walk(n, root)
        }
        return Rec(title, ts ?: dateOf(root), root)
    }

    fun dateOf(root: Group): Long {
        for (g in root.all()) {
            for (t in g.texts) Dates.parse(t)?.let { return it }
            // Sous le 1er janvier 2010, ce n'est pas une date mais une durée mal formatée par Instagram.
            for (f in g.fields) Dates.parse(f.value)?.let { if (it > 1262304000000L) return it }
        }
        return Dates.parse(root.name) ?: 0L
    }

    private fun isLocal(u: String?) = !u.isNullOrBlank() && !u.startsWith("http") && !u.startsWith("data:")

    private fun walk(n: Node, g: Group) {
        when (n.tag) {
            "table" -> n.nodes.forEach { if (it.tag == "tr") row(it, g) else walk(it, g) }
            "tr" -> row(n, g)
            "h2" -> if (g.name.isEmpty()) g.name = n.text() else g.texts.add(n.text())
            "img", "video", "audio" ->
                if (isLocal(n.src)) g.media.add(n.src!!)
                else if (!n.src.isNullOrBlank() && n.src.startsWith("http")) g.links.add(Field("", n.src, n.src))
            "a" -> {
                val inner = n.find("img")
                if (inner != null) walk(inner, g)
                else if (!n.href.isNullOrBlank()) g.links.add(Field("", n.text(), n.href))
            }
            else -> {
                if (n.children.all { it is String || (it as Node).tag == "br" }) {
                    val t = n.text()
                    if (t.isNotEmpty()) g.texts.add(t)
                } else for (c in n.children) {
                    if (c is Node) walk(c, g) else (c as String).trim().let { if (it.isNotEmpty()) g.texts.add(it) }
                }
            }
        }
    }

    private fun row(tr: Node, g: Group) {
        val tds = tr.nodes.filter { it.tag == "td" }
        if (tds.size >= 2) {
            val v = tds[1]
            if (hasMedia(v) || v.find("table") != null) v.nodes.forEach { walk(it, g) }
            else {
                val t = v.text()
                g.fields.add(Field(tds[0].text(), t, v.find("a")?.href ?: t.takeIf { it.startsWith("http") }))
            }
            return
        }
        val td = tds.firstOrNull() ?: return
        val first = td.children.firstOrNull() ?: return
        val rest = td.nodes
        val label: String
        val value: List<Node>
        if (first is String) { label = first.trim(); value = rest }
        else if (rest.size == 2 && "_a6-q" in rest[0].cls && rest[0].nodes.isEmpty()) { label = rest[0].text(); value = rest.drop(1) }
        else {
            val sub = Group()
            rest.forEach { walk(it, sub) }
            g.groups.add(sub)
            return
        }
        if (value.any(::hasMedia)) value.forEach { walk(it, g) }
        else {
            val t = value.joinToString("\n") { it.text() }.trim()
            g.fields.add(Field(label, t, value.firstNotNullOfOrNull { it.find("a") }?.href))
        }
    }

    private fun hasMedia(n: Node): Boolean = n.find("img") != null || n.find("video") != null || n.find("audio") != null
}

class Msg(
    val sender: String,
    val ts: Long,
    var text: String,
    val shareUrl: String = "",
    val shareText: String = "",
    val shareOwner: String = "",
    val media: List<String> = emptyList(),
    val reactions: List<Pair<String, String>> = emptyList(),
)

class ThreadPage(val title: String, val participants: List<String>, val photo: String?, val messages: List<Msg>)

object Messages {
    private val ATTACH = Regex("""^.{1,120}(?: sent an attachment\.|a envoyé une pièce jointe\.?|avez envoyé une pièce jointe\.?)$""")
    private val LOG = Regex(
        """^(?:\S+ )?(?:[Ll]iked a message|[Rr]eacted .{1,16} to (?:your|a) message|[Aa] aimé (?:un|votre) message|[Aa] réagi (?:avec |par )?.{1,16} à (?:un|votre) message)\s*\.?$"""
    )
    private val SYSTEM = Regex(
        """(?:(?:Audio|Video) (?:call|chat) ended|This poll is no longer available\.|(?:Appel|Discussion) (?:audio|vidéo) terminée?|.{1,60} (?:started an? (?:audio|video) (?:call|chat)|missed (?:an?|your) (?:audio|video) (?:call|chat)|left the group|joined the group|added .+ to the group|removed .+ from the group|named the group .+|created the group(?: chat)?|changed the group photo|changed the theme(?: to .+)?|set (?:the|their own|your) nickname .+|voted for .+ in the poll)\.?)"""
    )

    fun isLog(t: String) = t.length < 120 && LOG.matches(t)
    fun isSystem(t: String) = t.length < 300 && SYSTEM.matches(t)

    /** « X a envoyé une pièce jointe » est redondant quand la pièce jointe est là. */
    private fun clean(m: Msg): Msg {
        if ((m.media.isNotEmpty() || m.shareUrl.isNotEmpty() || m.shareText.isNotEmpty()) && ATTACH.matches(m.text)) m.text = ""
        return m
    }

    fun parseHtml(html: String): ThreadPage {
        val msgs = ArrayList<Msg>()
        var people = emptyList<String>()
        var photo: String? = null
        Html.entries(html) { e ->
            val n = e.nodes
            val head = n.firstOrNull()?.takeIf { it.tag == "h2" }?.text().orEmpty()
            val ts = n.lastOrNull()?.takeIf { n.size >= 3 && it.nodes.isEmpty() }?.text()?.let(Dates::parse)
            if (ts != null) msgs.add(clean(message(head, ts, n[1])))
            else if (n.size == 1 && ':' in head && head.startsWith("Participants")) people = splitNames(head.substringAfter(':'))
            else if (n.size == 2) n[1].find("img")?.src?.takeIf { !it.startsWith("http") && it.isNotBlank() }?.let { photo = it }
        }
        return ThreadPage(Html.title(html), people, photo, msgs)
    }

    private fun splitNames(s: String): List<String> {
        val parts = s.split(", ").map { it.trim() }.toMutableList()
        if (parts.isEmpty()) return parts
        val last = parts.removeAt(parts.size - 1)
        val sep = listOf(" and ", " et ").firstOrNull { it in last }
        if (sep == null) parts.add(last) else { parts.add(last.substringBeforeLast(sep)); parts.add(last.substringAfterLast(sep)) }
        return parts.filter { it.isNotEmpty() }
    }

    private fun message(sender: String, ts: Long, content: Node): Msg {
        val blocks = content.nodes.firstOrNull()?.nodes.orEmpty()
        val text = ArrayList<String>()
        val media = ArrayList<String>()
        val reactions = ArrayList<Pair<String, String>>()
        var url = ""; var shareText = ""; var owner = ""
        blocks.forEachIndexed { i, b ->
            val ul = b.find("ul")
            when {
                b.children.isEmpty() -> Unit
                ul != null -> ul.nodes.forEach { li -> reaction(li)?.let(reactions::add) }
                i == 2 -> {
                    val rows = b.nodes.firstOrNull()?.nodes.orEmpty().ifEmpty { listOf(b) }
                    val link = rows.firstOrNull { it.find("a") != null }
                    url = link?.find("a")?.href.orEmpty()
                    val t = rows.filter { it !== link }.map { it.text() }
                    shareText = t.getOrElse(0) { "" }
                    owner = t.getOrElse(1) { "" }
                }
                hasMedia(b) -> collect(b, media)
                else -> b.text().takeIf { it.isNotEmpty() }?.let(text::add)
            }
        }
        return Msg(sender, ts, text.joinToString("\n"), url, shareText, owner, media, reactions)
    }

    private fun hasMedia(n: Node) = n.find("img") != null || n.find("video") != null || n.find("audio") != null

    private fun collect(n: Node, out: MutableList<String>) {
        for (c in n.nodes) {
            if (c.tag == "img" || c.tag == "video" || c.tag == "audio") c.src?.takeIf { it.isNotBlank() }?.let(out::add)
            else collect(c, out)
        }
    }

    private fun reaction(li: Node): Pair<String, String>? {
        val span = li.nodes.firstOrNull() ?: li
        val raw = span.children.filterIsInstance<String>().joinToString("").trim()
        return splitReaction(raw)
    }

    fun splitReaction(raw: String): Pair<String, String>? {
        if (raw.isEmpty()) return null
        val it = BreakIterator.getCharacterInstance()
        it.setText(raw)
        val end = it.next()
        return raw.substring(0, end) to raw.substring(end).trim()
    }

    fun parseJson(json: String): ThreadPage {
        val o = JSONObject(json)
        val msgs = ArrayList<Msg>()
        o.optJSONArray("messages")?.objects()?.forEach { m ->
            val share = m.optJSONObject("share")
            val media = listOf("photos", "videos", "audio_files", "gifs").flatMap { k ->
                m.optJSONArray(k)?.objects()?.map { it.optString("uri") }.orEmpty()
            } + listOfNotNull(m.optJSONObject("sticker")?.optString("uri"))
            msgs.add(clean(Msg(
                fix(m.optString("sender_name")), m.optLong("timestamp_ms"), fix(m.optString("content")),
                share?.optString("link").orEmpty(), fix(share?.optString("share_text").orEmpty()),
                fix(share?.optString("original_content_owner").orEmpty()), media.filter { it.isNotBlank() },
                m.optJSONArray("reactions")?.objects()?.map { fix(it.optString("reaction")) to fix(it.optString("actor")) }.orEmpty(),
            )))
        }
        val people = o.optJSONArray("participants")?.objects()?.map { fix(it.optString("name")) }.orEmpty()
        // Dans une conversation à deux, la liste ne contient que soi et l'autre.
        return ThreadPage(fix(o.optString("title")), if (people.size > 2) people else emptyList(),
            o.optJSONObject("image")?.optString("uri"), msgs)
    }
}

fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

/** Instagram écrit l'UTF-8 octet par octet dans ses JSON (« Ã© » pour « é »). */
fun fix(s: String): String {
    if (s.none { it.code > 127 } || s.any { it.code > 255 }) return s
    return try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(s.toByteArray(Charsets.ISO_8859_1))).toString()
    } catch (_: CharacterCodingException) { s }
}

object JsonRecords {
    fun parse(json: String, onRec: (Rec) -> Unit) {
        when (val v = JSONTokener(json).nextValue()) {
            is JSONArray -> v.objects().forEach { onRec(toRec(it)) }
            is JSONObject -> {
                val arrays = v.keys().asSequence().toList().mapNotNull { v.optJSONArray(it) }.filter { it.optJSONObject(0) != null }
                if (arrays.isNotEmpty() && !v.has("label_values") && !v.has("media") && !v.has("string_list_data"))
                    arrays.forEach { a -> a.objects().forEach { onRec(toRec(it)) } }
                else if (v.length() > 0) onRec(toRec(v))
            }
        }
    }

    fun toRec(o: JSONObject): Rec {
        val g = Group()
        fill(o, g, true)
        val ts = listOf("timestamp", "creation_timestamp", "taken_at").firstNotNullOfOrNull { o.optLong(it).takeIf { t -> t > 0 } }
            ?: deepTs(o)
        val media0 = o.optJSONArray("media")?.optJSONObject(0)
        val title = fix(o.optString("title")).ifEmpty { fix(media0?.optString("title").orEmpty()) }
        return Rec(title, millis(ts), g)
    }

    private fun millis(t: Long) = if (t in 1..99_999_999_999L) t * 1000 else t

    private fun deepTs(v: Any?): Long {
        when (v) {
            is JSONObject -> for (k in v.keys()) {
                val c = v.get(k)
                if ("timestamp" in k && c is Number && c.toLong() > 0) return c.toLong()
                deepTs(c).let { if (it > 0) return it }
            }
            is JSONArray -> for (i in 0 until v.length()) deepTs(v.get(i)).let { if (it > 0) return it }
        }
        return 0
    }

    private fun fill(o: JSONObject, g: Group, top: Boolean = false) {
        for (k in o.keys()) {
            val v = o.get(k)
            when {
                v == JSONObject.NULL -> Unit
                k == "uri" && v is String -> if (v.startsWith("http")) g.links.add(Field("", v, v)) else if (v.isNotBlank()) g.media.add(v)
                k == "label_values" || k == "dict" -> (v as? JSONArray)?.objects()?.forEach { labelValue(it, g) }
                (k == "string_map_data" || k == "string_list_data") && v is JSONObject -> for (l in v.keys()) v.optJSONObject(l)?.let { value(fix(l), it, g) }
                k == "string_list_data" && v is JSONArray -> v.objects().forEach { s ->
                    val href = s.optString("href")
                    val t = fix(s.optString("value"))
                    if (href.isNotEmpty()) g.links.add(Field("", t.ifEmpty { href }, href)) else if (t.isNotEmpty()) g.texts.add(t)
                }
                k == "media_map_data" && v is JSONObject -> for (l in v.keys()) v.optJSONObject(l)?.let { fill(it, g) }
                k == "title" || k == "fbid" || "timestamp" in k || k == "ent_field_name" -> if (k == "title" && !top) g.texts.add(fix(v.toString()))
                v is JSONObject -> Group(k).also { fill(v, it); g.groups.add(it) }
                v is JSONArray -> v.objects().forEach { c -> Group(if (k == "media") "" else k).also { fill(c, it); g.groups.add(it) } }
                else -> g.fields.add(Field(fix(k), fix(v.toString())))
            }
        }
    }

    private fun value(label: String, o: JSONObject, g: Group) {
        val v = fix(o.optString("value"))
        val href = o.optString("href").takeIf { it.isNotEmpty() }
        if (v.isNotEmpty() || href != null) g.fields.add(Field(label, v.ifEmpty { href!! }, href))
    }

    private fun labelValue(o: JSONObject, g: Group) {
        val media = o.optJSONArray("media")
        val dict = o.optJSONArray("dict")
        val vec = o.optJSONArray("vec")
        when {
            media != null -> media.objects().forEach { fill(it, g) }
            dict != null || vec != null -> Group(fix(o.optString("title"))).also { sub ->
                dict?.objects()?.forEach { labelValue(it, sub) }
                vec?.objects()?.forEach { labelValue(it, sub) }
                g.groups.add(sub)
            }
            o.has("label") -> value(fix(o.optString("label")), o, g)
            else -> Unit
        }
    }
}
