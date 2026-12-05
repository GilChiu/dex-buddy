package dev.dexbuddy.client.tts

import dev.dexbuddy.client.DexBuddyClient
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Duration

/**
 * Fetches the Kokoro voice engine the first time a Kokoro voice is picked, into <game dir>/dexbuddy/kokoro/:
 * sherpa-onnx (Apache 2.0, the library that runs the model, with espeak-ng inside for words it doesn't know)
 * and Kokoro-82M v1.0 (Apache 2.0, hexgrad) as packaged by sherpa-onnx. Nothing is shipped in the mod jar.
 * Every download is checked against the hash below and thrown away if it doesn't match.
 */
object KokoroInstaller {
    /** 1.13.x still turns unknown words (most Cobblemon names) into sounds with espeak-ng; 2.x skips them. */
    private const val SHERPA = "1.13.8"
    private const val RELEASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$SHERPA/"
    private const val MODEL_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-multi-lang-v1_0.tar.bz2"
    private const val MODEL_SHA = "60703707bc05ccd48d60e1eb723f38b07d6e474795a0b6a588d7220400e0f7a4"

    private val SHA256 = mapOf(
        "sherpa-onnx-jvm-$SHERPA.jar" to "77b7b047fade4eadada96b568eb92615049aaf1dc317c7244e46c1ea38b9a63b",
        "sherpa-onnx-native-lib-win-x64-$SHERPA.jar" to "33fbdbd5410e9ba9bdda94aa164ec8f7825bb49246420d8ce9bdd88219d97039",
        "sherpa-onnx-native-lib-win-arm64-$SHERPA.jar" to "986660bef51f0ca4f5635b763c172c64bb056eabebcd319f42185d7b23337fb8",
        "sherpa-onnx-native-lib-osx-x64-$SHERPA.jar" to "9190c28951d85efdbd376bae6b6dff12993311ad605945289e8459bf9c886a96",
        "sherpa-onnx-native-lib-osx-aarch64-$SHERPA.jar" to "42e272180c8836127f024f3335d7afcdfb30fe0164b78330d5d449034e34ce34",
        "sherpa-onnx-native-lib-linux-x64-$SHERPA.jar" to "30c93b59381113f9c20aedbbf9fc1ad399158f6bc03dddc0f8934a6e28e069ba",
        "sherpa-onnx-native-lib-linux-aarch64-$SHERPA.jar" to "5123d2e48ae1a7ce82ba89ce153906c651bf418a63db2f7dff82265e6d49c104",
    )

    val dir: Path = PiperInstaller.root.resolve("kokoro")
    private val libDir: Path = dir.resolve("lib")
    val modelDir: Path = dir.resolve("kokoro-multi-lang-v1_0")
    private val done: Path = modelDir.resolve(".complete")

    /** What we keep from the model archive (it also carries Chinese dictionaries we don't need). */
    private fun wanted(name: String): Boolean {
        val n = name.substringAfter('/')
        return n in setOf("model.onnx", "voices.bin", "tokens.txt", "lexicon-us-en.txt", "lexicon-gb-en.txt", "LICENSE", "README.md") ||
            n.startsWith("espeak-ng-data/")
    }

    private val http: HttpClient = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS).connectTimeout(Duration.ofSeconds(15)).build()

    /** sherpa-onnx's name for this computer, or null when it has no build for it. */
    private fun platform(): String? {
        val os = System.getProperty("os.name").lowercase()
        val arm = System.getProperty("os.arch").lowercase().let { it.contains("aarch64") || it.contains("arm64") }
        return when {
            os.contains("win") -> if (arm) "win-arm64" else "win-x64"
            os.contains("mac") -> if (arm) "osx-aarch64" else "osx-x64"
            os.contains("linux") -> if (arm) "linux-aarch64" else "linux-x64"
            else -> null
        }
    }

    fun jars(): List<Path> = listOfNotNull(
        libDir.resolve("sherpa-onnx-jvm-$SHERPA.jar"),
        platform()?.let { libDir.resolve("sherpa-onnx-native-lib-$it-$SHERPA.jar") },
    )

    fun isInstalled(): Boolean = jars().size == 2 && jars().all { Files.isRegularFile(it) } && Files.isRegularFile(done)

    /** Downloads whatever is missing. [progress] gets short status lines. Throws on failure. */
    fun install(progress: (String) -> Unit) {
        val plat = platform() ?: error("Kokoro has no build for this computer (${System.getProperty("os.name")} ${System.getProperty("os.arch")})")
        Files.createDirectories(libDir)
        for (jar in jars()) {
            if (Files.isRegularFile(jar)) continue
            val name = jar.fileName.toString()
            if (name.contains("native")) progress("Downloading the Kokoro engine for $plat (about 10 MB)...")
            val tmp = jar.resolveSibling("$name.part")
            try {
                val sha = download(RELEASE + name) { input -> Files.copy(input, tmp, StandardCopyOption.REPLACE_EXISTING) }
                if (sha != SHA256[name]) error("the voice engine download didn't match (damaged or changed), so it wasn't installed")
                Files.move(tmp, jar, StandardCopyOption.REPLACE_EXISTING)
            } finally { Files.deleteIfExists(tmp) }
        }
        if (!Files.isRegularFile(done)) {
            progress("Downloading the Kokoro voices (one time, about 335 MB)...")
            // Unpacked straight from the download, so the archive never sits on disk. If its hash is off at the
            // end, what was unpacked is deleted.
            deleteTree(modelDir)
            Files.createDirectories(modelDir)
            try {
                val sha = download(MODEL_URL) { input -> untar(input) }
                if (sha != MODEL_SHA) error("the voice download didn't match (damaged or changed), so it wasn't installed")
                Files.writeString(done, MODEL_SHA)
            } catch (e: Exception) {
                deleteTree(modelDir)
                throw e
            }
        }
    }

    /** Streams [url] into [use] and returns the SHA-256 of every byte received. */
    private fun download(url: String, use: (InputStream) -> Unit): String {
        val res = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(20)).GET().build(), HttpResponse.BodyHandlers.ofInputStream())
        val md = MessageDigest.getInstance("SHA-256")
        res.body().use { body ->
            if (res.statusCode() != 200) error("download failed (HTTP ${res.statusCode()}) for ${url.substringAfterLast('/')}")
            val counted = DigestInputStream(BufferedInputStream(body, 1 shl 16), md)
            use(counted)
            // Read whatever the archive reader left (tar padding), so the hash covers the whole file.
            val buf = ByteArray(65536); while (counted.read(buf) >= 0) { /* drain */ }
        }
        DexBuddyClient.LOG.info("[dexbuddy] downloaded {}", url.substringAfterLast('/'))
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun untar(input: InputStream) {
        // Not closed here: closing would close the download before its last bytes are hashed.
        val tar = TarArchiveInputStream(BZip2CompressorInputStream(input, true))
        while (true) {
            val e = tar.nextEntry ?: break
            if (e.isDirectory || !e.isFile || !wanted(e.name)) continue
            val rel = e.name.substringAfter('/')
            val out = modelDir.resolve(rel).normalize()
            require(out.startsWith(modelDir.normalize())) { "archive entry escapes the folder: ${e.name}" }
            Files.createDirectories(out.parent)
            Files.copy(tar, out, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun deleteTree(p: Path) {
        if (!Files.exists(p)) return
        Files.walk(p).use { s -> s.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
    }
}
