package dev.dexbuddy.client.tts

import dev.dexbuddy.client.DexBuddyClient
import java.net.URLClassLoader

/** What turns a line of text into audio: Piper (a program we talk to) or Kokoro (a library loaded in game). */
interface SpeechEngine {
    fun warm()
    /** [speed] multiplies the engine's normal speed (Kokoro only; Piper's is fixed when it starts). */
    fun synthesize(text: String, speed: Double = 1.0): Clip?
    fun stop()
}

/**
 * Kokoro-82M through sherpa-onnx, in the game's own process. The library is downloaded (KokoroInstaller), so it's
 * loaded through its own class loader and called by reflection; it keeps the model in memory (about 0.5 GB) while
 * a Kokoro voice is in use. American voices read with the US dictionary, British ones (bf_, bm_) with the UK one.
 * Single-threaded use only (the TTS worker).
 */
class KokoroEngine(val voice: String, private val threads: Int) : SpeechEngine {
    private var tts: Any? = null
    private val speaker = SPEAKERS.indexOf(voice).coerceAtLeast(0)
    private val british = voice.startsWith("b")

    fun matches(voice: String, threads: Int) = this.voice == voice && this.threads == threads

    override fun warm() { if (tts == null) start() }

    private fun start() {
        val dir = KokoroInstaller.modelDir.toString()
        val cl = loader()
        fun cls(n: String) = Class.forName("com.k2fsa.sherpa.onnx.$n", true, cl)
        fun build(builder: Any, vararg sets: Pair<String, Any>): Any {
            for ((name, v) in sets) {
                val t = when (v) { is Int -> Int::class.javaPrimitiveType; is Float -> Float::class.javaPrimitiveType; else -> v.javaClass }
                builder.javaClass.getMethod(name, t).invoke(builder, v)
            }
            return builder.javaClass.getMethod("build").invoke(builder)
        }
        val kokoro = build(cls("OfflineTtsKokoroModelConfig\$Builder").getConstructor().newInstance(),
            "setModel" to "$dir/model.onnx", "setVoices" to "$dir/voices.bin", "setTokens" to "$dir/tokens.txt",
            "setDataDir" to "$dir/espeak-ng-data", "setLexicon" to "$dir/" + (if (british) "lexicon-gb-en.txt" else "lexicon-us-en.txt"),
            // espeak-ng's plain "en" is British English; it only reads words the dictionary doesn't have.
            "setLang" to (if (british) "en" else "en-us"))
        val modelBuilder = cls("OfflineTtsModelConfig\$Builder").getConstructor().newInstance()
        modelBuilder.javaClass.getMethod("setKokoro", cls("OfflineTtsKokoroModelConfig")).invoke(modelBuilder, kokoro)
        val model = build(modelBuilder, "setNumThreads" to threads.coerceIn(1, 16))
        val configBuilder = cls("OfflineTtsConfig\$Builder").getConstructor().newInstance()
        configBuilder.javaClass.getMethod("setModel", cls("OfflineTtsModelConfig")).invoke(configBuilder, model)
        val config = configBuilder.javaClass.getMethod("build").invoke(configBuilder)
        val t0 = System.nanoTime()
        tts = cls("OfflineTts").getConstructor(cls("OfflineTtsConfig")).newInstance(config)
        DexBuddyClient.LOG.info("[dexbuddy] Kokoro voice engine started ({}, {} ms)", voice, (System.nanoTime() - t0) / 1_000_000)
    }

    override fun synthesize(text: String, speed: Double): Clip? {
        val line = text.replace(Regex("\\s+"), " ").trim()
        if (line.isEmpty()) return null
        return try {
            if (tts == null) start()
            val t = tts!!
            val audio = t.javaClass.getMethod("generate", String::class.java, Int::class.javaPrimitiveType, Float::class.javaPrimitiveType)
                .invoke(t, line, speaker, speed.coerceIn(0.5, 2.0).toFloat())
            val samples = audio.javaClass.getMethod("getSamples").invoke(audio) as FloatArray
            val rate = audio.javaClass.getMethod("getSampleRate").invoke(audio) as Int
            if (samples.isEmpty()) return null
            Clip(ShortArray(samples.size) { (samples[it] * 32767f).toInt().coerceIn(-32768, 32767).toShort() }, rate)
        } catch (e: Throwable) {
            val cause = (e as? java.lang.reflect.InvocationTargetException)?.targetException ?: e
            DexBuddyClient.LOG.warn("[dexbuddy] Kokoro voice failed: {}", cause.toString())
            if (cause is UnsatisfiedLinkError || cause is LinkageError) throw IllegalStateException("this computer blocked the Kokoro engine (${cause.message?.take(120)})")
            null
        }
    }

    override fun stop() {
        val t = tts ?: return
        tts = null
        try { t.javaClass.getMethod("release").invoke(t) } catch (_: Throwable) {}
    }

    companion object {
        /** Speaker ids of Kokoro v1.0 as packaged by sherpa-onnx (its voices.bin order). */
        val SPEAKERS = listOf(
            "af_alloy", "af_aoede", "af_bella", "af_heart", "af_jessica", "af_kore", "af_nicole", "af_nova", "af_river", "af_sarah", "af_sky",
            "am_adam", "am_echo", "am_eric", "am_fenrir", "am_liam", "am_michael", "am_onyx", "am_puck", "am_santa",
            "bf_alice", "bf_emma", "bf_isabella", "bf_lily", "bm_daniel", "bm_fable", "bm_george", "bm_lewis",
        )

        /** One class loader for the whole game: native code can only be loaded into one. */
        @Volatile private var classLoader: ClassLoader? = null

        @Synchronized private fun loader(): ClassLoader = classLoader ?: URLClassLoader(
            "dexbuddy-kokoro", KokoroInstaller.jars().map { it.toUri().toURL() }.toTypedArray(), KokoroEngine::class.java.classLoader,
        ).also { classLoader = it }
    }
}
