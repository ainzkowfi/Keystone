package com.example.core.crypto

import java.security.SecureRandom
import kotlin.math.log2

enum class GeneratorMode {
    CHARACTERS,
    PASSPHRASE
}

data class PasswordOptions(
    val mode: GeneratorMode = GeneratorMode.CHARACTERS,
    val length: Int = 20,
    val includeUppercase: Boolean = true,
    val includeLowercase: Boolean = true,
    val includeDigits: Boolean = true,
    val includeSymbols: Boolean = true,
    val excludeAmbiguous: Boolean = false,
    val wordCount: Int = 5,
    val separator: String = "-",
    val capitalizeWords: Boolean = false
)

enum class PasswordStrength(val label: String) {
    WEAK("Weak"),
    FAIR("Fair"),
    STRONG("Strong"),
    VERY_STRONG("Very strong")
}

object PasswordGenerator {
    private val random = SecureRandom()

    private const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    private const val DIGITS = "0123456789"
    private const val SYMBOLS = "!@#\$%^&*()-_=+[]{};:,.<>?"
    private const val AMBIGUOUS = "0O1lI|"

    fun generate(options: PasswordOptions): String {
        return when (options.mode) {
            GeneratorMode.CHARACTERS -> generateCharacters(options)
            GeneratorMode.PASSPHRASE -> generatePassphrase(options)
        }
    }

    private fun generateCharacters(options: PasswordOptions): String {
        val pools = mutableListOf<String>()
        fun filterAmbiguous(src: String) =
            if (options.excludeAmbiguous) src.filterNot { it in AMBIGUOUS } else src

        if (options.includeUppercase) pools.add(filterAmbiguous(UPPER))
        if (options.includeLowercase) pools.add(filterAmbiguous(LOWER))
        if (options.includeDigits) pools.add(filterAmbiguous(DIGITS))
        if (options.includeSymbols) pools.add(filterAmbiguous(SYMBOLS))

        if (pools.isEmpty()) {
            pools.add(filterAmbiguous(LOWER))
        }

        val combined = pools.joinToString("")
        val targetLength = options.length.coerceIn(8, 64)
        val chars = CharArray(targetLength)

        // Guarantee at least one character from each enabled pool
        var idx = 0
        for (pool in pools) {
            if (idx < targetLength && pool.isNotEmpty()) {
                chars[idx++] = pool[random.nextInt(pool.length)]
            }
        }
        while (idx < targetLength) {
            chars[idx++] = combined[random.nextInt(combined.length)]
        }

        // Fisher-Yates shuffle with SecureRandom
        for (i in chars.lastIndex downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = chars[i]
            chars[i] = chars[j]
            chars[j] = tmp
        }
        return String(chars)
    }

    private fun generatePassphrase(options: PasswordOptions): String {
        val count = options.wordCount.coerceIn(3, 10)
        val words = List(count) {
            val w = DICEWARE_WORDS[random.nextInt(DICEWARE_WORDS.size)]
            if (options.capitalizeWords) w.replaceFirstChar { it.uppercaseChar() } else w
        }
        return words.joinToString(options.separator)
    }

    fun estimateEntropyBits(password: CharArray): Double {
        if (password.isEmpty()) return 0.0
        var hasLower = false
        var hasUpper = false
        var hasDigit = false
        var hasSymbol = false
        for (c in password) {
            when {
                c in 'a'..'z' -> hasLower = true
                c in 'A'..'Z' -> hasUpper = true
                c in '0'..'9' -> hasDigit = true
                else -> hasSymbol = true
            }
        }
        var pool = 0
        if (hasLower) pool += 26
        if (hasUpper) pool += 26
        if (hasDigit) pool += 10
        if (hasSymbol) pool += 32
        if (pool == 0) return 0.0
        return password.size * log2(pool.toDouble())
    }

    fun rateStrength(entropyBits: Double): PasswordStrength = when {
        entropyBits < 45.0 -> PasswordStrength.WEAK
        entropyBits < 65.0 -> PasswordStrength.FAIR
        entropyBits < 90.0 -> PasswordStrength.STRONG
        else -> PasswordStrength.VERY_STRONG
    }

    // Compact curated offline EFF-inspired memorable wordlist for diceware passphrases
    private val DICEWARE_WORDS = listOf(
        "acorn", "amber", "anchor", "anvil", "apricot", "arch", "argon", "armor", "arrow", "aspen",
        "atlas", "aurora", "autumn", "badge", "bamboo", "banjo", "barley", "basalt", "beacon", "beaver",
        "belfry", "berry", "birch", "bison", "blade", "blizzard", "blossom", "boulder", "bramble", "brass",
        "breeze", "briar", "bridge", "bronze", "brook", "brush", "bucket", "buckler", "buffalo", "canyon",
        "carbon", "caribou", "cascade", "castle", "cedar", "chalice", "chapel", "chariot", "cherry", "chisel",
        "cinder", "cipher", "citadel", "clamor", "clover", "cobalt", "cobble", "comet", "compass", "condor",
        "copper", "coral", "cornet", "cougar", "courtyard", "cradle", "crater", "creek", "crest", "crimson",
        "crystal", "cypress", "dagger", "dahlia", "damsel", "dawn", "delta", "desert", "diamond", "diode",
        "dolphin", "dominion", "dragon", "driftwood", "drizzle", "drum", "dune", "dynamo", "eagle", "ebony",
        "echo", "eclipse", "elder", "elm", "emerald", "ember", "engine", "epoch", "equinox", "ermine",
        "estuary", "ether", "evergreen", "fable", "falcon", "ferry", "fern", "fiddle", "fjord", "flannel",
        "flint", "flora", "flute", "forest", "forge", "fossil", "fountain", "fox", "frost", "furnace",
        "galaxy", "galleon", "garnet", "gazelle", "geyser", "glacier", "glade", "glider", "granite", "gravel",
        "griffin", "grove", "harbor", "harvest", "haven", "hawk", "hazel", "heather", "helmet", "hemlock",
        "herald", "hermit", "heron", "hickory", "horizon", "hornet", "hound", "hudson", "icicle", "indigo",
        "ingot", "inlet", "iron", "island", "ivory", "ivy", "jacket", "jade", "jaguar", "jasper",
        "javelin", "juniper", "kayak", "kestrel", "kettle", "keystone", "kiln", "kingdom", "kite", "knoll",
        "lagoon", "lantern", "larch", "lark", "laser", "laurel", "lava", "ledger", "legend", "lemon",
        "leopard", "lichen", "lighthouse", "lilac", "linden", "linen", "lion", "lizard", "locket", "locust",
        "lodestar", "lotus", "lumber", "lunar", "lute", "lynx", "magnet", "magpie", "mahogany", "mallet",
        "mammoth", "mandolin", "mango", "mantle", "maple", "marble", "marigold", "mariner", "marmot", "marsh",
        "meadow", "mercury", "mesa", "meteor", "mineral", "minnow", "mirage", "monarch", "monolith", "monsoon",
        "moonbeam", "moor", "mosaic", "moss", "mountain", "mulberry", "mustang", "myrtle", "nebula", "nectar",
        "needle", "nettle", "nimbus", "noble", "north", "nutmeg", "oak", "oasis", "obelisk", "obsidian",
        "ocean", "ocelot", "ochre", "octave", "olive", "omega", "onyx", "opal", "oracle", "orchard",
        "orchid", "oriole", "osprey", "otter", "outpost", "owl", "oxygen", "paddle", "pagoda", "palace",
        "panther", "papyrus", "paragon", "parcel", "parchment", "parrot", "pasture", "pebble", "pelican", "pendulum",
        "penguin", "pepper", "peregrine", "peridot", "petal", "pewter", "phantom", "phoenix", "pillar", "pine",
        "pinnacle", "pioneer", "pirate", "planet", "plaza", "plover", "plum", "plume", "pocket", "polar",
        "pollen", "pomegranate", "ponder", "poplar", "porcelain", "portal", "prairie", "prism", "prowess", "pulse",
        "puma", "pumpkin", "pyramid", "python", "quail", "quarry", "quartz", "quest", "quiver", "rabbit",
        "raccoon", "radiant", "radish", "rain", "ram", "ranger", "raptor", "raven", "redwood", "reef",
        "relic", "remedy", "ridge", "ripple", "river", "robin", "rocket", "rosemary", "ruby", "rudder",
        "runway", "russet", "sable", "saddle", "saffron", "sage", "sailor", "salmon", "sandstone", "sapphire",
        "saturn", "scarlet", "scepter", "schooner", "scorpion", "scroll", "sculptor", "seabird", "seal", "season",
        "sequoia", "serpent", "shadow", "shale", "shamrock", "shelter", "shield", "shimmer", "shipyard", "shore",
        "shutter", "sierra", "signal", "silver", "slate", "sledge", "snowfall", "solstice", "sonar", "sonnet",
        "sorrel", "sparrow", "spectrum", "sphinx", "spice", "spider", "spindle", "spire", "spruce", "squire",
        "starlight", "statue", "steeple", "stellar", "sterling", "steward", "stone", "stork", "storm", "strata",
        "stream", "stride", "summit", "sunbeam", "sundial", "sunset", "surge", "swallow", "sycamore", "symbol",
        "talisman", "tamarind", "tangent", "tangerine", "tapestry", "tarpon", "tavern", "tempest", "temple", "terra",
        "terrier", "thimble", "thistle", "thorn", "thrush", "thunder", "thyme", "tiger", "timber", "titan",
        "topaz", "torch", "torrent", "tortoise", "totem", "tower", "tracker", "trail", "treasure", "tremor",
        "trident", "trillium", "trophy", "tundra", "tunnel", "turbine", "turret", "turtle", "twilight", "typhoon",
        "umber", "umbra", "unicorn", "upward", "uranium", "urchin", "utopia", "valiant", "valley", "valor",
        "vanguard", "vanilla", "vapor", "vault", "vector", "velvet", "veranda", "vermilion", "vertex", "vessel",
        "vicar", "victory", "vigil", "viking", "village", "vineyard", "violet", "viper", "virtue", "vision",
        "visor", "volcano", "vortex", "voyager", "vulture", "waffle", "wagon", "walnut", "walrus", "warden",
        "warbler", "watch", "water", "waterfall", "wattle", "weaver", "wharf", "wheat", "whirlpool", "whisper",
        "whistle", "wildcat", "willow", "windmill", "window", "winter", "wisteria", "wizard", "wolf", "wombat",
        "woodland", "wren", "yarrow", "yonder", "zenith", "zephyr", "zircon", "zodiac"
    )
}
