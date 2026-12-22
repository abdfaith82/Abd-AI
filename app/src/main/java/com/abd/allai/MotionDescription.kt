package com.abd.allai

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * «التحريك بالكود عن طريق الوصف» (v1.2): Abd writes an Arabic
 * description such as «تقترب الصورة ثم تهتز وترقص وتدور وتقفز ثم تبتعد»
 * and the app animates the picked image(s) by code, executing the
 * motions in the order their words appear in the text.
 *
 * Pure Kotlin (no Android types) so the parser and the timeline are
 * unit-testable on the JVM. [VideoTools] turns a [MotionTransform]
 * into pixels over a blurred backdrop of the same image, so rotation
 * and panning never reveal empty/ugly edges.
 *
 * Honest limit: this moves the whole still image (scale / pan /
 * rotate / flip / fade). It does not animate body parts and does not
 * generate Veo-style scenes from text.
 */
enum class MotionKind(val title: String, val baseSeconds: Float) {
    ZOOM_IN("اقتراب", 2.0f),
    ZOOM_OUT("ابتعاد", 2.0f),
    PAN_RIGHT("تحريك يمينًا", 1.8f),
    PAN_LEFT("تحريك يسارًا", 1.8f),
    PAN_UP("تحريك لأعلى", 1.8f),
    PAN_DOWN("تحريك لأسفل", 1.8f),
    SHAKE("اهتزاز", 1.2f),
    DANCE("رقص", 1.8f),
    JUMP("قفز", 1.2f),
    SPIN("دوران", 1.6f),
    SPIN_FULL("دورة كاملة", 2.0f),
    FLIP("انقلاب أفقي", 1.2f),
    SWAY("تمايل", 1.8f),
    PULSE("نبض", 1.8f),
    FADE_DIP("تلاشٍ وعودة", 1.5f),
    FADE_IN("ظهور تدريجي", 1.5f),
    FADE_OUT("اختفاء تدريجي", 1.5f),
}

data class MotionStep(
    val kind: MotionKind,
    val durationSeconds: Float = kind.baseSeconds,
)

/** Ready-made examples shown as tappable chips under the description box. */
val MotionExamples = listOf(
    "تقترب الصورة ثم تهتز وترقص وتدور وتقفز ثم تبتعد",
    "تظهر تدريجيًا ثم تتحرك يمينًا وتنبض مرتين",
    "دورة كاملة بسرعة ثم تقفز وترقص ببطء",
    "تتمايل ثم تنقلب وتقترب ببطء ثم تتلاشى",
)

object MotionDescriptionParser {
    private const val MAX_STEPS = 48

    // Longest phrases first so e.g. «دورة كاملة» wins over «دور» and
    // «تكبير وتصغير» (pulse) wins over «تكبير» (zoom in). All patterns
    // are written in normalised form (see [normalize]).
    private val patterns: List<Pair<MotionKind, List<String>>> = listOf(
        MotionKind.SPIN_FULL to listOf(
            "دوره كامله", "دوران كامل", "استداره كامله", "تلف دوره", "تدور دوره",
        ),
        MotionKind.PULSE to listOf(
            "تكبير وتصغير", "تكبر وتصغر", "نبض", "تنبض", "ينبض", "خفقان", "تخفق",
        ),
        MotionKind.ZOOM_IN to listOf(
            "زوم داخل", "zoom in", "اقتراب", "تقترب", "يقترب", "اقترب",
            "تكبير", "تكبر", "كبر الصوره", "زوم",
        ),
        MotionKind.ZOOM_OUT to listOf(
            "زوم خارج", "zoom out", "ابتعاد", "تبتعد", "يبتعد", "ابتعد",
            "تصغير", "تصغر", "صغر الصوره",
        ),
        MotionKind.SWAY to listOf(
            "تتمايل يمين ويسار", "تمايل", "تتمايل", "يتماايل", "تارجح",
            "تتارجح", "يتارجح", "ميلان", "تميل يمين ويسار",
        ),
        MotionKind.SHAKE to listOf(
            "اهتزاز", "تهتز", "يهتز", "اهتز", "ترتجف", "يرتجف", "رجفه", "هز",
        ),
        MotionKind.DANCE to listOf("رقص", "ترقص", "يرقص", "ارقص"),
        MotionKind.JUMP to listOf(
            "قفز", "تقفز", "يقفز", "اقفز", "قفزه", "تنط", "نط",
        ),
        MotionKind.FLIP to listOf(
            "انقلاب افقي", "قلب افقي", "تنقلب", "ينقلب", "انقلاب",
            "انعكاس", "تنعكس", "مراه", "اقلب",
        ),
        MotionKind.SPIN to listOf(
            "استداره", "تدوير", "دوران", "تدور", "يدور", "تلف", "يلف", "دور",
        ),
        MotionKind.FADE_IN to listOf(
            "ظهور تدريجي", "تظهر تدريجيا", "يظهر تدريجيا", "ظهور", "تظهر", "يظهر",
        ),
        MotionKind.FADE_OUT to listOf(
            "اختفاء تدريجي", "تختفي تدريجيا", "اختفاء", "تختفي", "يختفي",
        ),
        MotionKind.FADE_DIP to listOf("تلاشي", "تتلاشى", "يتلاشى", "تتلاشي"),
        MotionKind.PAN_RIGHT to listOf(
            "نحو اليمين", "لليمين", "يمينا", "يمين",
        ),
        MotionKind.PAN_LEFT to listOf(
            "نحو اليسار", "لليسار", "يسارا", "يسار", "شمالا", "شمال",
        ),
        MotionKind.PAN_UP to listOf(
            "نحو الاعلى", "للاعلى", "لاعلى", "اعلى", "فوق", "تصعد", "صعود",
        ),
        MotionKind.PAN_DOWN to listOf(
            "نحو الاسفل", "للاسفل", "لاسفل", "اسفل", "تحت", "تنزل", "نزول",
        ),
    )

    private val slowWords = listOf("ببطء", "بطيء", "بطيئه", "بطيئا", "بهدوء", "على مهل", "مهلا")
    private val fastWords = listOf("بسرعه", "سريع", "سريعه", "سريعا", "بسرعة")

    // Total play count for «مرتين» style phrases; «كرر» alone means
    // "one extra time" (total 2) unless a count follows it.
    private val repeatCounts: List<Pair<String, Int>> = listOf(
        "خمس مرات" to 5, "اربع مرات" to 4, "أربع مرات" to 4,
        "ثلاث مرات" to 3, "3 مرات" to 3, "٤ مرات" to 4, "٥ مرات" to 5,
        "مرتين" to 2, "مرتان" to 2, "2 مرات" to 2, "٢ مرات" to 2,
        "كرر" to 2, "تكرار" to 2, "اعاده" to 2, "عيد" to 2,
    )

    private data class Hit(
        val kind: MotionKind,
        val start: Int,
        val end: Int,
        var durationFactor: Float = 1f,
        var repeat: Int = 1,
    )

    /** Normalises Arabic spelling variants so keyword matching is forgiving. */
    fun normalize(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text.lowercase()) {
            when (ch) {
                in 'ً'..'ٟ', 'ٰ', 'ـ' -> Unit // diacritics + tatweel
                'إ', 'أ', 'آ', 'ٱ' -> sb.append('ا')
                'ة' -> sb.append('ه')
                'ى' -> sb.append('ي')
                'ؤ' -> sb.append('و')
                'ئ' -> sb.append('ي')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun wordRegex(phrase: String): Regex {
        // Optional attached و/ف («وترقص») and ال («الرقص»), and no
        // other letter glued on either side.
        return Regex(
            """(?<![\p{L}])(?:و|ف)?(?:ال)?""" + Regex.escape(phrase) + """(?![\p{L}])"""
        )
    }

    /**
     * Parses [description] into ordered steps. Empty list when the text
     * is blank or no known motion word appears. Speed words
     * (بطيء/سريع) stretch/shrink the nearest motion; repeat phrases
     * (مرتين/ثلاث مرات/كرر) duplicate the nearest motion.
     */
    fun parse(description: String): List<MotionStep> {
        val text = normalize(description)
        if (text.isBlank()) return emptyList()

        // Collect every keyword hit, longest phrases claiming first.
        val claimed = BooleanArray(text.length)
        val hits = mutableListOf<Hit>()
        val phrases = patterns
            .flatMap { (kind, words) -> words.map { kind to normalize(it) } }
            .sortedByDescending { it.second.length }
        for ((kind, phrase) in phrases) {
            for (match in wordRegex(phrase).findAll(text)) {
                val range = match.range
                if ((range.first..range.last).any { claimed[it] }) continue
                for (i in range) claimed[i] = true
                hits += Hit(kind, range.first, range.last + 1)
            }
        }
        if (hits.isEmpty()) return emptyList()
        hits.sortBy { it.start }

        fun nearestHit(pos: Int): Hit =
            hits.minByOrNull { hit ->
                when {
                    pos < hit.start -> hit.start - pos
                    pos > hit.end -> pos - hit.end
                    else -> 0
                }
            } ?: hits.first()

        // Speed modifiers attach to the nearest motion.
        for ((words, factor) in listOf(slowWords to 1.6f, fastWords to 0.6f)) {
            for (word in words) {
                for (match in wordRegex(normalize(word)).findAll(text)) {
                    nearestHit(match.range.first).durationFactor = factor
                }
            }
        }
        // Repeat phrases attach to the nearest motion; strongest wins.
        for ((phrase, count) in repeatCounts) {
            for (match in wordRegex(normalize(phrase)).findAll(text)) {
                val hit = nearestHit(match.range.first)
                if (count > hit.repeat) hit.repeat = count
            }
        }

        val steps = mutableListOf<MotionStep>()
        for (hit in hits) {
            repeat(hit.repeat.coerceIn(1, 5)) {
                if (steps.size < MAX_STEPS) {
                    steps += MotionStep(
                        kind = hit.kind,
                        durationSeconds = hit.kind.baseSeconds * hit.durationFactor,
                    )
                }
            }
        }
        return steps
    }
}

/**
 * One frame's whole-image transform. Offsets are fractions of the
 * output width/height; [flipX] is the horizontal mirror factor
 * (+1 normal, -1 mirrored, passing through 0 mid-flip); [alpha]
 * fades the image over the blurred backdrop.
 */
data class MotionTransform(
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
    val rotationDeg: Float,
    val flipX: Float,
    val alpha: Float,
)

object MotionTimeline {
    /** Safety zoom so pan/rotate reveal the blurred backdrop, not edges. */
    const val BASE_SCALE = 1.14f
    const val MIN_SECONDS = 2f
    const val MAX_SECONDS = 30f

    fun rawSeconds(steps: List<MotionStep>): Float =
        steps.sumOf { it.durationSeconds.toDouble() }.toFloat()

    /** Played duration per image: the sum, clamped to 2..30 seconds. */
    fun totalSeconds(steps: List<MotionStep>): Float =
        rawSeconds(steps).coerceIn(MIN_SECONDS, MAX_SECONDS)

    private fun smooth(p: Float): Float {
        val x = p.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /**
     * Transform at [timeSeconds] into the sequence (0..[totalSeconds]).
     * State (zoom, offset, rotation, mirror, alpha) carries across
     * steps, so «تقترب ثم تهتز ثم تبتعد» shakes while zoomed in and
     * then eases back out — no jumps between motions.
     */
    fun transformAt(steps: List<MotionStep>, timeSeconds: Float): MotionTransform {
        if (steps.isEmpty()) {
            return MotionTransform(BASE_SCALE, 0f, 0f, 0f, 1f, 1f)
        }
        val raw = rawSeconds(steps)
        val played = totalSeconds(steps)
        // Map played time back onto the authored timeline (clamp stretch).
        var t = (timeSeconds.coerceIn(0f, played) * raw / played)

        var scale = BASE_SCALE
        var offsetX = 0f
        var offsetY = 0f
        var rotation = 0f
        var flipSign = 1f
        // A leading «تظهر» starts hidden; a later one rises from the
        // alpha the previous steps left (e.g. after «تختفي»).
        var alpha = if (steps.first().kind == MotionKind.FADE_IN) 0f else 1f

        for (step in steps) {
            val duration = step.durationSeconds.coerceAtLeast(0.1f)
            if (t >= duration) {
                // Apply the step's end state and move on.
                when (step.kind) {
                    MotionKind.ZOOM_IN -> scale = min(scale * 1.35f, 2.2f)
                    MotionKind.ZOOM_OUT -> scale = max(scale / 1.35f, 1.08f)
                    MotionKind.PAN_RIGHT -> offsetX = min(offsetX + 0.06f, 0.10f)
                    MotionKind.PAN_LEFT -> offsetX = max(offsetX - 0.06f, -0.10f)
                    MotionKind.PAN_UP -> offsetY = max(offsetY - 0.06f, -0.10f)
                    MotionKind.PAN_DOWN -> offsetY = min(offsetY + 0.06f, 0.10f)
                    MotionKind.SPIN_FULL -> rotation += 360f
                    MotionKind.FLIP -> flipSign = -flipSign
                    MotionKind.FADE_IN -> alpha = 1f
                    MotionKind.FADE_OUT -> alpha = 0f
                    else -> Unit // oscillatory steps end where they started
                }
                t -= duration
                continue
            }

            // Inside this step: interpolate from the carried state.
            val p = (t / duration).coerceIn(0f, 1f)
            val e = smooth(p)
            var drawScale = scale
            var drawX = offsetX
            var drawY = offsetY
            var drawRotation = rotation
            var drawFlip = flipSign
            var drawAlpha = alpha
            when (step.kind) {
                MotionKind.ZOOM_IN ->
                    drawScale = lerp(scale, min(scale * 1.35f, 2.2f), e)
                MotionKind.ZOOM_OUT ->
                    drawScale = lerp(scale, max(scale / 1.35f, 1.08f), e)
                MotionKind.PAN_RIGHT ->
                    drawX = lerp(offsetX, min(offsetX + 0.06f, 0.10f), e)
                MotionKind.PAN_LEFT ->
                    drawX = lerp(offsetX, max(offsetX - 0.06f, -0.10f), e)
                MotionKind.PAN_UP ->
                    drawY = lerp(offsetY, max(offsetY - 0.06f, -0.10f), e)
                MotionKind.PAN_DOWN ->
                    drawY = lerp(offsetY, min(offsetY + 0.06f, 0.10f), e)
                MotionKind.SHAKE -> {
                    val decay = 1f - 0.3f * p
                    drawX += (sin(p * 2 * PI * 6) * 0.015 * decay).toFloat()
                    drawY += (cos(p * 2 * PI * 5) * 0.012 * decay).toFloat()
                    drawRotation += (sin(p * 2 * PI * 6) * 1.5 * decay).toFloat()
                }
                MotionKind.DANCE -> {
                    drawY -= (abs(sin(p * PI * 4)) * 0.030).toFloat()
                    drawX += (sin(p * 2 * PI * 2) * 0.020).toFloat()
                    drawRotation += (sin(p * 2 * PI * 2) * 6.0).toFloat()
                }
                MotionKind.JUMP -> {
                    drawY -= (sin(p * PI) * 0.09).toFloat()
                    drawScale = scale * (1f - 0.04f * sin(p * PI).toFloat())
                }
                MotionKind.SPIN ->
                    drawRotation = rotation + (sin(p * PI) * 20.0).toFloat()
                MotionKind.SPIN_FULL ->
                    drawRotation = rotation + 360f * e
                MotionKind.FLIP -> {
                    drawFlip = flipSign * cos(PI * e).toFloat()
                    drawScale = scale * (1f + 0.06f * sin(p * PI).toFloat())
                }
                MotionKind.SWAY -> {
                    drawRotation += (sin(p * 2 * PI * 1.5) * 7.0).toFloat()
                    drawX += (sin(p * 2 * PI * 1.5) * 0.020).toFloat()
                }
                MotionKind.PULSE ->
                    drawScale = scale * (1f + 0.10f * abs(sin(p * PI * 3)).toFloat())
                MotionKind.FADE_DIP ->
                    drawAlpha = alpha * (1f - 0.85f * sin(p * PI).toFloat())
                MotionKind.FADE_IN ->
                    drawAlpha = lerp(alpha, 1f, e)
                MotionKind.FADE_OUT ->
                    drawAlpha = lerp(alpha, 0f, e)
            }
            return MotionTransform(
                scale = drawScale.coerceIn(1.02f, 2.4f),
                offsetX = drawX.coerceIn(-0.14f, 0.14f),
                offsetY = drawY.coerceIn(-0.14f, 0.14f),
                rotationDeg = drawRotation,
                flipX = drawFlip.coerceIn(-1f, 1f),
                alpha = drawAlpha.coerceIn(0f, 1f),
            )
        }

        // Past the end: hold the final state.
        return MotionTransform(scale, offsetX, offsetY, rotation, flipSign, alpha)
    }
}
