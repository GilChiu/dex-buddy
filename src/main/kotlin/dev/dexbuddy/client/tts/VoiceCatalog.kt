package dev.dexbuddy.client.tts

/**
 * Voices the companion can speak with. Piper voices (the engine we download, 2023.11.14) start with a pitch and
 * buzz that suit the companion; Kokoro voices (sherpa-onnx + Kokoro-82M, downloaded on first pick) start with a
 * speaking speed that fits their personality and the "pocket" Dex sound.
 */
object VoiceCatalog {
    class Preset(
        val voice: String, val speaker: Int, val pitch: Double, val buzz: Double, val license: String, val about: String,
        val engine: String = "piper", val speed: Double = 1.05, val sound: String = "",
    ) {
        /** Switches [t] to this voice. Leaves volume, whisper and on/off alone. */
        fun applyTo(t: dev.dexbuddy.client.TtsSettings) {
            t.engine = engine; t.voice = voice; t.speaker = speaker; t.pitch = pitch; t.buzz = buzz
            t.speed = speed; t.sound = sound
        }
    }

    /** The voice every player starts with, and the one BuddyConfig moves existing players to once. */
    const val DEFAULT_PRESET = "bella-bee"

    private fun kokoro(voice: String, speed: Double, about: String) =
        Preset(voice, -1, 1.0, 0.0, "Apache 2.0 (Kokoro-82M by hexgrad)", about, engine = "kokoro", speed = speed, sound = "pocket")

    val presets: Map<String, Preset> = linkedMapOf(
        "ljspeech" to Preset("en_US-ljspeech-medium", -1, 1.22, 0.28, "public domain", "clear female voice, strong effect"),
        "ljspeech-light" to Preset("en_US-ljspeech-medium", -1, 1.10, 0.12, "public domain", "same voice, gentler effect"),
        "kristin" to Preset("en_US-kristin-medium", -1, 1.15, 0.15, "public domain", "warm female voice"),
        "bryce" to Preset("en_US-bryce-medium", -1, 1.28, 0.18, "public domain", "male voice pitched up"),
        "libritts" to Preset("en_US-libritts_r-medium", 14, 1.12, 0.12, "CC BY 4.0 (credit LibriTTS-R)", "904 speakers: pick with /dexbuddy voice speaker <0-903>"),
        // Kokoro: much more natural, one-time 345 MB download.
        "honey" to kokoro("af_heart", 1.0, "Kokoro: warm best friend"),
        "bella" to kokoro("af_bella", 1.1, "Kokoro: bubbly cheerleader"),
        "whisper" to kokoro("af_nicole", 0.92, "Kokoro: soft and secretive"),
        "skye" to kokoro("af_sky", 0.92, "Kokoro: dreamy and airy"),
        "jessie" to kokoro("af_jessica", 1.0, "Kokoro: sassy and playful"),
        "river" to kokoro("af_river", 1.0, "Kokoro: calm and kind"),
        "melody" to kokoro("af_aoede", 1.0, "Kokoro: sing-song and sweet"),
        "kora" to kokoro("af_kore", 1.0, "Kokoro: confident adventurer"),
        "emma" to kokoro("bf_emma", 1.0, "Kokoro: polite British helper"),
        "bella-bee" to kokoro("bf_isabella", 1.1, "Kokoro: cheeky British"),
        "lily" to kokoro("bf_lily", 0.92, "Kokoro: tiny British sweetheart"),
        "puck" to kokoro("am_puck", 1.1, "Kokoro: mischievous little gremlin"),
    )

    /**
     * Dex sounds: what turns a voice into the companion's. Pitch raises the voice and shrinks it to match (a smaller
     * creature); the rest is a little speaker (filters), a metal ring (short echoes), and robot flutter and buzz.
     */
    class Sound(
        val id: String, val about: String, val pitch: Double, val buzz: Double = 0.0,
        val highPass: Double = 0.0, val lowPass: Double = 0.0, val peakHz: Double = 0.0, val peakQ: Double = 1.0, val peakDb: Double = 0.0,
        /** Short echoes: delay in ms to how loud (0..1). */
        val echoes: List<Pair<Double, Double>> = emptyList(),
        val tremoloHz: Double = 0.0, val tremoloDepth: Double = 0.0,
    )

    val sounds: Map<String, Sound> = linkedMapOf(
        "natural" to Sound("natural", "the voice as it is", 1.0),
        "pocket" to Sound("pocket", "a little higher and smaller: a pocket-sized creature", 1.26, peakHz = 3000.0, peakDb = 3.0),
        "squeaky" to Sound("squeaky", "much higher: tiny and squeaky", 1.5, peakHz = 3500.0, peakDb = 2.0),
        "dexchip" to Sound("dexchip", "out of a little Dex speaker, with a faint metal ring", 1.19,
            highPass = 380.0, lowPass = 6500.0, peakHz = 2400.0, peakQ = 1.2, peakDb = 5.0, echoes = listOf(7.0 to 0.35)),
        "robo" to Sound("robo", "a light robot buzz and shimmer", 1.26, buzz = 0.3,
            highPass = 220.0, echoes = listOf(5.0 to 0.45, 11.0 to 0.25), tremoloHz = 32.0, tremoloDepth = 0.2),
    )

    /**
     * Cobblemon names the voices tend to mangle, respelled the way they sound. Built in (not saved to the
     * config) so every player gets new entries on update; players can still override any of them.
     */
    val NAME_PRONUNCIATIONS: Map<String, String> = linkedMapOf(
        "Gardevoir" to "Gar de vwar",
        "Rayquaza" to "Ray kwah zah",
        "Gyarados" to "Gyara dose",
        "Mimikyu" to "Mimmy kyoo",
        "Eevee" to "Ee vee",
        "Pikachu" to "Peeka choo",
        "Lucario" to "Loo kar ee oh",
        "Greninja" to "Gruh ninja",
        "Ninetales" to "Nine tails",
        "Arcanine" to "Arka nine",
        "Sylveon" to "Sil vee on",
        "Umbreon" to "Um bree on",
        "Espeon" to "Ess pee on",
        "Vaporeon" to "Vuh por ee on",
        "Jolteon" to "Jole tee on",
        "Flareon" to "Flair ee on",
        "Leafeon" to "Lee fee on",
        "Glaceon" to "Glay see on",
        "Togepi" to "Toe geh pee",
        "Tyranitar" to "Tie ran ih tar",
        "Metagross" to "Metta gross",
        "Ralts" to "Rawlts",
        "Kirlia" to "Keer lee ah",
        "Gallade" to "Guh layd",
        "Zoroark" to "Zor oh ark",
        "Hydreigon" to "High dry gon",
        "Volcarona" to "Vol kuh roh nuh",
        "Aegislash" to "Ee jis lash",
        "Psyduck" to "Sigh duck",
        "Xerneas" to "Zur nee us",
        "Yveltal" to "Ee vel tal",
        "Zygarde" to "Zy guard",
        "Arceus" to "Ark ee us",
        "Celebi" to "Sell eh bee",
        "Jirachi" to "Jeer ah chee",
        "Ho-Oh" to "Hoe oh",
        "Lugia" to "Loo gee ah",
        "Suicune" to "Swee koon",
        "Entei" to "En tay",
        "Raikou" to "Rye koo",
        "Kyogre" to "Kai oh gur",
        "Groudon" to "Grow don",
        "Giratina" to "Gear uh tee nuh",
        "Dialga" to "Dee al guh",
        "Palkia" to "Pal kee uh",
        "Reshiram" to "Resh ih ram",
        "Zekrom" to "Zeck rom",
        "Kyurem" to "Kai yur em",
        "Solgaleo" to "Sol gah lay oh",
        "Lunala" to "Loo nah lah",
        "Necrozma" to "Neh kroz muh",
        "Zacian" to "Zah see an",
        "Zamazenta" to "Zah mah zen tuh",
        "Eternatus" to "Ee ter nah tus",
        "Koraidon" to "Kor eye don",
        "Miraidon" to "Meer eye don",
        "Sprigatito" to "Sprig uh tee toe",
        "Fuecoco" to "Fway koko",
        "Quaxly" to "Kwacks lee",
        "Tinkaton" to "Tink uh ton",
        "Corviknight" to "Cor vih knight",
    )

    const val SAMPLE_LINE = "Hey Trainer, I'm Volty! Garchomp is weak to Ice, four times over. Want to go find a shiny together?"

    /** Max speaker id for multi-speaker voices we know about. */
    fun speakerCount(voice: String): Int = if (voice.contains("libritts_r")) 904 else 1
}
