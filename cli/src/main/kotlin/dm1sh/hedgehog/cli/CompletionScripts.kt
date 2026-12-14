package dm1sh.hedgehog.cli

import dm1sh.hedgehog.model.DefaultVoices

/**
 * Shell completion scripts for `hedgehog-cli --completion <shell>`.
 *
 * The option table below is the single source of truth for all three shells, so their option
 * sets can never drift apart from each other or from `--help`. Only fixed values (formats,
 * voices, thread ranges) are offered statically; paths fall back to the shell's own file
 * completion so that folders, `~`, globs and spaces keep working.
 */
internal object CompletionScripts {

    /** A long option with an optional short form and an optional value. */
    private class Opt(
        val long: String,
        val short: String? = null,
        val argument: String? = null,
        val values: List<String> = emptyList(),
        val file: Boolean = false,
        val directory: Boolean = false,
        val help: String = ""
    ) {
        val takesValue: Boolean get() = argument != null || values.isNotEmpty() || file || directory
    }

    private val SHELLS = listOf("bash", "fish", "zsh")

    /**
     * Voice names in the space-free spelling the CLI also accepts (`ru-RU-DmitryNeural`).
     * The canonical form `ru-RU, DmitryNeural` cannot be inserted reliably by a shell, because
     * every shell treats the space as a word break once the candidate is quoted by hand.
     */
    private val ONLINE_VOICES: List<String> =
        DefaultVoices.ONLINE_VOICES.map { it.replace(", ", "-") }

    private val OFFLINE_VOICES = listOf("Dmitry", "Svetlana", "Dariya", "Ryan")

    private val FLAG_OPTS = listOf(
        Opt("help", "h", help = "Show help"),
        Opt("version", "V", help = "Show version"),
        Opt("quiet", "q", help = "Suppress progress output"),
        Opt("verbose", null, help = "Show stream diagnostics (retries, fallbacks, warnings)"),
        Opt("completion", null, "shell", SHELLS, help = "Print a completion script for bash, fish or zsh"),
        Opt("bench-offline", null, help = "Measure offline synthesis speed and exit"),
        Opt("benchmark-online", null, help = "Measure online synthesis speed with fresh text")
    )

    private val VALUE_OPTS = listOf(
        Opt("input", "i", "path", file = true, help = "Input book or text file, a folder, or - for stdin"),
        Opt("text", "t", "text", help = "Text to synthesize instead of a file"),
        Opt("output", "o", "path", file = true, directory = true, help = "Output folder or file"),
        Opt("voice", "v", "name", ONLINE_VOICES, help = "Online voice, e.g. en-US-AriaNeural"),
        Opt("offline-voice", null, "name", OFFLINE_VOICES, help = "Offline voice name or folder"),
        Opt("voices-dir", null, "dir", directory = true, help = "Folder with offline voice models"),
        Opt("list-voices", null, "filter", help = "List installed and available voices"),
        Opt("lexx", null, "file", file = true, help = "Pronunciation dictionary (.lexx)"),
        Opt("chapter-regex", null, "pattern", help = "Regular expression marking chapter headings"),
        Opt("chapter-mp3", null, "file", file = true, help = "Audio played before every chapter"),
        Opt("output-format", null, "format", listOf("opus", "mp3", "wav"), help = "Output format"),
        Opt("rate", "r", "percent", help = "Speech rate, -50 to +100"),
        Opt("speed", null, "percent", help = "Alias of --rate"),
        Opt("pitch", null, "percent", help = "Pitch, -50 to +50"),
        Opt("threads", "j", "n", help = "Parallel synthesis streams, 1 to 100"),
        Opt("timeout", null, "sec", help = "Silence timeout before a stream restart, 0 = none"),
        Opt("restart-delay", null, "sec", help = "Alias of --timeout"),
        Opt("merge-files", null, "n", help = "Parts per merged audio file, 0 = whole book"),
        Opt("bench-calls", null, "n", help = "Calls per benchmark step"),
        Opt("config", "c", "file", file = true, help = "Configuration file to read"),
        Opt("save-config", null, "file", file = true, help = "Write the current settings to a file")
    )

    /* Options that are accepted as aliases but only documented as part of another option. */
    private val TOGGLE_OPTS = listOf(
        "online", "offline", "no-fallback",
        "lexx-register", "no-lexx-register", "case-sensitive-lexx", "ignore-case-lexx",
        "chapters", "no-chapters", "chapter-title", "glav-text",
        "inline-notes", "no-inline-notes",
        "filter-emojis", "no-filter-emojis",
        "opus", "mp3", "wav",
        "low-bitrate", "high-bitrate", "no-low-bitrate",
        "embed-metadata", "no-embed-metadata",
        "book-dir", "no-book-dir",
        /* take a value only in the --opt=name form */
        "download-offline-voices", "download-offline-voice"
    ).map { Opt(it) }

    fun script(shell: String): String? = when (shell.lowercase().trim()) {
        "bash" -> bash()
        "fish" -> fish()
        "zsh" -> zsh()
        else -> null
    }

    val supportedShells: List<String> get() = SHELLS

    /* ---------------------------------------------------------------------------------------- */

    private val allOpts: List<Opt> get() = FLAG_OPTS + VALUE_OPTS + TOGGLE_OPTS
    /* Every option that consumes a value, wherever it is declared. */
    private val valueOpts: List<Opt> get() = allOpts.filter { it.takesValue }
    private fun longNames(): List<String> = allOpts.map { it.long }

    /* ------------------------------------------------------------------------------- bash --- */

    private fun bash() = buildString {
        appendLine("# bash completion for hedgehog-cli")
        appendLine("#")
        appendLine("# Install for the current user:")
        appendLine("#   mkdir -p ~/.local/share/bash-completion/completions")
        appendLine("#   hedgehog-cli --completion bash > ~/.local/share/bash-completion/completions/hedgehog-cli")
        appendLine()
        appendLine("_hedgehog_cli() {")
        appendLine("    local cur prev opt value_opt name value i")
        appendLine("    COMPREPLY=()")
        appendLine("    cur=\"\${COMP_WORDS[COMP_CWORD]}\"")
        appendLine("    prev=\"\${COMP_WORDS[COMP_CWORD-1]}\"")
        appendLine("    opts=\"${longNames().joinToString(" ")}\"")
        appendLine()
        appendLine("    # Resolve the option whose value is being typed: -v -> --voice, and --opt=value.")
        appendLine("    value_opt=\"\"")
        appendLine("    if [[ \$cur == --*=* ]]; then")
        appendLine("        value_opt=\"\${cur%%=*}\"")
        appendLine("        value=\"\${cur#*=}\"")
        appendLine("    else")
        appendLine("        case \$prev in")
        for (o in valueOpts.filter { it.short != null }) {
            appendLine("            -${o.short}) value_opt=\"--${o.long}\" ;;")
        }
        appendLine("            --*) value_opt=\"\$prev\" ;;")
        appendLine("        esac")
        appendLine("        value=\"\$cur\"")
        appendLine("    fi")
        appendLine()
        appendLine("    if [[ -n \$value_opt ]]; then")
        appendLine("        case \$value_opt in")
        for (o in valueOpts.filter { it.values.isNotEmpty() }) {
            appendLine("            --${o.long})")
            appendValues(o.values)
            appendLine("                return 0 ;;")
        }
        for (o in valueOpts.filter { it.file || it.directory }) {
            appendLine("            --${o.long})")
            appendLine("                COMPREPLY=( \$(compgen -f -- \"\$value\") )")
            if (o.directory || !o.file) {
                appendLine("                COMPREPLY+=( \$(compgen -d -- \"\$value\") )")
            }
            appendLine("                compopt -o filenames 2>/dev/null")
            appendLine("                return 0 ;;")
        }
        appendLine("            *)")
        appendLine("                return 0 ;;")
        appendLine("        esac")
        appendLine("    fi")
        appendLine()
        appendLine("    if [[ \$cur == -* ]]; then")
        appendLine("        local bare=\"\${cur#-}\"")
        appendLine("        bare=\"\${bare#-}\"")
        appendLine("        for i in \$(compgen -W \"\$opts\" -- \"\$bare\"); do")
        appendLine("            COMPREPLY+=( \"--\$i\" )")
        appendLine("        done")
        appendLine("        return 0")
        appendLine("    fi")
        appendLine()
        appendLine("    # Positional argument: books, folders and stdin; a bare dash is typed by hand.")
        appendLine("    COMPREPLY=( \$(compgen -f -- \"\$cur\") )")
        appendLine("    compopt -o filenames 2>/dev/null")
        appendLine("}")
        appendLine()
        appendLine("complete -F _hedgehog_cli hedgehog-cli")
        appendLine("complete -F _hedgehog_cli hedgehog-cli.jar 2>/dev/null")
    }

    /* Values may contain spaces (voice names), so `-W` cannot be used: build COMPREPLY directly. */
    private fun StringBuilder.appendValues(values: List<String>) {
        appendLine("                COMPREPLY=( \$(compgen -W \"\" ) )")
        appendLine("                for i in ${values.map { "\"${bashQuote(it)}\"" }.joinToString(" ")}; do")
        appendLine("                    [[ \$i == \"\$value\"* ]] && COMPREPLY+=( \"\$i\" )")
        appendLine("                done")
    }

    private fun bashQuote(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$").replace("`", "\\`")

    /* ------------------------------------------------------------------------------- fish --- */

    private fun fish() = buildString {
        appendLine("# fish completion for hedgehog-cli")
        appendLine("#")
        appendLine("# Install for the current user:")
        appendLine("#   mkdir -p ~/.config/fish/completions")
        appendLine("#   hedgehog-cli --completion fish > ~/.config/fish/completions/hedgehog-cli.fish")
        appendLine()
        for (o in FLAG_OPTS) {
            appendLine(fishLine(o, value = false))
        }
        for (o in TOGGLE_OPTS) {
            appendLine(fishLine(o, value = false))
        }
        for (o in VALUE_OPTS) {
            appendLine(fishLine(o, value = true))
        }
    }

    /* Quoted one by one so values that contain spaces stay a single candidate. */
    private fun fishList(values: List<String>): String =
        values.joinToString(" ") { "'" + it.replace("'", "\\'") + "'" }

    private fun fishLine(o: Opt, value: Boolean): String {
        val parts = mutableListOf("complete -c hedgehog-cli")
        if (o.short != null) parts += "-s ${o.short}"
        parts += "-l ${o.long}"
        when {
            o.values.isNotEmpty() -> parts += listOf("-x", "-a \"${fishList(o.values)}\"")
            value && (o.file || o.directory) -> parts += listOf("-r", "-F")
            value -> parts += listOf("-x", "-a ''")
            else -> parts += "-f"
        }
        parts += "-d '${o.help.replace("'", "\\'")}'"
        return parts.joinToString(" ")
    }

    /* -------------------------------------------------------------------------------- zsh --- */

    private fun zsh() = buildString {
        appendLine("#compdef hedgehog-cli")
        appendLine("#")
        appendLine("# Install for the current user:")
        appendLine("#   mkdir -p ~/.zfunc")
        appendLine("#   hedgehog-cli --completion zsh > ~/.zfunc/_hedgehog-cli")
        appendLine("#   # then add this to ~/.zshrc, before compinit runs:")
        appendLine("#   fpath=(~/.zfunc \$fpath)")
        appendLine()
        appendLine("_hedgehog_cli() {")
        appendLine("    _arguments -s -S \\")
        for (o in FLAG_OPTS + TOGGLE_OPTS + VALUE_OPTS) {
            for (spec in zshSpecs(o)) {
                appendLine("        '${spec}' \\")
            }
        }
        appendLine("        '*:file:_files'")
        appendLine("}")
        appendLine()
        appendLine("if [ \"\$funcstack[1]\" = \"_hedgehog_cli\" ]; then")
        appendLine("    _hedgehog_cli \"\$@\"")
        appendLine("else")
        appendLine("    compdef _hedgehog_cli hedgehog-cli")
        appendLine("fi")
    }

    /** One spec per spelling: zsh would otherwise need shell brace expansion inside the script. */
    private fun zshSpecs(o: Opt): List<String> {
        val help = o.help
            .replace("\\", "\\\\")
            .replace("'", "'\\''")
            .replace("[", "\\[")
            .replace("]", "\\]")
            .replace(":", "\\:")
        val action = when {
            o.values.isNotEmpty() ->
                ":${o.argument ?: o.long}:(${o.values.joinToString(" ") { it.replace(" ", "\\ ") }})"
            o.file || o.directory -> ":${o.argument ?: o.long}:_files"
            o.takesValue -> ":${o.argument ?: o.long}: "
            else -> ""
        }
        val long = "--${o.long}[${help}]${action}"
        val short = o.short?.let { "-${it}[${help}]${action}" }
        return if (short == null) {
            listOf(long)
        } else {
            // Pair-wise exclusion: the spelling already on the line is not offered again.
            listOf("(-${o.short} --${o.long})${short}", "(-${o.short} --${o.long})${long}")
        }
    }
}
