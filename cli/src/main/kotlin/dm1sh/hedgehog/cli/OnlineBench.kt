package dm1sh.hedgehog.cli

import dm1sh.hedgehog.model.DefaultVoices
import dm1sh.hedgehog.tts.SocketEdgeTtsWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.system.measureTimeMillis

/**
 * `hedgehog-cli --benchmark-online` — measures the Edge TTS endpoint through the same
 * [SocketEdgeTtsWorker.synthesizePart] call a conversion uses.
 *
 * Text is regenerated for *every* call from [BenchText]: the endpoint caches audio per
 * text+voice+prosody, so a fixed benchmark sentence measures cache hits instead of synthesis.
 * Each run also gets a fresh random seed and a per-call nonce sentence, so repeated runs never
 * collide with an earlier run's cache entries either.
 *
 * Reported numbers are end-to-end: connect + first audio + full stream, i.e. what a part really
 * costs during a conversion.
 */
object OnlineBench {

    private const val DEFAULT_CALLS = 12
    private const val DEFAULT_TIMEOUT_MSEC = 30_000L

    data class Sample(
        val ms: Long,
        val bytes: Int,
        val chars: Int,
        val text: String
    )

    data class Summary(
        val voice: String,
        val calls: Int,
        val failures: Int,
        val wallMs: Long,
        val audioSeconds: Double,
        val samples: List<Sample>
    ) {
        /** First call includes the WebSocket connect; later calls are warm-path latency. */
        val firstMs: Long? get() = samples.minByOrNull { it.ms }?.ms
        val meanMs: Double get() = samples.map { it.ms }.average().takeIf { !it.isNaN() } ?: 0.0
        val medianMs: Long
            get() {
                if (samples.isEmpty()) return 0
                val sorted = samples.map { it.ms }.sorted()
                return sorted[sorted.size / 2]
            }
        val worstMs: Long get() = samples.maxOfOrNull { it.ms } ?: 0
        val realtimeFactor: Double get() = audioSeconds / (wallMs / 1000.0)
        val charsPerSecond: Double
            get() {
                val chars = samples.sumOf { it.chars }
                return chars / (wallMs / 1000.0)
            }
    }

    /**
     * @param voice canonical name such as `ru-RU, DmitryNeural`, or a bare name (`DmitryNeural`)
     * @param threads how many synthesis streams to run in parallel
     * @param calls total synthesis calls
     * @param seed `null` → fresh randomness every run (the default: cache-busting is the point)
     */
    fun run(
        voice: String,
        threads: Int,
        calls: Int = DEFAULT_CALLS,
        rate: Int = 50,
        pitch: Int = 0,
        seed: Long? = null,
        out: (String) -> Unit = ::println
    ): Summary? = runBlocking {
        val resolved = resolveVoice(voice)
        val banks = BenchText.bankFor(localeOf(resolved))
        val random = Random(seed ?: System.nanoTime())
        val rateStr = "${sign(rate)}${kotlin.math.abs(rate)}%"
        val pitchStr = "${sign(pitch)}${kotlin.math.abs(pitch)}Hz"
        val concurrency = threads.coerceIn(1, MAX_THREADS_LIMIT)
        val nonce = Random.nextLong().toULong().toString(36)

        out("Online engine benchmark")
        out("  voice:  $resolved")
        out("  lang:   ${BenchText.localeLabel(banks)}")
        out("  streams: $concurrency   calls: $calls   seed: ${seed ?: "random"}   nonce: $nonce")
        out("  text:   ${banks.sumOf { it.sentenceCount }} subject/verb/object combinations, regenerated for every call")
        out("")

        /* A unique tail sentence per run defeats the endpoint's per-text cache across runs too. */
        val texts = (0 until calls).map { i ->
            "${BenchText.paragraph(random, banks)} ($nonce $i)"
        }

        val samples = ArrayList<Sample>()
        val failed = AtomicInteger()
        val wall = measureTimeMillis {
            val queue = java.util.concurrent.ConcurrentLinkedQueue<Sample>()
            coroutineScope {
                val jobs = (0 until calls).map { index ->
                    launch(Dispatchers.IO) {
                        /* Stagger starts so the endpoint sees a conversion-like ramp, not a burst. */
                        delay(100L * (index / concurrency))
                        val text = texts[index]
                        val start = System.nanoTime()
                        val audio = try {
                            SocketEdgeTtsWorker.synthesizePart(
                                voice = resolved,
                                pitch = pitchStr,
                                rate = rateStr,
                                text = text,
                                lowBitrate = false,
                                timeoutMsec = DEFAULT_TIMEOUT_MSEC,
                                isPreview = false,
                                isPaused = { false },
                                isCancelled = { false },
                                onStatusUpdate = {},
                                onDiagnostic = {}
                            )
                        } catch (t: Throwable) {
                            failed.incrementAndGet()
                            null
                        }
                        val ms = (System.nanoTime() - start) / 1_000_000
                        if (audio != null && audio.isNotEmpty()) {
                            queue.add(Sample(ms, audio.size, text.length, text))
                        } else {
                            failed.incrementAndGet()
                        }
                    }
                }
                jobs.forEach { it.join() }
            }
            samples.addAll(queue)
        }
        val failures = failed.get()

        if (samples.isEmpty()) {
            out("Error: every call failed — check the network/proxy (HTTPS_PROXY, ALL_PROXY) and the voice name.")
            return@runBlocking null
        }

        /* 24 kHz 32 kbit/s mono MP3 ≈ 4 kB per audio second. */
        val audioSeconds = samples.sumOf { it.bytes } / MP3_BYTES_PER_SEC
        val summary = Summary(resolved, calls, failures, wall, audioSeconds, samples)

        for (s in samples.sortedBy { it.ms }) {
            out(String.format(Locale.US, "  %5d ms  %6d B  %3d chars  %s", s.ms, s.bytes, s.chars, s.text.take(64)))
        }
        out("")
        out(
            String.format(
                Locale.US,
                "calls=%d ok=%d failed=%d  wall=%d ms  audio=%.1f s  %.1fx realtime  %.0f chars/s",
                calls, samples.size, failures, wall, audioSeconds,
                summary.realtimeFactor, summary.charsPerSecond
            )
        )
        out(
            String.format(
                Locale.US,
                "latency: best %d ms  median %d ms  mean %.0f ms  worst %d ms",
                summary.firstMs ?: 0, summary.medianMs, summary.meanMs, summary.worstMs
            )
        )
        summary
    }

    private const val MP3_BYTES_PER_SEC = 4_000.0
    private const val MAX_THREADS_LIMIT = 100

    private fun sign(value: Int): String = if (value >= 0) "+" else "-"

    private fun localeOf(voice: String): String =
        voice.substringBefore(',').trim().ifEmpty { "ru-RU" }

    /**
     * Accepts every spelling the CLI accepts (`en-GB, RyanNeural`, `en-GB-RyanNeural`,
     * `RyanNeural`) and returns the canonical `lang, NameNeural` form the endpoint expects.
     */
    fun resolveVoice(requested: String): String {
        val raw = requested.trim().ifEmpty { "ru-RU, DmitryNeural" }
        DefaultVoices.ONLINE_VOICES.firstOrNull { it.equals(raw, ignoreCase = true) }?.let { return it }
        val dash = Regex("^([a-zA-Z]{2,3}-[a-zA-Z]{2,4}(?:-[a-zA-Z]+)?)-([A-Za-z]+Neural)$").find(raw)
        if (dash != null) return "${dash.groupValues[1]}, ${dash.groupValues[2]}"
        val byName = DefaultVoices.ONLINE_VOICES.firstOrNull {
            it.substringAfter(',').trim().equals(raw, ignoreCase = true) ||
                it.substringAfter(',').trim().equals("${raw}Neural", ignoreCase = true)
        }
        return byName ?: raw
    }
}
