package app.noctorium.lite

/** One of Noctorium's themes: the colours Lite draws with. */
class LiteTheme(val key: String, val name: String, val page: Int, val card: Int, val text: Int, val muted: Int, val accent: Int, val light: Boolean)

/** Every theme the bigger Noctoriums have, as Base's Themes.kt has them, and the accents that go over any of them. */
object Looks {
    /** Lite's own, as it has always been. */
    private val own = LiteTheme("", "Noctorium Lite", colour("0B0A10"), colour("17151F"), colour("F2EEFF"), colour("A39DB5"), colour("B47CFF"), false)

    val accents: List<Pair<String, Int?>> = listOf(
        "Theme's own" to null, "Violet" to colour("B47CFF"), "Magenta" to colour("FF6EC7"), "Ember" to colour("FF9757"),
        "Azure" to colour("5AB2FF"), "Mint" to colour("5FE3B0"),
    )

    val themes: List<LiteTheme> by lazy { listOf(own) + DATA.trim().lines().map(::read) }

    fun theme(key: String): LiteTheme = themes.firstOrNull { it.key == key } ?: own

    private fun read(line: String): LiteTheme = line.trim().split('|').let { p ->
        LiteTheme(p[0], p[1], colour(p[2]), colour(p[3]), colour(p[4]), colour(p[5]), colour(p[6]), p.size > 7)
    }

    private fun colour(hex: String): Int = 0xFF000000.toInt() or hex.toInt(16)

    /** Key, name, page, card, writing, quieter writing, accent, and L for a light one. */
    private const val DATA = """
NOCTORIUM_NIGHT|Night|000000|15101C|F8F4FF|CFC5DA|B47CFF
NOCTORIUM_DUSK|Dusk|0D0B12|1D1826|F3F1F8|C9C2D6|B47CFF
NOCTORIUM_DAY|Day|FAF7FF|ECE6F6|1A1425|5B5470|7C3AED|L
NOCTORIUM_OCEAN|Ocean|04101A|0E2436|EAF6FF|A9C6DA|3FB6F0
NOCTORIUM_FOREST|Forest|07110B|14261A|EEF7EF|B0C8B5|5FCB7E
NOCTORIUM_SUNSET|Sunset|160A12|2E1622|FFF1E8|DDB8B0|FF8A4C
NOCTORIUM_AMBER|Amber|0A0700|1C1405|FFE2B0|C79A4B|FF9F1A
NOCTORIUM_SAKURA|Sakura|FFF6F8|FBE3EA|3A1E28|7E5765|C2255C|L
NOCTORIUM_PAPER|Paper|F7F3EA|E9E2D2|2B2620|6B6156|8A4B2A|L
NOCTORIUM_CONTRAST|High contrast|000000|1A1A1A|FFFFFF|E6E6E6|FFC800
CRIMSON|Crimson|000000|170609|FFF1F3|D6B4BA|E0243F
CRIMSON_SCARLET|Scarlet (Crimson)|000000|230A0B|FFF4F1|E0BBB5|FF3B36
CRIMSON_GARNET|Garnet (Crimson)|000000|2A0B15|FAEAEE|CFA7B1|C81E45
CATPPUCCIN_LATTE|Latte (Catppuccin)|EFF1F5|CCD0DA|4C4F69|6C6F85|8839EF|L
CATPPUCCIN_FRAPPE|Frappé (Catppuccin)|303446|414559|C6D0F5|A5ADCE|CA9EE6
CATPPUCCIN_MACCHIATO|Macchiato (Catppuccin)|24273A|363A4F|CAD3F5|A5ADCB|C6A0F6
CATPPUCCIN_MOCHA|Mocha (Catppuccin)|1E1E2E|313244|CDD6F4|A6ADC8|CBA6F7
NORD|Nord|2E3440|434C5E|ECEFF4|D8DEE9|88C0D0
DRACULA|Dracula|282A36|44475A|F8F8F2|BFBFBF|BD93F9
GRUVBOX|Gruvbox|282828|3C3836|EBDBB2|A89984|FE8019
ROSE_PINE|Rosé Pine|191724|26233A|E0DEF4|908CAA|C4A7E7
TOKYO_NIGHT|Tokyo Night|1A1B26|24283B|C0CAF5|A9B1D6|7AA2F7
EVERFOREST_DARK|Everforest Dark|2D353B|3D484D|D3C6AA|9DA9A0|E69875
EVERFOREST_LIGHT|Everforest Light|FDF6E3|E6E2CC|4D5960|5F6C74|5E7A13|L
KANAGAWA|Kanagawa|1F1F28|2A2A37|DCD7BA|C8C093|7E9CD8
MONOKAI|Monokai|272822|3E3D32|F8F8F2|B5B19F|A6E22E
ONE_DARK|One Dark|282C34|3A3F4B|BCC3CF|9199A8|61AFEF
NIGHT_OWL|Night Owl|011627|1D3B53|D6DEEB|8FA9BF|82AAFF
AYU_DARK|Ayu Dark|0B0E14|1C212B|E6E1CF|8A9199|E6B450
AYU_LIGHT|Ayu Light|F8F9FA|EBEEF0|50565B|6E7378|A85400|L
SYNTHWAVE|Synthwave|262335|34294F|F4EEFF|B6A9D6|FF7EDB
SOLARIZED_DARK|Solarized Dark|002B36|0D3D49|EEE8D5|93A1A1|268BD2
SOLARIZED_LIGHT|Solarized Light|FDF6E3|E7E0C9|073642|586E75|268BD2|L
AFTERGLOW|Afterglow (Glow)|0B0A0A|1A1A1A|F6F2F1|A8A2A0|FFF7F4
CINDER|Cinder (Glow)|0B0A0A|1A1A1A|F6F2F1|A8A2A0|D93826
VELVET|Velvet (Glow)|0A0A0A|141414|F7F7F7|A7A7A7|FFFFFF
SMOKE|Smoke (Glow)|0A0A0A|141414|F7F7F7|A7A7A7|FFFFFF
AURORA|Aurora (Glow)|080B0B|151A1A|F2F7F6|A3ADAB|5FE0B7
EMBER|Ember (Glow)|0B0908|1B1613|F7F2EE|ADA39C|FF9A52
LAGOON|Lagoon (Glow)|070A0C|141A1F|F1F6F9|A1ABB3|57C7E8
NEBULA|Nebula (Glow)|0A080D|19151F|F5F1FA|A9A1B5|D29BFF
WINDOWS_98|98 (Windows)|C0C0C0|FFFFFF|000000|3A3A3A|000080|L
WINDOWS_98_NOCTORIUM|Noctorium 98 (Windows)|231B2E|0B0810|F8F4FF|CFC5DA|B47CFF
WINDOWS_XP|XP (Windows)|ECE9D8|FFFFFF|000000|4D4D4D|245EDC|L
"""
}
