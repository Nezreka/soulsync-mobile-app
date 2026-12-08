package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Boulder: "on tv app how come on the cards i hover, it inverts them? they go
 * all weird and black and white". the control look (dpadFocusable without
 * scaleOnFocus, tvFocusFill) fills white and redraws everything inside dark:
 * right for a button, a negative for a poster. art gets tvArtFocus (a ring
 * and a lift), or tvRowArtFocus for a row with buttons inside.
 *
 * a source check (the app has no compose ui tests): every composable that
 * draws art at any depth is found first (AsyncImage, SoulSyncArtwork, Image,
 * and anything calling one of those, transitively), then every control-look
 * focus point is judged by the composable it decorates and the content it
 * draws; a modifier built into a val, or wrapped in then/if, is judged by
 * the function it sits in. the first version only knew a fixed list of art
 * names, so CreditPosterCard (a val) and the calendar's poster card (inside
 * then) slipped through.
 */
class TvArtNeverGetsTheControlLookTest {

    private val roots = listOf(
        File("src/main/kotlin"),
        File("../feature/pairing/src/main/kotlin"),
    ).filter { it.isDirectory }

    private val src: Map<File, String> = roots
        .flatMap { r -> r.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.toList() }
        .associateWith { it.readText().replace("\r\n", "\n") }

    private fun close(s: String, from: Int, open: Char, shut: Char): Int {
        var i = from
        var d = 1
        while (i < s.length && d > 0) {
            if (s[i] == open) d++ else if (s[i] == shut) d--
            i++
        }
        return i
    }

    private val base = Regex("""\b(AsyncImage|SubcomposeAsyncImage|SoulSyncArtwork|rememberAsyncImagePainter|Image)\s*\(""")
    private val funHead = Regex("""\bfun\s+(?:[\w.<>, ]+\.)?(\w+)\s*\(""")

    /** every function body by name */
    private val bodies: Map<String, List<String>> by lazy {
        val out = mutableMapOf<String, MutableList<String>>()
        src.values.forEach { s ->
            funHead.findAll(s).forEach { m ->
                val pe = close(s, m.range.last + 1, '(', ')')
                val k = s.indexOf('{', pe)
                if (k == -1 || s.substring(pe, k).count { it == '\n' } > 3) return@forEach
                out.getOrPut(m.groupValues[1]) { mutableListOf() } += s.substring(k, close(s, k + 1, '{', '}'))
            }
        }
        out
    }

    /** composables that draw art, at any depth */
    private val art: Set<String> by lazy {
        val found = bodies.filter { (_, b) -> b.any { base.containsMatchIn(it) } }.keys.toMutableSet()
        var grew = true
        while (grew) {
            grew = false
            val calls = Regex("""\b(""" + found.filter { it != "Image" }.joinToString("|") { Regex.escape(it) } + """)\s*\(""")
            bodies.forEach { (name, bs) ->
                if (name !in found && bs.any { calls.containsMatchIn(it) }) {
                    found += name
                    grew = true
                }
            }
        }
        found
    }

    private val wrappers = setOf("then", "if", "let", "run", "apply", "also", "when", "else", "Modifier", "takeIf", "listOf", "")

    /** control looks drawn over a picture, as file:line (callee: why) */
    private fun misses(): List<String> {
        val artCall = Regex("""\b(""" + (art + setOf("AsyncImage", "SoulSyncArtwork", "Image", "SubcomposeAsyncImage"))
            .sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } + """)\s*\(""")
        val look = Regex("""\.(dpadFocusable|tvFocusFill|tvRoundFocus|hudRoundFill|hudPlayFill)\(""")
        val out = mutableListOf<String>()
        src.forEach { (file, s) ->
            if (file.name == "DpadFocusable.kt" || file.name == "TvFocusFill.kt") return@forEach
            look.findAll(s).forEach { m ->
                val args = s.substring(m.range.last + 1, close(s, m.range.last + 1, '(', ')') - 1)
                if (m.groupValues[1] == "dpadFocusable" && ("scaleOnFocus = true" in args || "onLightSurface = true" in args)) return@forEach
                // the composable this modifier decorates, past then/if/let wrappers
                var i = m.range.first
                var callee = ""
                for (step in 0 until 8) {
                    var depth = 0
                    while (i > 0) {
                        i--
                        val c = s[i]
                        if (c == ')') depth++ else if (c == '(') { if (depth == 0) break; depth-- }
                    }
                    var k = i - 1
                    while (k >= 0 && (s[k].isLetterOrDigit() || s[k] == '_')) k--
                    callee = s.substring(k + 1, i)
                    if (callee !in wrappers) break
                }
                val ce = close(s, i + 1, '(', ')')
                var b = ce
                while (b < s.length && (s[b] == ' ' || s[b] == '\t')) b++
                var body = if (b < s.length && s[b] == '{') s.substring(b, close(s, b + 1, '{', '}')) else ""
                if (callee in wrappers || !callee.first().isUpperCase()) {
                    // built into a val: the function it sits in
                    funHead.findAll(s.substring(0, m.range.first)).lastOrNull()?.let { fm ->
                        val k2 = s.indexOf('{', close(s, fm.range.last + 1, '(', ')'))
                        if (k2 != -1) body = s.substring(k2, close(s, k2 + 1, '{', '}'))
                        callee = "fun " + fm.groupValues[1]
                    }
                }
                val why = when {
                    callee in art -> "is art"
                    else -> artCall.find(body)?.let { "draws ${it.groupValues[1]}" }
                }
                if (why != null) {
                    out += "${file.name}:${s.substring(0, m.range.first).count { it == '\n' } + 1} ($callee: $why)"
                }
            }
        }
        return out.sorted()
    }

    @Test
    fun theArtFinderKnowsTheCardsThatWereWrong() {
        // the finder has to see these as art, or the check below means nothing
        for (name in listOf("CreditPosterCard", "PersonAvatar", "ReviewHeader", "SquareMediaCard", "PosterCard", "AlbumGridTile")) {
            assertTrue("$name draws art", name in art)
        }
    }

    @Test
    fun noPictureIsLitWithTheControlLook() {
        assertEquals(emptyList<String>(), misses())
    }
}
