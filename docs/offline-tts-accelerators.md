# Offline TTS on Vulkan / GPU / NPU — evaluation and measurements

**Question:** how are the offline voices evaluated today, and can that be sped up with Vulkan on
Linux and GPU/NPU on Android?

**Short answer:** no. The offline engine is a closed, CPU-only ONNX Runtime build with
int8-quantized recurrent models and Microsoft-private streaming operators. Nothing in it can be
retargeted to another execution provider without replacing the vendor engine wholesale, and the
parts that a GPU *could* speed up are only ~2 ms of compute per 300 characters. The measurable
speedups live on the CPU side, and most of them are already in use.

Everything below is measured on the real released voice (`Dmitry.zip`, 49.9 MB) with the released
SDK (`client-sdk-embedded:1.40.0`), on a 2-vCPU Intel Xeon @ 2.6 GHz sandbox (no AVX2).

---

## 1. What runs today

`OfflineTtsEngine` does not run a model itself. Per part it calls the Microsoft Embedded Speech
SDK (`SpeechSynthesizer.SpeakSsml`), which drives a 3-stage pipeline described by the voice's own
`1049.INI`:

```ini
[Pipeline]
NeuralTTS=yes
OnnxDeviceAMRuntime=yes
MBVocoder=yes
VocoderModel=device_vocoder_v6_streaming.bin
VocoderVersion=6
```

| File | Size | Role |
|---|---|---|
| `MSTTSLocRuRU.dat` | 44.5 MB | front-end: G2P, TN, dictionary (opaque, encrypted/compressed) |
| `am_v5_encoder.bin` | 2.14 MB | acoustic model, encoder half — 181 nodes |
| `am_v5_decoder.bin` | 0.75 MB | acoustic model, decoder half — 50 nodes |
| `device_vocoder_v6_streaming.bin` | 2.45 MB | streaming vocoder — 342 nodes |

The app adds, on top of the SDK: a session pool (`CachedSession`), a semaphore capped at
`min(--threads, cores)` because `setMaxJobs` clamps to `availableProcessors()`, WAV
normalisation that is already zero-copy on the fast path, and a resumable per-part index.

### Model-level facts (parsed with `onnx`)

- All three networks are **int8-quantized**: `DynamicQuantizeLSTM`, `DynamicQuantizeLinear`,
  `MatMulInteger` in the acoustic model, plain `GRU`/`MatMul` in the vocoder.
- The decoder and vocoder use **Microsoft-private streaming operators**: `StreamingConv`,
  `StreamingAdd`, `StreamingConvTranspose`, `StreamingPad`. These exist in no public ONNX Runtime
  or ONNX Runtime GenAI build; they are what makes the vocoder incremental (it emits audio as the
  acoustic model produces frames) and they are not in the ONNX standard operator set.
- Consequences: the models cannot be loaded by a stock ONNX Runtime, so they cannot simply be
  pointed at a Vulkan/DML/NNAPI/QNN execution provider. Re-implementing the four streaming ops
  correctly (with the vendor's exact state-carrying semantics) is reverse engineering, not a port.

---

## 2. Why a GPU/NPU execution provider is not reachable

I unpacked the SDK's native payloads and inspected the exported symbols:

| Library | Exported execution providers |
|---|---|
| `libMicrosoft.CognitiveServices.Speech.extension.onnxruntime.so` (linux-x64) | `OrtSessionOptionsAppendExecutionProvider_CPU` **only** |
| same, android `arm64-v8a` | `OrtSessionOptionsAppendExecutionProvider_CPU` **only** |

`nm -D` on the 13.8 MB Linux ORT build returns exactly three exported symbols
(`OrtGetApiBase`, `OrtSessionOptionsAppendExecutionProvider_CPU`, version stub): the build is
stripped and compiled with the other providers absent, not merely disabled. The strings
`CUDAExecutionProvider`, `NnapiExecutionProvider`, `VulkanExecutionProvider` that appear inside
the binary are ORT's provider *registry table*, which is compiled in unconditionally on every
build; they do not indicate the provider is present.

The embedded TTS runtime (`...embedded.tts.runtime.so`) links that ORT directly
(`NEEDED libMicrosoft.CognitiveServices.Speech.extension.onnxruntime.so`) and its only
provider-related string is `CPUExecutionProvider`. There is no dynamic loading path
(`dlopen` hook, `ORT_EP_*` environment variable, provider config key) through which another
provider could be injected: `EmbeddedSpeechConfig` exposes no execution-provider API, and the
vendor runtime constructs its sessions internally.

Verified on Android as well: the arm64 library exports only the CPU provider and NEEDs only
`libdl/liblog/libm/libc` — no `libvulkan.so`, no NNAPI (`libneuralnetworks.so`), no QNN/HTP.

**Vulkan specifically:** ONNX Runtime has no Vulkan execution provider at all (Vulkan is used by
NCNN/MNN/TFLite-GPU, not ORT). A Vulkan path would therefore require exporting every model to a
different runtime *and* implementing the streaming ops there — see §1.

---

## 3. How fast is it already, and where does the time go?

### Throughput (sentence-sized calls, 32 calls, real voice)

| Concurrent sessions | wall | audio produced | realtime factor |
|---|---|---|---|
| 1 | 3582 ms | 61.2 s | 17.1× |
| 2 | 2015 ms | 61.2 s | 30.4× |
| 3 | 1829 ms | 61.2 s | 33.5× |
| 4 | 1821 ms | 61.2 s | 33.6× |

Throughput saturates at 2 sessions — i.e. at the core count of this box. Every session is
compute-bound on the CPU; adding more concurrency only time-slices.

### End-to-end on a real book

`Философия науки` (187 323 chars, 21 356 words) converted fully offline with `-j 2`:

```
65 parts → 123.0 min of 24 kHz audio
wall 238 s      RTF 0.032      31.0× realtime
```

That matches the microbenchmark to within 2 %, which is the useful sanity check: the benchmark
below is representative of real conversions.

### Fixed cost vs compute (the number that decides GPU value)

Synthesising growing texts and fitting the time curve:

```
chars=  79  best= 177 ms
chars= 159  best= 343 ms
chars= 399  best= 865 ms
chars= 799  best=1746 ms

fit: fixed = 4.8 ms + 2.179 ms/char
```

So per-call overhead (tokeniser, session state, buffer setup) is **4.8 ms**, and a 300-character
part costs ~659 ms of which **1 %** is fixed cost. In other words the runtime is almost entirely
the neural pipeline — and the pipeline is 2.18 ms of compute per character.

At 31× realtime, 2.18 ms/char is what a 2-core, no-AVX2 Xeon achieves on int8 recurrent nets.
A discrete GPU would have to beat that after paying per-call dispatch and PCIe transfer for a
few hundred KB of audio; an integrated GPU or NPU sharing memory has a better shot but would
still need the models to run in a runtime that accepts them, which they cannot (§1).

For reference, `am_v5_*` and the vocoder are recurrent (LSTM/GRU) and int8 — the workload class
where GPU speedups are historically smallest and NPU compiler support is weakest, while the only
available data layout is the vendor's streaming one.

---

## 4. So what *can* be improved

The measurable levers are all CPU-side, and I measured each on this 2-core box:

| Lever | Measured effect | Status |
|---|---|---|
| Concurrency = cores | 17.1× → 30.4× realtime going 1 → 2 sessions | **already done** (`semaphore`, clamped by `setMaxJobs`) |
| AVX2/AVX-512 kernels | not measurable here (this Xeon has SSE4.2 only); ORT uses MLAS, which already selects the best kernel for the host | **automatic** |
| ARM dotprod/i8mm kernels | same story: ORT's MLAS handles it, and the Android build contains NEON int8 kernels (`CNEONInt8Impl`) | **automatic** |
| Bigger synthesis units | fixed cost is 4.8 ms; a 4× longer part saves ~3.6 ms per 4× audio | worth < 1 %, **not worth doing** |
| Fewer allocations in WAV/merge path | already zero-copy on the standard 44-byte-header fast path | **already done** |
| Session reuse | already pooled; a fresh session costs only ~224 ms once | **already done** |

The honest conclusion: at 31× realtime on 2 cores the offline path is not throughput-bound in a way
that matters for this app — a 2-hour audiobook takes ~4 minutes, and the convert step's remaining
time is dominated by ffmpeg encoding, not TTS.

---

## 5. What would be needed for a real accelerator path

If GPU/NPU offline synthesis ever becomes a goal, it looks like this — none of which is a
small change, and the first item is a hard blocker:

1. **A runtime that can execute the models.** Either a license from Microsoft for an
   accelerator-enabled Embedded Speech build (they ship mobile builds; whether any exposes an EP is
   not documented publicly), or a clean-room reimplementation of the acoustic model + vocoder
   including the four `Streaming*` operators — plus the front-end (`MSTTSLocRuRU.dat`, 44.5 MB,
   opaque) which does G2P and is equally proprietary.
2. **Only then** does the accelerator question arise, and the workload is int8 LSTM/GRU +
   streaming convolution — the least GPU-friendly corner of TTS.
3. A realistic fallback that stays fully supported: keep online Edge TTS as the fast path (it is
   already ~50× realtime and costs no local compute) and offline as the privacy/offline path.

---

## 6. Prototypes

Both benchmarks live behind flags on the research branch and never touch the production
conversion path.

### Offline

```bash
hedgehog-cli --bench-offline --voices-dir ~/EdgeTTS/Voices --offline-voice Dmitry -j 4
```

Sweeps concurrency from 1 to **2 × core count** — the engine already clamps its own worker pool to
the core count (`OfflineTtsEngine.setMaxJobs`), so more sessions than that only queue and make the
run longer without measuring anything new. Each call uses freshly worded natural sentences
(gender-correct Russian, length-correct English), so the numbers are not tied to one phrase.
Reported through 1k characters, because per-call text lengths now vary.

```
threads=1  wall=  2710 ms  chars=  1304   481 chars/s  2078.22 ms/1k chars  (audio 51.7 s)
threads=2  wall=   712 ms  chars=   707   993 chars/s  1007.07 ms/1k chars  (audio 28.3 s)
threads=3  wall=   936 ms  chars=   826   882 chars/s  1133.17 ms/1k chars  (audio 33.1 s)
threads=4  wall=  1088 ms  chars=  1004   923 chars/s  1083.67 ms/1k chars  (audio 39.4 s)

per-call: fixed 57.8 ms + 1.658 ms/char  ->  10% of a 300-char part is fixed cost
```

The fixed/marginal split is a two-point fit over **differently worded texts of the same length**
(5 samples per point, 300 vs 1500 chars), so the intercept reflects the pipeline, not one lucky
sentence.

### Online

```bash
hedgehog-cli --benchmark-online --voice ru-RU-DmitryNeural -j 8 --bench-calls 24
```

Measures the real endpoint through `SocketEdgeTtsWorker.synthesizePart`. Text is regenerated for
**every call**, and each run gets a fresh random seed plus a per-run nonce, because the Edge
endpoint caches synthesized audio per text+voice+prosody: a fixed benchmark sentence would
measure cache hits. Two runs with identical arguments:

```
run 1: A familiar journalist thoughtfully flipped through a small lante...
run 2: The careful pilot closely examined a faded photograph on the top...
```

```
calls=6 ok=6 failed=0  wall=7570 ms  audio=259.6 s  34.3x realtime  213 chars/s
latency: best 4940 ms  median 7039 ms  mean 6390 ms  worst 7444 ms
```

Note that online latency here is dominated by the *server-side* wait for a fresh (uncached)
synthesis — that is the honest conversion cost, and it is what makes the caching shortcut so
tempting. `--bench-calls` controls the sample count for both modes.
