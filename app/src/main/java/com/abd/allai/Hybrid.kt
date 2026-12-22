package com.abd.allai

import android.content.Context
import android.net.Uri
import android.util.Base64
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException

/**
 * «الحل الهجين» (v1.3): three layers in the video tab.
 *
 * 1) Cloudflare Workers AI (free tier) generates scene images from a
 *    description via the user's own Worker (see cloudflare/worker.js);
 *    the phone then animates them with the existing code-motion render.
 * 2) The phone itself: motion description, music, MP4 render (v1.2).
 * 3) «جسر Flow»: builds a professional Veo prompt, opens Google Flow in
 *    the phone browser (no WebView, no automation), and imports the
 *    downloaded clip back for music/merge on the phone.
 *
 * No keys are embedded in the app: the Worker URL and secret are typed
 * by the user and kept in local SharedPreferences ([Store]).
 */

enum class SceneStyle(val title: String, val promptSuffix: String) {
    REALISTIC(
        "واقعي",
        "photorealistic, natural light, sharp details, vertical composition"
    ),
    CARTOON(
        "كرتوني",
        "colorful 3D cartoon animation style, friendly characters, " +
            "clean shapes, vertical composition"
    ),
    CINEMATIC(
        "سينمائي",
        "cinematic film still, dramatic lighting, shallow depth of field, " +
            "rich colors, vertical composition"
    ),
}

/**
 * Abd's standing rule for every generated scene/clip: characters are
 * young men or children only — stated explicitly in every prompt.
 */
const val CHARACTER_RULE =
    "characters are young men or children only, no women, no girls"

/** Fixed character description so scenes stay visually consistent. */
const val FIXED_CHARACTER =
    "the same young man in his twenties with short dark hair, " +
        "wearing a beige jacket and dark jeans"

object PromptBuilder {

    /** Storyboard beats for [count] scenes: beginning → ending. */
    private fun beats(count: Int): List<String> = when (count) {
        4 -> listOf(
            "opening scene, establishing the place and the character",
            "the story develops, the character starts the action",
            "climax moment, the most exciting point of the action",
            "happy ending scene, the character satisfied with the result",
        )
        6 -> listOf(
            "opening scene, establishing the place and the character",
            "the character notices something interesting",
            "the action begins",
            "the action grows, more energy and movement",
            "climax moment, the most exciting point",
            "happy ending scene, the character satisfied with the result",
        )
        else -> listOf( // 8
            "opening scene, establishing the place and the character",
            "the character looks around with curiosity",
            "the character notices something interesting",
            "the action begins",
            "the action grows, more energy and movement",
            "a surprising twist moment",
            "climax moment, the most exciting point",
            "happy ending scene, the character satisfied with the result",
        )
    }

    /**
     * English scene prompts for FLUX from an Arabic [description].
     * The description is carried as the scene subject; every prompt
     * repeats the fixed character, the character rule, the storyboard
     * beat and the style, and forbids text inside the image.
     */
    fun scenePrompts(
        description: String,
        count: Int,
        style: SceneStyle,
    ): List<String> {
        val subject = description.trim()
        require(subject.isNotEmpty()) { "اكتب وصف المشهد أولًا" }
        val scenes = count.coerceIn(1, 8)
        return beats(scenes).mapIndexed { index, beat ->
            "Scene ${index + 1} of $scenes: $beat. " +
                "Subject: $subject. " +
                "Main character: $FIXED_CHARACTER. " +
                "$CHARACTER_RULE. " +
                "No text, no letters, no signs, no logos in the image. " +
                style.promptSuffix + "."
        }
    }

    /**
     * Professional English Veo prompt for Google Flow from an Arabic
     * [description]: vertical 9:16, 8 seconds, camera movement,
     * lighting, no on-screen text, character rule.
     */
    fun veoPrompt(description: String): String {
        val subject = description.trim()
        require(subject.isNotEmpty()) { "اكتب وصف المقطع أولًا" }
        return "Vertical 9:16 video, 8 seconds, 720p. " +
            "Subject: $subject. " +
            "Main character: $FIXED_CHARACTER. " +
            "Characters are young men or children only, no women, no girls. " +
            "Smooth cinematic camera movement: slow push-in, then a gentle " +
            "orbit around the subject. Warm natural lighting, realistic " +
            "motion, natural facial expressions. " +
            "No text, no subtitles, no letters, no signs, no logos, " +
            "no watermark in the scene."
    }
}

/** Parsed Worker reply: base64 JPEGs, possibly partial (quota ran out). */
data class WorkerReply(
    val imagesBase64: List<String>,
    val partial: Boolean,
    val error: String?,
)

object WorkerResponseParser {

    /**
     * Pure-Kotlin parse of the Worker JSON contract:
     * 200 {images:[...]} · 206/429 {error, images:[partial...]} ·
     * 401 unauthorized · other errors. No org.json, so it is unit-testable.
     */
    fun parse(status: Int, body: String): WorkerReply {
        val images = extractImages(body)
        return when {
            status == 200 -> WorkerReply(images, partial = false, error = null)
            status == 206 -> WorkerReply(
                images, partial = true,
                error = "نفدت حصة Cloudflare المجانية لليوم أثناء التوليد — " +
                    "استعملت الصور التي اكتملت (${images.size})",
            )
            status == 429 -> WorkerReply(
                images, partial = images.isNotEmpty(),
                error = if (images.isNotEmpty()) {
                    "نفدت حصة Cloudflare المجانية لليوم — " +
                        "استعملت الصور التي اكتملت (${images.size})"
                } else {
                    "نفدت حصة Cloudflare المجانية لليوم (10,000 Neurons) — " +
                        "تتجدد منتصف الليل UTC. جرّب غدًا، أو حرّك صور " +
                        "هاتفك محليًا دون إنترنت"
                },
            )
            status == 401 -> WorkerReply(
                emptyList(), partial = false,
                error = "المفتاح السري غير صحيح — تأكد أنه نفس APP_SECRET " +
                    "المحفوظ في الـWorker",
            )
            else -> WorkerReply(
                images, partial = images.isNotEmpty(),
                error = "رد غير متوقع من الـWorker (رمز $status)" +
                    if (images.isNotEmpty()) " — استعملت الصور المكتملة" else "",
            )
        }
    }

    /** Extracts the string array under "images" (base64 has no quotes). */
    internal fun extractImages(body: String): List<String> {
        val keyIndex = body.indexOf("\"images\"")
        if (keyIndex < 0) return emptyList()
        val arrayStart = body.indexOf('[', keyIndex)
        if (arrayStart < 0) return emptyList()
        val arrayEnd = body.indexOf(']', arrayStart)
        if (arrayEnd < 0) return emptyList()
        val inside = body.substring(arrayStart + 1, arrayEnd)
        return Regex("\"([A-Za-z0-9+/=_\\-]{16,})\"")
            .findAll(inside)
            .map { it.groupValues[1] }
            .toList()
    }
}

/** Minimal client for the user's own Cloudflare Worker. */
object CloudflareClient {

    /**
     * Connection test that spends no quota: an empty prompts array is
     * rejected with 400 only after the secret check passes, so
     * 400 = reachable + secret correct, 401 = wrong secret.
     * Returns an Arabic status line; throws with an Arabic message on
     * network failure.
     */
    fun testConnection(workerUrl: String, secret: String): String {
        val (status, _) = post(workerUrl, secret, """{"prompts":[]}""")
        return when (status) {
            400 -> "الاتصال ناجح ✅ الرابط والمفتاح صحيحان"
            401 -> "وصلت للـWorker لكن المفتاح السري غير صحيح"
            else -> "وصل رد من الرابط (رمز $status) — تأكد أنه رابط الـWorker الصحيح"
        }
    }

    /** Generates scene images; partial results are returned, not thrown. */
    fun generateScenes(
        workerUrl: String,
        secret: String,
        prompts: List<String>,
        seed: Int,
    ): WorkerReply {
        val promptsJson = prompts.joinToString(",") { "\"${escapeJson(it)}\"" }
        val body = """{"prompts":[$promptsJson],"seed":$seed,"steps":4}"""
        val (status, responseBody) = post(workerUrl, secret, body)
        return WorkerResponseParser.parse(status, responseBody)
    }

    private fun post(url: String, secret: String, jsonBody: String): Pair<Int, String> {
        val trimmed = url.trim()
        require(trimmed.startsWith("https://")) {
            "رابط الـWorker يجب أن يبدأ بـ https://"
        }
        val connection = try {
            (URL(trimmed).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20_000
                readTimeout = 300_000 // up to 8 FLUX images
                doOutput = true
                setRequestProperty("content-type", "application/json")
                setRequestProperty("x-app-secret", secret.trim())
            }
        } catch (e: Exception) {
            throw IllegalStateException("رابط الـWorker غير صالح: ${e.message}")
        }
        try {
            connection.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream
            else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return status to text
        } catch (e: UnknownHostException) {
            throw IllegalStateException(
                "لا يوجد اتصال بالإنترنت — توليد المشاهد يحتاج إنترنت. " +
                    "بدون إنترنت: حرّك صور هاتفك محليًا من نفس التبويب"
            )
        } catch (e: Exception) {
            throw IllegalStateException(
                "تعذر الوصول إلى الـWorker (${e.message ?: "خطأ شبكة"}) — " +
                    "تحقق من الإنترنت والرابط، أو حرّك صور هاتفك محليًا"
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun escapeJson(text: String): String = buildString {
        for (c in text) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
            }
        }
    }

    /** Decodes base64 JPEGs into the app cache; returns file Uris for render. */
    fun saveScenesToCache(context: Context, imagesBase64: List<String>): List<Uri> {
        val dir = File(context.cacheDir, "hybrid-scenes").apply { mkdirs() }
        val stamp = System.currentTimeMillis()
        return imagesBase64.mapIndexed { index, base64 ->
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            val file = File(dir, "scene-$stamp-$index.jpg")
            file.writeBytes(bytes)
            Uri.fromFile(file)
        }
    }
}

/**
 * «جسر Flow» import: take an MP4 the user downloaded from Google Flow,
 * optionally add built-in music or a picked audio file with the existing
 * [AudioVideoMerger] (video track copied untouched; any original audio
 * is replaced), and save to Movies/AbdAI.
 */
object FlowClipImporter {

    fun import(
        context: Context,
        clipUri: Uri,
        audioMode: VideoAudioMode,
        musicStyle: SoundSynth.Style,
        audioUri: Uri?,
    ): VideoRenderResult {
        val stamp = System.currentTimeMillis()
        val clipFile = File(context.cacheDir, "flow-clip-$stamp.mp4")
        try {
            context.contentResolver.openInputStream(clipUri)?.use { input ->
                clipFile.outputStream().use { input.copyTo(it) }
            } ?: error("تعذر قراءة المقطع المختار")
            if (clipFile.length() == 0L) error("المقطع المختار فارغ")

            var warning: String? = null
            val finalFile = when (audioMode) {
                VideoAudioMode.NONE -> clipFile
                VideoAudioMode.BUILTIN, VideoAudioMode.FILE -> {
                    val merged = File(context.cacheDir, "flow-merged-$stamp.mp4")
                    try {
                        if (audioMode == VideoAudioMode.BUILTIN) {
                            val duration = durationSeconds(clipFile)
                            val wav = File(context.cacheDir, "flow-music-$stamp.wav")
                            try {
                                SoundSynth.generate(wav, duration, musicStyle)
                                AudioVideoMerger.mergeFile(context, clipFile, wav, merged)
                            } finally {
                                wav.delete()
                            }
                        } else {
                            val picked = audioUri ?: error("اختر ملفًا صوتيًا أولًا")
                            AudioVideoMerger.merge(context, clipFile, picked, merged)
                        }
                        clipFile.delete()
                        merged
                    } catch (e: Exception) {
                        merged.delete()
                        warning = "تعذر إضافة الصوت (${e.message}) — " +
                            "حُفظ مقطع Flow كما هو"
                        clipFile
                    }
                }
            }
            val uri = VideoTools.saveToMovies(context, finalFile)
            return VideoRenderResult(uri, warning)
        } finally {
            clipFile.delete()
        }
    }

    private fun durationSeconds(file: File): Float {
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val ms = retriever.extractMetadata(
                android.media.MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: 8_000L
            (ms / 1000f).coerceIn(1f, 600f)
        } catch (e: Exception) {
            8f
        } finally {
            runCatching { retriever.release() }
        }
    }
}
