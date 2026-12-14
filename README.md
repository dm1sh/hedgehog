# Hedgehog

**Hedgehog** is a native Android app for turning e-books and text into audiobooks and spoken audio using natural-sounding neural voices. It features a clean Material 3 interface with Material You (Monet) dynamic colors, a built-in sentence-by-sentence player, and an Android system Text-To-Speech service—working both online and completely offline.

---

## What the App Can Do

- **Convert Books to Audiobooks**:
  - Open books in **FB2**, **EPUB**, **TXT**, **CSV**, **INI**, or **ZIP** archives containing books.
  - Automatically detects book metadata (`Author - Book Title`) and text encodings (UTF-8 and Windows-1251).
  - Save audiobooks in **MP3** (`96 kbps` or compact `48 kbps`) or **Opus** (`32 kbps VoIP` for small file sizes) using high-speed native `libmp3lame`, `libopus`, and `FFmpeg` streaming assembly. Fresh installs default to compact **48 kbps MP3 → Opus**, footnotes inlined, and chapters split by the chapter regex (all of it can be changed in **Settings**). With Opus output each text part is encoded to `.part_...opus` immediately after synthesis, so chapters are assembled by a zero-re-encode Ogg Opus stream copy (the shared chapter intro is encoded once per book).
  - **Clean File & Chapter Naming**: Single-file audiobooks include the author and title in the filename, while multi-chapter audiobooks place the author and title in the book folder name and name each chapter file with its chapter number and chapter title. Names that would exceed the filesystem's per-component limit are shortened on import: extra authors are dropped and the list ends with `и др.`, and if one author is still too long the title is cut with an ellipsis (`…`). The shortened name is shown in the **Book** field and can be edited there; a name that is too long is highlighted and rejected when you press **Save to MP3/Opus**.
  - **Resumable Conversion**: Intermediate `.part` audio files and a SHA-256 text index for parts and chapters are stored in the output book folder. If conversion is stopped or interrupted—or if you edit specific text parts in **View text** and re-run—unchanged parts and chapters are reused automatically, and chapter files are written atomically.
  - **Embedded Cover Art & Audio Tags**: Automatically extracts cover images and book metadata (title, author, series/album, genre, year, track number) from FB2, EPUB, and ZIP files and embeds them into output `.mp3` (`ID3v2.3` + `APIC`) and `.opus` (`OpusTags` + `METADATA_BLOCK_PICTURE`) files (can be toggled in **Settings → Book**).
- **Built-in Player (`Player` Tab)**:
  - Listen to loaded books or shared text right inside the app with per-sentence synthesis, background pre-caching of upcoming sentences, and seamless sequential playback.
  - Tap any sentence card to start playing immediately from that point, tap the sentence counter to jump to a specific sentence number, or drag the fast scrollbar (with live chapter title preview).
  - **Bookmarks & Progress Persistence**: Tap the bookmark button to bookmark the current sentence, or long-press it to view, jump to, or delete saved bookmarks. Playback position and bookmarks are automatically saved per book.
  - **Share Files or Plain Text**: Share book files or plain text from any app (browsers, messengers, readers) to Hedgehog. Shared text opens directly in the **Player** tab with character normalization, emoji filtering, and `.lexx` dictionary rules applied, and cached audio can be saved to MP3 or Opus.
  - **Configurable Pauses**: Set the silence the player leaves between sentences, paragraphs, and chapters in **Settings → Voice** (`0 ms`, `350 ms`, and `1500 ms` by default). A chapter break wins over a paragraph break, which wins over a plain sentence break, and a change applies to the very next break during playback.
  - **Clean Sentence Boundaries**: The player only breaks on real sentence ends, so abbreviations (`т. д.`, `т. е.`, `и пр.`, `и др.`, `см. рис.`) and initials (`А. П. Чехов`) never become separate utterances, even when an over-long span has to be split. On top of the built-in abbreviation list, any word ending in a dot followed by a lowercase word is treated as a shortening (`канд. филос. наук`, `учеб. пособие`), because a real sentence starts with a capital letter.
  - **Background Media Notification**: Control playback (`Previous`, `Play/Pause`, `Next`) and track progress from the Android notification shade.
- **Android System Text-To-Speech (TTS) Provider**:
  - Use Hedgehog as a system-wide TTS engine across Android (**System Settings → Accessibility → Text-to-speech output**) so external book readers and accessibility tools can speak using your configured Hedgehog voices, speed/pitch, `.lexx` dictionary, and emoji filter.
- **Online & Offline Neural Voices**:
  - Choose from hundreds of **Online** Microsoft Edge neural voices across dozens of languages.
  - Download **Offline** voices directly inside the app to convert and listen without an internet connection.
  - Independent toggles in **Settings → Voice** to choose whether **Book conversion**, the **Built-in player**, and **System TTS** use online or offline voices, with automatic fallback to your selected offline voice (and a toast notification) if the network is unavailable.
  - Visual indicators in the top app bar, conversion status grid, and player sentence cards clearly show whether online or offline voices are active (including parts synthesized via offline fallback).
- **Smart Book & Text Processing**:
  - **Cut by chapters**: Split audiobooks into separate chapter files named after each chapter, and optionally prepend a custom chapter sound (`glav.mp3`).
  - **Inline footnotes**: Optionally embed FB2 and EPUB footnotes directly into the spoken text so notes are read naturally in context.
  - **Merge audio**: Combine parts into a single audiobook file or group them by a custom number of parts per file.
  - **Pronunciation dictionaries (`.lexx`)**: Apply custom word replacements, stress marks, and regex rules before synthesis.
  - **Filter out emojis**: Automatically strip emojis during text normalization (configurable in **Settings → Book**).
- **Preview & Edit Before Converting (`View text` Tab)**:
  - Browse and edit individual text parts, edit chapter titles and skip between chapters, listen to a voice preview of any part, or customize the output book title before saving.
  - The trash button left of **OK** deletes the current part; a long press on it deletes the whole chapter the part belongs to. Both actions ask for confirmation first.
- **No Tracking**: The app ships no analytics, crash-reporting or advertising SDKs. Offline conversion stays fully offline — the Microsoft embedded Speech SDK's telemetry extension is explicitly disabled (`EmbeddedSpeech-DisableTelemetry`), so nothing is uploaded while synthesising with local voices.
- **Background Conversion & Live ETA**:
  - Converts books in multiple parallel streams and assembles finished chapters concurrently in the background as soon as their parts complete, displaying live counters for synthesized parts and postprocessed chapters, elapsed time, and combined ETA in the status grid, top bar, and system notification—even while your screen is off.

---

## How to Use

### 1. Choose a Voice (`Settings` tab)
1. Select your preferred **Online voice** and/or **Offline voice** in **Settings → Voice**.
2. Toggle whether to use online voices for **Book conversion**, the **Built-in player**, and **System TTS**.
3. Adjust **Speed** and **Pitch** if needed.
4. To download offline voices from within the app, open **Settings → Voice** and tap **Get offline voices**.

#### Installing Offline Voices Manually (Completely Offline Setup)
If your device has no internet access at all, you can install offline voices manually:
1. Download the `.zip` archives for the voices you want (and optionally `Voices.json`) from the [**`offline-voices` release**](https://github.com/dm1sh/hedgehog/releases/tag/offline-voices).
2. Extract each voice archive on your device into:
   ```text
   Documents/EdgeTTS/Voices/<voice name>
   ```
   *(for example, `Documents/EdgeTTS/Voices/Dmitry`, `Documents/EdgeTTS/Voices/Svetlana`, etc.)*
3. Either place the `Voices.json` downloaded from the release directly into `Documents/EdgeTTS/Data/Voices.json`, or edit `Documents/EdgeTTS/Data/Voices.json` so that the `value_offline` array includes the folder names of the extracted voices:
   ```json
   {
       "value": [...],
       "value_offline": [
           "Dmitry",
           "Svetlana"
       ]
   }
   ```
   *(If you placed the release's `Voices.json` into `Documents/EdgeTTS/Data/Voices.json` and later tap **Get online voices**, the app will automatically convert it into the standard `Voices.json` format while keeping your offline voices.)*

### 2. Open a Book or Share Text
- Tap a book directly from the **Load folder** list on the **Book** tab, or tap **Open books** at the bottom to pick one or more files from your device.
- You can also share book files or plain text from any Android app via the system **Share** menu and select **Hedgehog**.
- Once loaded, you can edit the output book title right below the status grid, or switch to the **View text** tab to inspect/edit parts and chapter titles.

### 3. Listen in the Player or Convert to Audio Files
- **Listen immediately**: Switch to the **Player** tab and press **Play** (or tap any sentence card) to listen right away.
- **Convert full audiobook**: Tap **Save to Opus** (or **Save to MP3** when Opus output is disabled) in the bottom dock to convert and save the book to your **Save folder** (`Downloads` by default). You can **Pause**, **Resume**, or **Stop** conversion at any time.

---

## Installation & Building

### Option 1: Download Release APK
Download the latest signed release APK (`hedgehog-<version>.apk`) from the [**Releases**](https://github.com/dm1sh/hedgehog/releases) page and install it on your Android device (Android 7.0+).

### Option 2: Download Debug APK from GitHub Actions
Every push to `main` automatically builds a signed debug APK (`dm1sh.hedgehog_debug`, which can be installed side by side with the release build):
1. Open the **Actions** tab in this repository.
2. Select the latest **Build Debug APK** workflow run.
3. Download the **`hedgehog-debug-apk`** artifact and install `app-debug.apk`.

### Option 3: Build Locally
1. Install **JDK 17**, the **Android SDK** (API 35), and **Android NDK** (`27.2.12479018`).
2. Build the native Opus/FFmpeg libraries once:
   ```bash
   ./scripts/build-opus-ffmpeg-android.sh
   ```
3. Build the debug APK with Gradle:
   ```bash
   ./gradlew assembleDebug
   ```
   The compiled APK will be generated at `app/build/outputs/apk/debug/app-debug.apk`.

---

## Linux CLI (`hedgehog-cli`)

Hedgehog includes a standalone command-line interface (**`:cli`**) for Linux PCs that shares the same online Edge TTS engine, offline Microsoft Embedded Speech engine, resumable conversion index, book parsers (`FB2`, `EPUB`, `TXT`, `HTML`, `ZIP`), `.lexx` dictionaries, metadata/cover tagger, and native `libmp3lame` + `libopus` + `FFmpeg` audio encoder.

Prebuilt Linux `x86_64` archives (`hedgehog-cli-<version>-linux-x86_64.zip`) are published on the [**Releases**](https://github.com/dm1sh/hedgehog/releases) page alongside the Android APK.

### Building `hedgehog-cli` from Source

```bash
./scripts/build-opus-ffmpeg-linux.sh
./gradlew :cli:executableCli
```

This produces a self-executing binary at `cli/build/libs/hedgehog-cli` (and `cli/build/libs/hedgehog-cli.jar`), which only requires a Java 11+ runtime (`java`) on the host machine.

### CLI streaming behavior

`hedgehog-cli` uses the same engine and defaults as the Android app:

- **Output defaults** — Opus output (`32 kbps`, fed from `48 kbps` MP3), inline footnotes, chapter splitting and `+50 %` speed, exactly like a fresh app install. Override them with `--mp3`, `--high-bitrate`, `--no-inline-notes`, `--no-chapters` and `--rate <percent>`.
- **Parallel streams** — `50` by default (`-j/--threads`, clamped to `1..100`, same as the app's thread setting). Offline TTS is additionally bounded to the CPU core count by the shared engine.
- **Idle timeout** — `--timeout`/`--restart-delay <sec>` is the app's "restart delay" setting and defaults to `10000` s. `0` means no timeout (the app's ∞): such a stream is only restarted when it closes, not when it stays silent. Because `10000` is the default and the last selectable step, taking it literally would leave a silent stream hanging for almost three hours, so it keeps a `60` s stall guard; every smaller value is used as-is and previews always use `30` s. The startup banner shows the timeout that is actually applied.
- **Locale** — file names must be UTF-8. If the JVM runs under a C/POSIX locale it cannot build non-ASCII names (Cyrillic/CJK book titles), so the CLI exits before writing anything instead of producing `?`-named folders. The packaged `hedgehog-cli` binary sets `LC_ALL=C.UTF-8` itself when it detects a non-UTF-8 locale; when running the jar directly, use `LANG=C.UTF-8 java -jar …`.
- **Restart delay** — a failed stream reconnects after `4` s on average, like the app, but spread by ±20 % (`3.2`–`4.8` s) so that streams failing together do not reconnect in lockstep and get reset again.
- **Network pre-check** — like the app, the CLI checks `api.msedgeservices.com:443` before opening a stream; if it is unreachable and an offline voice is available, that part is synthesized offline (the warning shows the voice name), otherwise online synthesis is still attempted.
- **Proxy** — the standard variables are honored, exactly like curl reads them: `HTTPS_PROXY`/`https_proxy`, `ALL_PROXY`/`all_proxy`, `HTTP_PROXY`/`http_proxy` (also used for https when no https-specific one is set) and `NO_PROXY`/`no_proxy`. Schemes: `http://`, `https://` (both are CONNECT proxies), `socks4://`, `socks5://`, `socks5h://` (DNS resolved by the proxy) or a bare `host:port`. Credentials can be passed as `http://user:pass@host:port`; they are never echoed. Everything goes through it — synthesis streams, the GEC clock sync, the voices list, the reachability check and offline voice downloads — and the startup banner prints the proxy in use, so "wrong proxy" never looks like "server is down" again.
- **Shell completion** — `hedgehog-cli --completion bash|fish|zsh` prints a completion script to stdout and exits, so the three install lines are copy-paste:

  ```bash
  hedgehog-cli --completion bash > ~/.local/share/bash-completion/completions/hedgehog-cli
  hedgehog-cli --completion zsh  > ~/.zfunc/_hedgehog-cli     # and: fpath=(~/.zfunc $fpath) before compinit
  hedgehog-cli --completion fish > ~/.config/fish/completions/hedgehog-cli.fish
  ```

  The scripts complete every option of this version, the `--output-format`/`--completion`/offline-voice values, and online voice names in the space-free `en-GB-RyanNeural` spelling (paths fall back to the shell's own file completion). An unknown shell is an error on stderr with exit code `2`. Because they are generated from the CLI's own option table, they always match `--help`.
- **Speed benchmarks** — `--bench-offline` measures the offline engine on *your* machine (per-call latency, fixed per-call cost, chars/s, and the concurrency curve up to `2 × cores`), and `--benchmark-online` measures the Edge endpoint. Both use freshly worded natural sentences for every call, so the online run cannot be answered from the endpoint's per-text cache. `--bench-calls <n>` sets the sample count. Neither flag touches the conversion path.
  ```bash
  hedgehog-cli --bench-offline --voices-dir ~/EdgeTTS/Voices --offline-voice Dmitry -j 4
  hedgehog-cli --benchmark-online --voice ru-RU-DmitryNeural -j 8 --bench-calls 24
  ```
  Why there is no GPU/NPU switch to benchmark is documented in [`docs/offline-tts-accelerators.md`](docs/offline-tts-accelerators.md): the vendor engine is a CPU-only ONNX Runtime with int8 recurrent models and private streaming operators.
- **Diagnostics** — silent by default: a healthy run prints the banner, the progress line and the result. `--verbose` adds the stream diagnostics on **stderr** — network errors (with the HTTP status when available), idle timeouts, empty server responses, restart/fallback decisions, the proxy in use and the retry totals. They are prefixed `Warning: part N: …` and never corrupt the progress line or the stdout output paths; a part reports its first error, then every fifth retry, and `succeeded after N retried attempt(s)` when it recovers. Errors that lose a part are printed even without `--verbose`.

#### `Warning: part N: network error: stream failed: Connection reset`

A mid-stream TCP reset comes from the endpoint itself (or a proxy/VPN on the way) — usually because too many connections are open at once. Each affected part is retried automatically after about 4 s, so the conversion normally still finishes; run with `--verbose` to see how often it happens and lower the concurrency if it is frequent, e.g. `hedgehog-cli -j 10 book.fb2`. Streams that stay silent longer than the idle timeout (or that hit `--timeout`) are reported and restarted the same way.

**Inputs** — any argument without a flag is an input, exactly like `-i/--input`: a book file, a folder of books, or `-` for stdin. So `hedgehog-cli book.fb2 -o ./out` and `hedgehog-cli book.fb2 other.epub -o ./out` work without `-i`. Options and inputs can be mixed in any order; `--` ends option parsing so a file whose name starts with a dash can still be converted (`hedgehog-cli -o out -- ./-dash.txt`).

`-o`/`--output` accepts two kinds of paths:

- **Save folder** — a directory path (e.g. `-o ./out`), which behaves exactly like the **Save folder** setting in the Android app: it is created when missing, single-file books are written as `<Author - Title>.<ext>` directly inside it, and multi-chapter books get an `<Author - Title>/` subfolder with `<NNNN> <Chapter>.<ext>` files (disable the subfolder with `--no-book-dir`). The format comes from `--mp3`, `--opus`, `--wav`, or `--output-format`. Like the app, a book without detected chapters is written as one file (`--merge-files` defaults to `0`, meaning the whole book in one file; use `--merge-files <n>` to split it every `n` parts).
- **Single output file** — a path ending in `.mp3`, `.opus`, or `.wav` (e.g. `-o "Book.opus"`): the whole book is merged into exactly that file and the extension selects the format. In this mode chapter splitting is impossible, so an explicit `--chapters` and a splitting `--merge-files N` (`N > 0`) are refused with an explanatory error, multiple input books are rejected, and the default chapter splitting is switched off with a note.

### CLI Usage Examples

```bash
# Convert a book using an online voice (Opus, chapters, inline notes and +50 % speed are the defaults)
hedgehog-cli -i book.fb2 -o ./out --voice "ru-RU, DmitryNeural" --lexx rules.lexx

# The same, without -i: bare arguments are inputs
hedgehog-cli book.fb2 -o ./out --voice "ru-RU, DmitryNeural"

# Plain 96 kbps MP3, no chapter splitting, normal speed
hedgehog-cli -i book.fb2 -o ./out --mp3 --high-bitrate --no-chapters --rate 0

# Convert text or a book completely offline
hedgehog-cli -i book.epub -o ./out --offline --offline-voice Dmitry --voices-dir ~/EdgeTTS/Voices

# Merge the whole book into a single output file (format taken from the extension)
hedgehog-cli -i book.fb2 -o "Book.opus" --voice "ru-RU, DmitryNeural"

# Read from stdin / plain text into the save folder (a bare - is stdin too)
echo "Привет, мир!" | hedgehog-cli - --offline --offline-voice Dmitry -o ./out --mp3

# Generate / save default configuration file (~/.config/hedgehog/config.ini) from CLI arguments
hedgehog-cli --offline --offline-voice Dmitry --voices-dir ~/EdgeTTS/Voices --save-config

# Download offline voices or list available voices on Linux
hedgehog-cli --download-offline-voices --voices-dir ~/EdgeTTS/Voices
hedgehog-cli --list-voices
```

---

## Credits

Hedgehog is a native Android (Kotlin & Jetpack Compose) reimplementation based on the original **EdgeTTS** application ([EdgeTTS topic on 4PDA](https://4pda.to/forum/index.php?showtopic=1089727)).
