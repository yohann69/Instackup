package com.instackup.app

import com.instackup.app.data.*
import org.junit.Assert.*
import org.junit.Test

class ParserTest {
    private fun page(body: String) = """<html><body><h1 id="x">Léa &amp; co</h1><main class="_a706" role="main">$body</main></body></html>"""

    @Test fun datesAreFixedUtcMinus8() {
        assertEquals(1726077120000L, Dates.parse("Sep 11, 2024 9:52 am")) // été : toujours -8
        assertEquals(1735588620000L, Dates.parse("Dec 30, 2024 11:57 am"))
        assertEquals(Dates.parse("Jul 15, 2024 12:54 pm"), Dates.parse("15 juil. 2024, 12:54"))
        assertEquals(Dates.parse("Jun 15, 2024 12:04 am"), Dates.parse("15 juin 2024, 00:04"))
        assertNull(Dates.parse("Bonjour tout le monde"))
    }

    @Test fun messageWithShareAndReactions() {
        val t = Messages.parseHtml(page("""<div><h2>Participants: Léa, Tom and Zoé</h2></div>
<div><h2>Léa</h2><div><div><div></div><div>Léa sent an attachment.</div><div><div><div>Une légende</div><div>compte</div><div><a href="https://www.instagram.com/p/X/">l</a></div></div></div><div></div><div><ul><li><span>❤️Tom<span> (Mar 02, 2024 3:24 am)</span></span></li><li><span>😂🐙</span></li></ul></div></div></div><div>Mar 02, 2024 2:44 am</div></div>
<div><h2>Tom</h2><div><div><div></div><div>a<br />b &#039;c&#039;</div><div></div><div></div></div></div><div>Mar 02, 2024 2:43 am</div></div>
<div><h2>Tom</h2><div><div><div></div><div></div><div></div><div></div><div><div><a href="your/photos/1.jpg"><img src="your/photos/1.jpg" /></a><div></div></div></div></div></div><div>Mar 02, 2024 2:42 am</div></div>"""))
        assertEquals("Léa & co", t.title)
        assertEquals(listOf("Léa", "Tom", "Zoé"), t.participants)
        val (a, b, c) = t.messages
        assertEquals("", a.text); assertEquals("Une légende", a.shareText); assertEquals("compte", a.shareOwner)
        assertEquals(listOf("❤️" to "Tom", "😂" to "🐙"), a.reactions)
        assertEquals("a\nb 'c'", b.text)
        assertEquals(listOf("your/photos/1.jpg"), c.media)
    }

    @Test fun reactionLogsAreNarrow() {
        for (s in listOf("Liked a message", "tom.d liked a message", "Reacted ❤️ to your message", "tom reacted 😂 to a message")) assertTrue(s, Messages.isLog(s))
        for (s in listOf("J'ai liked a message de toi hier soir", "Oui", "I reacted badly to your message yesterday")) assertFalse(s, Messages.isLog(s))
    }

    @Test fun systemMessages() {
        for (s in listOf("Audio call ended", "makzime removed matis from the group.", "You started a video chat", "Léa left the group.", "a.b voted for \"x\" in the poll.")) assertTrue(s, Messages.isSystem(s))
        for (s in listOf("Je veux un chat", "Elle a left the group hier non ?", "I left the group because of you")) assertFalse(s, Messages.isSystem(s))
    }

    @Test fun nestedOwner() {
        var r: Rec? = null
        HtmlRecords.parse(page("""<div><div><div><div><table><tr><td colspan="2" class="_a6_q">URL<div><a href="https://www.instagram.com/reel/A/">x</a></div></td></tr><tr><td>Caption</td><td>Hé</td></tr><tr><td colspan="2"><div><div><h2>Owner</h2><div><table><tr><td>URL</td><td>https://ex.com</td></tr><tr><td>Name</td><td>N</td></tr><tr><td>Username</td><td>u.n</td></tr></table></div></div></div></td></tr></table></div></div></div><div>Dec 23, 2026 11:49 pm</div></div>""")) { r = it }
        assertEquals("u.n", r!!.username); assertEquals("https://www.instagram.com/reel/A/", r!!.url); assertEquals("Hé", r!!.caption)
        assertTrue(r!!.ts > 0); assertNotNull(r!!.root.named("Owner"))
    }

    @Test fun jsonExport() {
        val t = Messages.parseJson("""{"participants":[{"name":"L\u00c3\u00a9a"},{"name":"Moi"}],"messages":[{"sender_name":"L\u00c3\u00a9a","timestamp_ms":1700000000000,"content":"\u00c3\u00a7a va ?","reactions":[{"reaction":"\u00e2\u009d\u00a4","actor":"Moi"}],"photos":[{"uri":"a/b.jpg"}]}],"title":"L\u00c3\u00a9a"}""")
        assertEquals("Léa", t.title); assertEquals("ça va ?", t.messages[0].text); assertEquals("❤" to "Moi", t.messages[0].reactions[0])
        val out = ArrayList<Rec>()
        JsonRecords.parse("""{"relationships_following":[{"title":"abc","string_list_data":[{"href":"https://www.instagram.com/_u/abc","timestamp":1700000000}]}]}""") { out.add(it) }
        JsonRecords.parse("""[{"media":[{"uri":"media/posts/1.jpg","creation_timestamp":1700000000,"title":"T"}]},{"timestamp":1700000001,"label_values":[{"label":"URL","value":"https://www.instagram.com/p/A/","href":"https://www.instagram.com/p/A/"},{"title":"Owner","dict":[{"dict":[{"label":"Username","value":"zed"}]}]}]}]""") { out.add(it) }
        assertEquals(listOf("abc", "T", ""), out.map { it.title })
        assertEquals(listOf("media/posts/1.jpg"), out[1].media)
        assertTrue(out.all { it.ts >= 1700000000000 })
        assertEquals("zed", out[2].username)
    }

    /** Passe l'export réel en revue si `EXPORT_DIR` est défini (jamais versionné). */
    @Test(timeout = 60_000) fun realExport() {
        val dir = System.getenv("EXPORT_DIR")?.let { java.io.File(it) } ?: return
        val t0 = System.currentTimeMillis()
        val html = dir.walk().filter { it.extension == "html" }.toList()
        val (chats, others) = html.partition { it.name.matches(Regex("message_\\d+\\.html")) }
        val sums = chats.parallelStream().map { f ->
            val m = Messages.parseHtml(f.readText()).messages
            intArrayOf(m.size, m.count { it.shareUrl != "" }, m.sumOf { it.media.size }, m.sumOf { it.reactions.size }, m.count { Messages.isLog(it.text) })
        }.reduce(IntArray(5)) { a, b -> IntArray(5) { a[it] + b[it] } }
        println("messages=${sums[0]} share=${sums[1]} media=${sums[2]} react=${sums[3]} log=${sums[4]} en ${System.currentTimeMillis() - t0} ms")
        others.sorted().parallelStream().map { f ->
            var c = 0; var noTs = 0; var u = 0; var url = 0; var m = 0
            HtmlRecords.parse(f.readText()) { c++; if (it.ts == 0L) noTs++; if (it.username != null) u++; if (it.url != null) url++; m += it.media.size }
            "${f.name}: $c sansDate=$noTs user=$u url=$url media=$m"
        }.toList().forEach(::println)
        println("messages= total ${System.currentTimeMillis() - t0} ms")
    }
}
