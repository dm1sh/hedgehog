package dm1sh.hedgehog.cli

import dm1sh.hedgehog.tts.OfflineTtsEngine
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random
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
 * The concurrency sweep stops at `2 × core count`: the engine clamps its own worker pool to the
 * core count (`OfflineTtsEngine.setMaxJobs`), so more sessions than that only queue and make the
 * run longer without adding information.
 *
 * Nothing here touches the production conversion path; it only calls
 * [OfflineTtsEngine.synthesizePcmBlocking] the same way a conversion does.
 */
object OfflineBench {

    private const val SAMPLE_RATE_BYTES_PER_SEC = 48_000.0 /* 24 kHz, 16-bit, mono */
    /* The CLI's default rate (+50 %), kept identical so numbers are comparable with a conversion. */
    private const val BENCH_RATE = "+50%"
    private const val DEFAULT_CALLS = 24
    /* Fixed seed keeps offline results comparable between runs; the text still varies per call. */
    private const val DEFAULT_SEED = 20_261_013L
    /* Texts averaged per fit point: one sample per length would follow the wording, not the length. */
    private const val FIXED_COST_SAMPLES = 5

    data class Result(
        val chars: Int,
        val calls: Int,
        val wallMs: Long,
        val audioSeconds: Double,
        val bestMs: Long,
        val fixedMs: Double,
        val marginalMsPerChar: Double
    ) {
        /* With per-call random text the calls differ in length, so throughput is normalised per char. */
        val charsPerSecond: Double get() = chars / (wallMs / 1000.0)
        val msPerKiloChar: Double get() = if (chars > 0) wallMs * 1000.0 / chars else 0.0
        val realtimeFactor: Double get() = audioSeconds / (wallMs / 1000.0)
    }

    /**
     * @param voiceDir a directory with an installed voice (Tokens.xml + models)
     * @param threadsMax highest concurrency to test, clamped to `2 × cores`
     * @param calls how many synthesis calls to issue per concurrency step
     * @param seed text seed; a fixed seed makes two offline runs comparable
     */
    fun run(
        voiceDir: File,
        threadsMax: Int,
        calls: Int = DEFAULT_CALLS,
        seed: Long = DEFAULT_SEED,
        out: (String) -> Unit = ::println
    ): List<Result> {
        if (!OfflineTtsEngine.voiceInstalled(voiceDir)) {
            out("Error: no offline voice in ${voiceDir.absolutePath} (Tokens.xml is missing).")
            return emptyList()
        }
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val cap = (cores * 2).coerceAtLeast(1)
        val steps = threadsMax.coerceIn(1, cap)
        val banks = BenchText.bankFor(benchLocale(voiceDir))
        val random = Random(seed)

        out("Offline engine benchmark")
        out("  voice:  ${voiceDir.absolutePath}")
        out("  cores:  $cores  (the engine clamps its own workers to the core count)")
        out("  steps:  1..$steps threads  (capped at 2 x cores; requested $threadsMax)")
        out("  text:   random ${BenchText.localeLabel(banks)} sentences per call, $calls calls per step")
        out("")

        val results = ArrayList<Result>()
        for (threads in 1..steps) {
            /* Every call gets its own wording, so nothing can be answered from a cache. */
            val texts = (0 until calls).map { BenchText.paragraph(random, banks) }
            val result = measure(voiceDir, threads, texts)
            if (result == null) {
                out("Error: synthesis failed; check that the voice is complete and licensed.")
                return results
            }
            results.add(result)
            out(
                String.format(
                    Locale.US,
                    "threads=%-2d wall=%6d ms  chars=%6d  %.0f chars/s  %.2f ms/1k chars  (audio %.1f s)",
                    threads, result.wallMs, result.chars, result.charsPerSecond, result.msPerKiloChar,
                    result.audioSeconds
                )
            )
        }

        val fixed = estimateFixedCost(voiceDir, banks, random, out)
        if (fixed != null) {
            results.add(fixed)
            out("")
            out(
                String.format(
                    Locale.US,
                    "per-call: fixed %.1f ms + %.3f ms/char  ->  %.0f%% of a 300-char part is fixed cost",
                    fixed.fixedMs, fixed.marginalMsPerChar,
                    100.0 * fixed.fixedMs / (fixed.fixedMs + fixed.marginalMsPerChar * 300),
                    Locale.US
                )
            )
        }
        return results
    }

    private class BenchSample(val ms: Long, val bytes: Int, val chars: Int)

    private fun measure(voiceDir: File, threads: Int, texts: List<String>): Result? {
        /* Warm the model once per thread so the first call's init does not land in the measurement. */
        warm(voiceDir)
        val pool = Executors.newFixedThreadPool(threads)
        var audioBytes = 0L
        var chars = 0L
        var best = Long.MAX_VALUE
        var empty = false
        val wall = measureTimeMillis {
            val futures = texts.map { text ->
                pool.submit<BenchSample> {
                    val start = System.nanoTime()
                    val pcm = OfflineTtsEngine.synthesizePcmBlocking(
                        voiceDir = voiceDir.absolutePath,
                        text = text,
                        rate = BENCH_RATE,
                        pitch = "+0Hz"
                    )
                    BenchSample(
                        ms = (System.nanoTime() - start) / 1_000_000,
                        bytes = pcm.size,
                        chars = text.length
                    )
                }
            }
            for (f in futures) {
                val sample = f.get()
                if (sample.bytes <= 0) empty = true
                audioBytes += sample.bytes
                chars += sample.chars
                best = minOf(best, sample.ms)
            }
        }
        pool.shutdown()
        pool.awaitTermination(5, TimeUnit.SECONDS)
        if (empty) return null
        return Result(
            chars = chars.toInt(),
            calls = texts.size,
            wallMs = wall,
            audioSeconds = audioBytes / SAMPLE_RATE_BYTES_PER_SEC,
            bestMs = best,
            fixedMs = 0.0,
            marginalMsPerChar = 0.0
        )
    }

    /**
     * Two-point fit of synthesis time against text length: the intercept is the per-call cost.
     * Both points are averaged over several *differently worded* texts of the same length, so the
     * fit is not skewed by one unusually easy or hard sentence.
     */
    private fun estimateFixedCost(
        voiceDir: File,
        banks: List<BenchText.Bank>,
        random: Random,
        out: (String) -> Unit
    ): Result? {
        warm(voiceDir)
        /*
         * 300 vs 1500 chars: with one paragraph per iteration the trimming error can shrink an
         * 80-char target to ~0, which would collapse the fit onto a single point. The pair below is
         * far enough apart that a ±60-char deviation moves the intercept by only a few ms.
         */
        val points = listOf(300, 1500).map { target ->
            val texts = (0 until FIXED_COST_SAMPLES).map { exerciseText(random, banks, target) }
            var totalMs = 0L
            for (text in texts) {
                val start = System.nanoTime()
                val pcm = OfflineTtsEngine.synthesizePcmBlocking(voiceDir.absolutePath, text, BENCH_RATE, "+0Hz")
                if (pcm.isEmpty()) return null
                totalMs += (System.nanoTime() - start) / 1_000_000
            }
            /* Report the average length too: trimming makes it land slightly under `target`. */
            texts.sumOf { it.length } / texts.size to totalMs / texts.size
        }
        val (lenSmall, msSmall) = points[0]
        val (lenBig, msBig) = points[1]
        if (lenBig <= lenSmall) return null
        val slope = (msBig - msSmall).toDouble() / (lenBig - lenSmall)
        val intercept = msSmall - slope * lenSmall
        return Result(0, 0, 0, 0.0, msSmall, intercept.coerceAtLeast(0.0), slope)
    }

    /** A natural text of approximately [target] characters, freshly worded on every call. */
    private fun exerciseText(random: Random, banks: List<BenchText.Bank>, target: Int): String = buildString {
        while (length < target) {
            if (isNotEmpty()) append(' ')
            append(BenchText.paragraph(random, banks))
        }
    }.trim()

    private fun warm(voiceDir: File) {
        OfflineTtsEngine.synthesizePcmBlocking(voiceDir.absolutePath, "раз", BENCH_RATE, "+0Hz")
    }

    /** The voice's own locale decides the word bank, so Russian voices get Russian text. */
    private fun benchLocale(voiceDir: File): String = try {
        val tokens = File(voiceDir, "Tokens.xml").readText(Charsets.UTF_8)
        Regex("\\(([a-zA-Z]{2,3}-[a-zA-Z]{2,4})[,\\)]").find(tokens)?.groupValues?.get(1) ?: "ru-RU"
    } catch (_: Throwable) {
        "ru-RU"
    }
}
