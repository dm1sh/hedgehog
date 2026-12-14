package dm1sh.hedgehog.cli

import java.util.Locale
import kotlin.random.Random

/**
 * Text for `--bench-offline` / `--benchmark-online`.
 *
 * Every run assembles fresh, *natural* sentences from a word bank instead of sending the same
 * string again: the online endpoint caches synthesized audio per text+voice+prosody, so a fixed
 * benchmark sentence would measure cache hits and look impossibly fast. The sentences stay
 * grammatical (correct case/gender agreement for the sampled subject and object) and vary in
 * length, which keeps the numbers comparable with real conversions.
 */
object BenchText {

    /** One template family per language; the CLI's built-in voices are ru-RU and en-US. */
    class Bank(
        val locale: String,
        val subjects: List<String>,
        val verbs: List<String>,
        val objects: List<String>,
        val adverbs: List<String>,
        val scenery: List<String>,
        val tail: List<String>,
        val sep: String,
        val end: String
    ) {
        val sentenceCount: Int get() = subjects.size * verbs.size * objects.size
    }

    private val RU_MALE = Bank(
        locale = "ru-RU",
        subjects = listOf(
            "Маленький мальчик", "Старый капитан", "Городской библиотекарь", "Уставший путешественник",
            "Строгий инженер", "Опытный врач", "Новый студент", "Сельский почтальон",
            "Высокий музыкант", "Любопытный мальчуган"
        ),
        verbs = listOf(
            "аккуратно открыл", "медленно прочитал", "тихо принёс", "внимательно рассмотрел",
            "быстро спрятал", "осторожно положил", "внезапно нашёл", "спокойно объяснил",
            "долго искал", "задумчиво перелистал", "весело показал", "серьёзно измерил"
        ),
        objects = listOf(
            "старую книгу", "большую карту", "незнакомое письмо", "медную лампу",
            "тонкую тетрадь", "деревянную шкатулку", "свежий журнал", "стеклянную вазу",
            "тёплый шарф", "маленький фонарь", "пожелтевшую фотографию", "новый карандаш"
        ),
        adverbs = listOf(
            "на веранде", "у открытого окна", "в дальнем углу", "посреди комнаты",
            "на краю стола", "за высокой дверью", "на старой скамейке", "под настольной лампой",
            "в саду у дома", "на верхней полке"
        ),
        scenery = listOf(
            "За окном шёл тихий дождь.", "На улице уже стемнело.", "В комнате пахло деревом и бумагой.",
            "Где-то вдалеке играла музыка.", "Утро выдалось прохладным и ясным.",
            "Ветер слегка шевелил занавески.", "Часы на стене тикали ровно и спокойно.",
            "На кухне кипел чайник."
        ),
        tail = listOf(
            "Об этом стоит рассказать друзьям.", "Так прошёл ещё один долгий день.",
            "Никто не ожидал такого поворота.", "Потом об этом вспоминали с улыбкой.",
            "Всё закончилось намного лучше, чем казалось.", "Очень хотелось вернуться сюда снова."
        ),
        sep = " ",
        end = "."
    )

    /* Feminine subjects take feminine past-tense verbs, so the agreement stays grammatical. */
    private val RU_FEMALE = Bank(
        locale = "ru-RU",
        subjects = listOf(
            "Молодая учительница", "Наша соседка", "Весёлая художница", "Младшая сестра",
            "Знакомая журналистка", "Тихая старушка", "Опытная медсестра", "Молодая писательница"
        ),
        verbs = listOf(
            "аккуратно открыла", "медленно прочитала", "тихо принесла", "внимательно рассмотрела",
            "быстро спрятала", "осторожно положила", "внезапно нашла", "спокойно объяснила",
            "долго искала", "задумчиво перелистала", "весело показала", "серьёзно измерила"
        ),
        objects = listOf(
            "старую книгу", "большую карту", "незнакомое письмо", "медную лампу",
            "тонкую тетрадь", "деревянную шкатулку", "свежий журнал", "стеклянную вазу",
            "тёплый шарф", "маленький фонарь", "пожелтевшую фотографию", "новый карандаш"
        ),
        adverbs = listOf(
            "на веранде", "у открытого окна", "в дальнем углу", "посреди комнаты",
            "на краю стола", "за высокой дверью", "на старой скамейке", "под настольной лампой",
            "в саду у дома", "на верхней полке"
        ),
        scenery = listOf(
            "За окном шёл тихий дождь.", "На улице уже стемнело.", "В комнате пахло деревом и бумагой.",
            "Где-то вдалеке играла музыка.", "Утро выдалось прохладным и ясным.",
            "Ветер слегка шевелил занавески.", "Часы на стене тикали ровно и спокойно.",
            "На кухне кипел чайник."
        ),
        tail = listOf(
            "Об этом стоит рассказать друзьям.", "Так прошёл ещё один долгий день.",
            "Никто не ожидал такого поворота.", "Потом об этом вспоминали с улыбкой.",
            "Всё закончилось намного лучше, чем казалось.", "Очень хотелось вернуться сюда снова."
        ),
        sep = " ",
        end = "."
    )

    private val EN = Bank(
        locale = "en-US",
        subjects = listOf(
            "The young teacher", "An old captain", "Our new neighbour", "The tired traveller",
            "A cheerful artist", "The strict engineer", "My younger sister", "An experienced doctor",
            "The new student", "A village postman", "The quiet librarian", "A tall musician",
            "The curious boy", "A familiar journalist", "The careful pilot", "An early riser"
        ),
        verbs = listOf(
            "carefully opened", "slowly read", "quietly brought", "closely examined",
            "quickly hid", "gently placed", "suddenly found", "calmly explained",
            "searched for", "thoughtfully flipped through", "happily showed", "seriously measured"
        ),
        objects = listOf(
            "an old book", "a large map", "an unfamiliar letter", "a copper lamp",
            "a thin notebook", "a wooden box", "a fresh magazine", "a glass vase",
            "a warm scarf", "a small lantern", "a faded photograph", "a new pencil"
        ),
        adverbs = listOf(
            "on the porch", "by the open window", "in the far corner", "in the middle of the room",
            "at the edge of the table", "behind the tall door", "on an old bench", "under the desk lamp",
            "in the garden", "on the top shelf"
        ),
        scenery = listOf(
            "Outside, a light rain was falling.", "It was already dark in the street.",
            "The room smelled of wood and paper.", "Somewhere far away, music was playing.",
            "The morning turned out cool and clear.", "The wind moved the curtains gently.",
            "The clock on the wall ticked steadily.", "A kettle was boiling in the kitchen."
        ),
        tail = listOf(
            "It was worth telling friends about.", "So another long day went by.",
            "Nobody expected such a twist.", "Afterwards it was remembered with a smile.",
            "Everything ended better than expected.", "They really wanted to come back here."
        ),
        sep = " ",
        end = "."
    )

    /** Russian uses two banks (masculine and feminine subjects) so the mix reads naturally. */
    fun bankFor(locale: String): List<Bank> =
        if (locale.lowercase(Locale.ROOT).startsWith("en")) listOf(EN) else listOf(RU_MALE, RU_FEMALE)

    fun localeLabel(banks: List<Bank>): String = banks.first().locale

    /**
     * A fresh paragraph of natural sentences.
     *
     * @param random the run's seeded generator; nothing here is ever reused verbatim
     * @param minSentences / maxSentences inclusive sentence-count range
     */
    fun paragraph(random: Random, banks: List<Bank>, minSentences: Int = 2, maxSentences: Int = 5): String {
        val count = random.nextInt(minSentences, maxSentences + 1)
        val sentences = ArrayList<String>(count)
        for (i in 0 until count) {
            sentences.add(sentence(random, banks))
        }
        /* Always close with one of the reflective tails so the paragraph reads like prose. */
        val tailBank = banks[random.nextInt(banks.size)]
        sentences[sentences.size - 1] = tailBank.tail[random.nextInt(tailBank.tail.size)]
        return sentences.joinToString(" ")
    }

    /**
     * A single sentence of the form
     * "<subject> <verb> <object> <adverb><end>", optionally preceded by a scenery line.
     * Subjects and objects are fixed phrases, so the agreement is always grammatical.
     */
    fun sentence(random: Random, banks: List<Bank>): String {
        val bank = banks[random.nextInt(banks.size)]
        val subject = bank.subjects[random.nextInt(bank.subjects.size)]
        val verb = bank.verbs[random.nextInt(bank.verbs.size)]
        val obj = bank.objects[random.nextInt(bank.objects.size)]
        val adverb = bank.adverbs[random.nextInt(bank.adverbs.size)]
        val body = "$subject $verb $obj $adverb${bank.end}"
        return if (random.nextInt(100) < 45) {
            "${bank.scenery[random.nextInt(bank.scenery.size)]} $body"
        } else {
            body
        }
    }

    /**
     * A distinct paraphrase of [text] that keeps the same length class and structure.
     *
     * Used between benchmark calls: re-sending the identical string would be answered from the
     * endpoint's cache, so each call gets its own sentence with fresh wording.
     */
    fun reword(random: Random, banks: List<Bank>, previous: String): String {
        var next = paragraph(random, banks)
        var guard = 0
        while (next == previous && guard++ < 8) {
            next = paragraph(random, banks)
        }
        return next
    }
}
