package net.ssync.player.skins

/** the skins that come with the app. the first is how Now Playing has always looked */
object SkinShelf {
    val DEFAULT = Skin("cover", "Cover")

    private const val WALNUT = "#2A1A10"
    private const val PAPER = "#F3EFE6"

    val ALL: List<Skin> = listOf(
        DEFAULT,
        Skin("glow", "Glow", back = SkinBack("glow", listOf("\$main*0.16", "\$main", "\$accent"), grain = true), accent = "\$accent+0.3", corner = 30),
        Skin("sharp", "Sharp", back = SkinBack("flat", listOf("#000000")), accent = "#FFFFFF", seek = "line", font = "condensed", corner = 0),
        Skin("paper", "Paper", back = SkinBack("flat", listOf(PAPER)), ink = "#1C1A17", accent = "\$main*0.7", seek = "line", font = "serif", corner = 4),
        Skin("bedside", "Bedside", back = SkinBack("flat", listOf("#050302")), ink = "#B9743A", accent = "#8A4A1E", seek = "line", corner = 14),

        Skin("poster", "Poster", stage = "poster", back = SkinBack("flat", listOf("\$main*0.18"))),
        Skin("magazine", "Magazine", stage = "poster", back = SkinBack("flat", listOf(PAPER)), ink = "#141210", accent = "\$main*0.65", seek = "line", font = "serif"),
        Skin("backstage", "Backstage", stage = "poster", back = SkinBack("fade", listOf("\$accent*0.22", "#000000"), grain = true), accent = "\$accent+0.2", seek = "ticks", font = "condensed"),

        Skin(
            "instant", "Instant", stage = "polaroid", back = SkinBack("blur", listOf("#20160E"), dim = 0.45f), accent = "#F6C177", seek = "line", font = "hand",
            parts = mapOf("paper" to "#F7F3EA", "pen" to "#2B2A33"),
        ),
        Skin(
            "darkroom", "Darkroom", stage = "polaroid", back = SkinBack("glow", listOf("#120203", "#7A0F12", "#3B0608"), grain = true), accent = "#FF5C54", seek = "dots", font = "hand",
            parts = mapOf("paper" to "#17100F", "pen" to "#FF8A80"),
        ),

        Skin(
            "turntable", "Turntable", stage = "vinyl", back = SkinBack("fade", listOf(WALNUT, "#0B0705"), grain = true), accent = "#F2B66D", font = "serif",
            parts = mapOf("plate" to "#3A2616", "record" to "#0C0C0E", "arm" to "#D9D4CB"),
        ),
        Skin(
            "clear-wax", "Clear Wax", stage = "vinyl", back = SkinBack("glow", listOf("\$main*0.14", "\$main*0.7", "\$accent*0.7")), accent = "\$accent+0.3",
            parts = mapOf("plate" to "#FFFFFF@0.07", "record" to "\$main@0.72", "arm" to "#F4F4F7"),
        ),
        Skin(
            "white-label", "White Label", stage = "vinyl", back = SkinBack("flat", listOf("#E9E7E2")), ink = "#17171A", accent = "#D6402B", seek = "ticks", font = "condensed",
            parts = mapOf("plate" to "#D9D6CF", "record" to "#1A1A1D", "arm" to "#8C8A86"),
        ),
        Skin(
            "gold-record", "Gold Record", stage = "vinyl", back = SkinBack("fade", listOf("#2B0D16", "#0A0306")), accent = "#F5CF6B", font = "serif",
            parts = mapOf("plate" to "#3B1220", "record" to "#C9962E", "arm" to "#F3E3B3"),
        ),

        Skin(
            "chrome-90", "Chrome 90", stage = "cassette", back = SkinBack("fade", listOf("#2C2F36", "#0C0D10")), accent = "#FF8A3D", seek = "ticks", font = "mono",
            parts = mapOf("shell" to "#1E2024", "label" to "#E9E4D6", "lines" to "#C24B2E", "pen" to "#24242B", "window" to "#0B0C0E", "reel" to "#F1EFEA"),
        ),
        Skin(
            "mixtape", "Mixtape", stage = "cassette", back = SkinBack("blur", listOf("#1A1420"), dim = 0.5f), accent = "#FFD166", seek = "line", font = "hand",
            parts = mapOf("shell" to "#EDEAE2", "label" to "#FFFDF5", "lines" to "#7FB7D6", "pen" to "#1F3A8A", "window" to "#CFCBC0", "reel" to "#FFFFFF"),
        ),
        Skin(
            "neon-tape", "Neon Tape", stage = "cassette", back = SkinBack("glow", listOf("#0B0320", "#FF2E93", "#1FD1F9")), accent = "#2DE2E6", font = "condensed",
            parts = mapOf("shell" to "#FF2E93@0.55", "label" to "#160735", "lines" to "#2DE2E6", "pen" to "#F9F871", "window" to "#0B0320@0.75", "reel" to "#F9F871"),
        ),
        Skin(
            "cover-tape", "Cover Tape", stage = "cassette", back = SkinBack("fade", listOf("\$main*0.3", "#07080C")),
            parts = mapOf("shell" to "\$main*0.55", "label" to "#F5F2EA", "lines" to "\$accent", "pen" to "#1D1D22", "window" to "#08090C", "reel" to "#F1EFEA"),
        ),

        Skin(
            "studio-reel", "Studio Reel", stage = "reel", back = SkinBack("fade", listOf("#3B3E44", "#121316")), accent = "#FFB454", seek = "ticks", font = "condensed",
            parts = mapOf("plate" to "#A9ADB3", "reel" to "#E3E5E8", "tape" to "#4A2C1C", "needle" to "#D6402B", "face" to "#F4EBCF", "mark" to "#26221B"),
        ),
        Skin(
            "black-reel", "Black Reel", stage = "reel", back = SkinBack("flat", listOf("#0A0A0C")), accent = "\$main+0.3", seek = "ticks", font = "mono",
            parts = mapOf("plate" to "#17181B", "reel" to "#2B2D32", "tape" to "#6B4028", "needle" to "\$main+0.2", "face" to "#101114", "mark" to "#D8D8DC"),
        ),

        Skin("compact-disc", "Compact Disc", stage = "disc", back = SkinBack("glow", listOf("#0A0C12", "\$main*0.6", "\$accent*0.5")), accent = "#BFE7FF", seek = "line", parts = mapOf("disc" to "#D7DBE2", "shine" to "#FFFFFF")),
        Skin("burned-disc", "Burned Disc", stage = "disc", back = SkinBack("flat", listOf("#12231B")), accent = "#7CE0A3", seek = "dots", font = "hand", parts = mapOf("disc" to "#BFD8C4", "shine" to "#E9FFF1", "pen" to "#16251C")),

        Skin(
            "cream-meters", "Cream Meters", stage = "meters", back = SkinBack("fade", listOf("#4A2F1C", "#160D07"), grain = true), accent = "#F2B66D", seek = "ticks", font = "serif",
            parts = mapOf("case" to "#2A1A10", "face" to "#F6EBCB", "mark" to "#2B2116", "needle" to "#B3261E"),
        ),
        Skin(
            "blue-glass", "Blue Glass", stage = "meters", back = SkinBack("flat", listOf("#030507")), accent = "#46C7FF", seek = "line", font = "condensed",
            parts = mapOf("case" to "#0B0E12", "face" to "#0A6FB8", "mark" to "#DDF4FF", "needle" to "#FFFFFF"),
        ),
        Skin(
            "cover-meters", "Cover Meters", stage = "meters", back = SkinBack("blur", listOf("#08090F"), dim = 0.7f),
            parts = mapOf("case" to "#0B0C12@0.8", "face" to "\$main*0.45", "mark" to "#FFFFFF", "needle" to "\$accent+0.3"),
        ),

        Skin(
            "fm-dial", "FM Dial", stage = "tuner", back = SkinBack("fade", listOf("#3A2416", "#0E0805"), grain = true), accent = "#FFB454", seek = "ticks", font = "condensed",
            parts = mapOf("case" to "#24150C", "face" to "#F2D9A0", "mark" to "#3A2413", "needle" to "#D6402B"),
        ),
        Skin(
            "night-drive", "Night Drive", stage = "tuner", back = SkinBack("glow", listOf("#05060F", "#B0125B", "#1B2A8A")), accent = "#38E1C6", seek = "dots", font = "mono",
            parts = mapOf("case" to "#070914", "face" to "#04120F", "mark" to "#38E1C6", "needle" to "#FF3D7F"),
        ),

        Skin("orbit", "Orbit", stage = "orbit", back = SkinBack("glow", listOf("#06070D", "\$main*0.8", "\$accent*0.6")), accent = "\$accent+0.25", seek = "dots"),
        Skin("halo", "Halo", stage = "orbit", back = SkinBack("flat", listOf("#F5F5F7")), ink = "#1B1B1F", accent = "\$main*0.8", seek = "line"),

        Skin("headline", "Headline", stage = "type", back = SkinBack("flat", listOf("\$main*0.42")), accent = "#FFFFFF", seek = "line", font = "condensed", corner = 6),
        Skin("terminal", "Terminal", stage = "type", back = SkinBack("flat", listOf("#020A05")), ink = "#4BFF8B", accent = "#4BFF8B", seek = "ticks", font = "mono", corner = 0),

        Skin(
            "desktop-95", "Desktop 95", stage = "desktop", back = SkinBack("flat", listOf("#0E7C7B")),
            parts = mapOf("face" to "#C4C7CB", "title" to "#101A8A", "title2" to "#3D7BD9", "played" to "#1414C8", "ahead" to "#2CC9D2"),
        ),
        Skin(
            "cover-desktop", "Cover Desktop", stage = "desktop", back = SkinBack("blur", listOf("#0A0B10"), dim = 0.25f),
            parts = mapOf("face" to "#CFCBC6", "title" to "\$main*0.75", "title2" to "\$accent*0.8", "played" to "\$main*0.8", "ahead" to "\$accent+0.2"),
        ),
        Skin(
            "night-shift", "Night Shift", stage = "desktop", back = SkinBack("flat", listOf("#0B0D12")),
            parts = mapOf("face" to "#4B505B", "title" to "#0F3D2A", "title2" to "#1E8A54", "paper" to "#0A120D", "ink" to "#8DFFB0", "played" to "#28D86A", "ahead" to "#1D5C38", "lamp" to "#3DFF7C"),
        ),
        Skin(
            "ketchup-mustard", "Ketchup & Mustard", stage = "desktop", back = SkinBack("flat", listOf("#F5D90A")),
            parts = mapOf("face" to "#E8402A", "title" to "#111111", "paper" to "#FFF6C2", "ink" to "#1A0A06", "played" to "#C4160A", "ahead" to "#F2A71B", "lamp" to "#FFD91A"),
        ),
        Skin(
            "bubblegum-95", "Bubblegum 95", stage = "desktop", back = SkinBack("glow", listOf("#5B2A86", "#FF9BD2", "#8FD8FF")),
            parts = mapOf("face" to "#EFC7DE", "title" to "#A2327E", "title2" to "#F07AB8", "played" to "#C2338C", "ahead" to "#8FB9F2", "lamp" to "#FF8AD8"),
        ),

        Skin(
            "pocket-chalk", "Pocket Chalk", stage = "pocket", back = SkinBack("blur", listOf("#101114"), dim = 0.45f),
            parts = mapOf("body" to "#F3F4F1", "body2" to "#CFD2CE", "wheel" to "#DEE0DD", "key" to "#F3F4F1"),
        ),
        Skin(
            "pocket-coal", "Pocket Coal", stage = "pocket", back = SkinBack("glow", listOf("#08090B", "\$main*0.6", "\$accent*0.5")),
            parts = mapOf("body" to "#2A2C31", "body2" to "#131417", "wheel" to "#1C1E22", "key" to "#2F3238", "signs" to "#B9BEC8", "paper" to "#0C0D10", "ink" to "#F2F4F8", "bar" to "\$main*0.85", "frame" to "#000000"),
        ),
        Skin(
            "pocket-cover", "Pocket Cover", stage = "pocket", back = SkinBack("flat", listOf("#0A0B0E")),
            parts = mapOf("body" to "\$main*0.9", "body2" to "\$main*0.55", "wheel" to "#F4F4F4", "key" to "\$main*0.8", "signs" to "#6B6E76", "bar" to "\$accent*0.8"),
        ),
        Skin(
            "pocket-2001", "Pocket 2001", stage = "pocket", font = "mono", back = SkinBack("fade", listOf("#8C98A4", "#3A424C")),
            parts = mapOf("body" to "#F7F7F4", "body2" to "#DADCDD", "wheel" to "#ECECEA", "key" to "#F7F7F4", "paper" to "#C3D3E6", "ink" to "#16233A", "frame" to "#A9B0B8"),
        ),
        Skin(
            "pocket-lime", "Pocket Lime", stage = "pocket", font = "mono", back = SkinBack("flat", listOf("#24301A")),
            parts = mapOf("body" to "#B6D957", "body2" to "#7FA62E", "wheel" to "#F0F2E6", "key" to "#C8E472", "signs" to "#5E6B3A", "paper" to "#A9BE86", "ink" to "#1C2A12", "frame" to "#5F7A24"),
        ),

        Skin("silver-stack", "Silver Stack", stage = "rack", back = SkinBack("flat", listOf("#0C0B0A"))),
        Skin(
            "black-stack", "Black Stack", stage = "rack", back = SkinBack("flat", listOf("#08080A")),
            parts = mapOf("metal" to "#26282C", "key" to "#3B3E44", "print" to "#D8DBE0", "wood" to "#17181A", "glow" to "#FFB347", "warn" to "#FF5A3C", "face" to "#F0DFB2"),
        ),
        Skin(
            "champagne-stack", "Champagne Stack", stage = "rack", back = SkinBack("flat", listOf("#120E0A")),
            parts = mapOf("metal" to "#D6C49C", "key" to "#E5D8B8", "print" to "#3B2E1A", "wood" to "#6B3F22", "glow" to "#7FE7FF", "face" to "#FFF1CC"),
        ),
        Skin(
            "blue-needles", "Blue Needles", stage = "rack", back = SkinBack("flat", listOf("#050608")),
            parts = mapOf("metal" to "#15171B", "key" to "#C8CDD4", "print" to "#8FD0FF", "wood" to "#0B0C0E", "glow" to "#46E08A", "face" to "#0E4C8A", "mark" to "#CFE9FF", "needle" to "#FF4A3A"),
        ),
        Skin(
            "cover-stack", "Cover Stack", stage = "rack", back = SkinBack("flat", listOf("#08080A")),
            parts = mapOf("metal" to "\$main*0.7", "key" to "\$main*0.95", "wood" to "\$main*0.35", "glow" to "\$accent+0.3", "face" to "#F6EEDD", "needle" to "\$accent*0.7"),
        ),

        Skin("snow-globe", "Snow Globe", stage = "globe", back = SkinBack("glow", listOf("#0A1526", "#4F7FB8", "#C9DDF2@0.6")), accent = "#CFE6FF", seek = "dots", font = "script", parts = mapOf("base" to "#4A2F1C", "snow" to "#FFFFFF")),
    )

    fun find(id: String?, own: List<Skin> = emptyList()): Skin =
        own.firstOrNull { it.id == id } ?: ALL.firstOrNull { it.id == id } ?: DEFAULT

    /** a free id for a skin called [name] */
    fun idFor(name: String, taken: Collection<String>): String {
        val plain = name.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("")
            .replace(Regex("-+"), "-").trim('-').take(34).trim('-').ifEmpty { "skin" }
        if (plain !in taken) return plain
        return generateSequence(2) { it + 1 }.map { "$plain-$it" }.first { it !in taken }
    }
}
