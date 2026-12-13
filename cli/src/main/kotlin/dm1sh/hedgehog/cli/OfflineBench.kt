package dm1sh.hedgehog.cli

import dm1sh.hedgehog.tts.OfflineTtsEngine
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis

/**
 * `hedgehog-cli --bench-offline` — measures how fast the vendor offline engine synthesizes on
 * *this* machine.
 *
 * Why this exists: the offline pipeline is a closed int8 ONNX Runtime build that exposes only
 * `CPUExecutionProvider` (the models also use Microsoft-private `Streaming*` operators), so an
 * accelerator cannot simply be switched on. The remaining question — whether an accelerator
 * would help on a given host — is answered by these numbers: concurrency scaling, fixed
 * per-call cost, and realtime factor on the machine and voice the user actually has.
 *
 * Nothing here touches the production conversion path; it only calls
 * [OfflineTtsEngine.synthesizePcmBlocking] the same way a conversion does.
 */
object OfflineBench {

    private const val SAMPLE_RATE_BYTES_PER_SEC = 48_000.0 /* 24 kHz, 16-bit, mono */

    /* Sentence-sized Russian text, the granularity the player and the converter use. */
    private const val SENTENCE =
        "Это проверка скорости синтеза речи на русском языке, и она измеряет реальную пропускную способность."

    data class Result(
        val chars: Int,
        val calls: Int,
        val wallMs: Long,
        val audioSeconds: Double,
        val bestMs: Long,
        val fixedMs: Double,
        val marginalMsPerChar: Double
    ) {
        val realtimeFactor: Double get() = audioSeconds / (wallMs / 1000.0)
        val charsPerSecond: Double get() = chars * calls / (wallMs / 1000.0)
        val fixedShareOfSentence: Double
            get() = fixedMs / (fixedMs + marginalMsPerChar * SENTENCE.length)
    }

    /**
     * @param voiceDir a directory with an installed voice (Tokens.xml + models)
     * @param threadsMax highest concurrency to test; the curve is the point of the benchmark
     */
    fun run(voiceDir: File, threadsMax: Int, calls: Int = 24, out: (String) -> Unit = ::println): List<Result> {
        if (!OfflineTtsEngine.voiceInstalled(voiceDir)) {
            out("Error: no offline voice in ${voiceDir.absolutePath} (Tokens.xml is missing).")
            return emptyList()
        }
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        out("Offline engine benchmark")
        out("  voice:  ${voiceDir.absolutePath}")
        out("  cores:  $cores (the engine clamps its own concurrency to the core count)")
        out("  text:   ${SENTENCE.length} chars per call, $calls calls per step")
        out("")

        val results = ArrayList<Result>()
        for (threads in 1..threadsMax.coerceAtLeast(1)) {
            val result = measure(voiceDir, threads, calls)
            if (result == null) {
                out("Error: synthesis failed; check that the voice is complete and licensed.")
                return results
            }
            results.add(result)
            out(
                String.format(
                    Locale.US,
                    "threads=%-2d wall=%6d ms  audio=%6.2f s  %.1fx realtime  %.0f chars/s",
                    threads, result.wallMs, result.audioSeconds, result.realtimeFactor, result.charsPerSecond
                )
            )
        }

        val fixed = estimateFixedCost(voiceDir, out)
        if (fixed != null) {
            results.add(fixed)
            out("")
            out(
                String.format(
                    Locale.US,
                    "per-call: fixed %.1f ms + %.3f ms/char  ->  %.0f%% of a %d-char part is fixed cost",
                    fixed.fixedMs, fixed.marginalMsPerChar,
                    100.0 * fixed.fixedMs / (fixed.fixedMs + fixed.marginalMsPerChar * SENTENCE.length),
                    SENTENCE.length
                )
            )
        }
        return results
    }

    private fun measure(voiceDir: File, threads: Int, calls: Int): Result? {
        // Warm the model once per thread so the first call's init does not land in the measurement.
        warm(voiceDir)
        val pool = Executors.newFixedThreadPool(threads)
        var audioBytes = 0L
        var best = Long.MAX_VALUE
        val wall = measureTimeMillis {
            val futures = (0 until calls).map {
                pool.submit<Pair<Long, Int>> {
                    val start = System.nanoTime()
                    val pcm = OfflineTtsEngine.synthesizePcmBlocking(
                        voiceDir = voiceDir.absolutePath,
                        text = SENTENCE,
                        rate = BENCH_RATE,
                        pitch = "+0Hz"
                    )
                    (System.nanoTime() - start) / 1_000_000 to pcm.size
                }
            }
            for (f in futures) {
                val (ms, bytes) = f.get()
                if (bytes <= 0) return null
                audioBytes += bytes
                best = minOf(best, ms)
            }
        }
        pool.shutdown()
        pool.awaitTermination(5, TimeUnit.SECONDS)
        return Result(
            chars = SENTENCE.length,
            calls = calls,
            wallMs = wall,
            audioSeconds = audioBytes / SAMPLE_RATE_BYTES_PER_SEC,
            bestMs = best,
            fixedMs = 0.0,
            marginalMsPerChar = 0.0
        )
    }

    /** Two-point fit of synthesis time against text length: the intercept is the per-call cost. */
    private fun estimateFixedCost(voiceDir: File, out: (String) -> Unit): Result? {
        warm(voiceDir)
        val filler = "Это предложение служит для наполнения текста и состоит из обычных русских слов. "
        val points = listOf(1, 20).map { units ->
            val text = buildString { while (length < units * 60) append(filler) }.trim()
            var best = Long.MAX_VALUE
            repeat(5) {
                val start = System.nanoTime()
                val pcm = OfflineTtsEngine.synthesizePcmBlocking(voiceDir.absolutePath, text, BENCH_RATE, "+0Hz")
                if (pcm.isEmpty()) return null
                best = minOf(best, (System.nanoTime() - start) / 1_000_000)
            }
            text.length to best
        }
        val (lenSmall, msSmall) = points[0]
        val (lenBig, msBig) = points[1]
        if (lenBig == lenSmall) return null
        val slope = (msBig - msSmall).toDouble() / (lenBig - lenSmall)
        val intercept = msSmall - slope * lenSmall
        out("")
        out("  length fit: ${lenSmall} chars -> ${msSmall} ms, ${lenBig} chars -> ${msBig} ms")
        return Result(0, 0, 0, 0.0, msSmall, intercept.coerceAtLeast(0.0), slope)
    }

    private fun warm(voiceDir: File) {
        OfflineTtsEngine.synthesizePcmBlocking(voiceDir.absolutePath, "раз", BENCH_RATE, "+0Hz")
    }

    /* The CLI's default rate (+50 %), kept identical so numbers are comparable with a conversion. */
    private const val BENCH_RATE = "+50%"
}
