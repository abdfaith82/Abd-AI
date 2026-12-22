package com.abd.allai

import java.util.Locale

/** A downloadable on-device model. All models are Apache-2.0, ungated, no token needed. */
data class AiModel(
    val id: String,
    val nameAr: String,
    val nameEn: String,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val multimodal: Boolean,
    val contextTokens: Int,
    val maxNumTokens: Int,
    val recommendedRamGb: Int,
    val tagline: String,
    val capabilities: String
)

object ModelCatalog {
    val models: List<AiModel> = listOf(
        AiModel(
            id = "qwen3-0.6b",
            nameAr = "خفيف سريع",
            nameEn = "Qwen3 0.6B",
            fileName = "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
            url = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/" +
                "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
            sizeBytes = 343_490_560L,
            multimodal = false,
            contextTokens = 4096,
            maxNumTokens = 4096,
            recommendedRamGb = 3,
            tagline = "الأسرع والأخف — مناسب للهواتف الضعيفة والبداية السريعة",
            capabilities = "نص فقط • سياق 4096 • عربي وإنجليزي ولغات أخرى"
        ),
        AiModel(
            id = "gemma4-e2b",
            nameAr = "شامل موصى به",
            nameEn = "Gemma 4 E2B",
            fileName = "gemma-4-E2B-it.litertlm",
            url = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/" +
                "gemma-4-E2B-it.litertlm",
            sizeBytes = 2_481_831_936L,
            multimodal = true,
            contextTokens = 32768,
            maxNumTokens = 8192,
            recommendedRamGb = 6,
            tagline = "التوازن الأفضل: ذكاء قوي وذاكرة نشطة منخفضة بفضل PLE",
            capabilities = "نص + صورة + صوت • أكثر من 140 لغة منها العربية • سياق حتى 32K"
        ),
        AiModel(
            id = "gemma4-e4b",
            nameAr = "الأقوى",
            nameEn = "Gemma 4 E4B",
            fileName = "gemma-4-E4B-it.litertlm",
            url = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/" +
                "gemma-4-E4B-it.litertlm",
            sizeBytes = 3_486_040_064L,
            multimodal = true,
            contextTokens = 32768,
            maxNumTokens = 8192,
            recommendedRamGb = 8,
            tagline = "أعلى جودة للهواتف القوية — أبطأ ويحتاج ذاكرة أكبر",
            capabilities = "نص + صورة + صوت • أكثر من 140 لغة منها العربية • سياق حتى 32K"
        )
    )

    fun byId(id: String?): AiModel? = models.firstOrNull { it.id == id }

    /** Pick a sensible default for the phone's actual RAM. */
    fun recommendedForRam(ramGb: Double): AiModel = when {
        ramGb >= 7.5 -> models[2]
        ramGb >= 5.0 -> models[1]
        else -> models[0]
    }
}

data class ChatMode(
    val id: String,
    val title: String,
    val systemPrompt: String,
    val suggestions: List<String>
)

private const val BASE_RULES =
    "أنت «عبد AI»، مساعد ذكاء اصطناعي يعمل بالكامل على هاتف المستخدم دون إنترنت. " +
        "أجب بالعربية الفصحى الواضحة افتراضيًا، وإن كتب المستخدم بلغة أخرى فأجب بلغته. " +
        "كن دقيقًا ومختصرًا ما لم يُطلب التفصيل، ورتّب الإجابة بعناوين ونقاط عند الحاجة. " +
        "إذا لم تكن متأكدًا فقل ذلك صراحة ولا تخترع معلومات أو مصادر."

object Modes {
    val all: List<ChatMode> = listOf(
        ChatMode(
            "general", "شامل",
            "$BASE_RULES ساعد في الأسئلة العامة والتخطيط والأفكار وحل المشكلات خطوة بخطوة.",
            listOf(
                "اشرح لي الفرق بين الذكاء الاصطناعي على الهاتف والسحابي ببساطة",
                "ساعدني أخطط ليومي غدًا: عمل، عائلة، وتعلّم ساعة واحدة",
                "ما أفضل طريقة لتعلم الإنجليزية في 20 دقيقة يوميًا؟",
                "اكتب لي رسالة اعتذار مهذبة لعميل تأخر طلبه"
            )
        ),
        ChatMode(
            "coding", "برمجة",
            "$BASE_RULES أنت مهندس برمجيات خبير خاصة في أندرويد وكوتلن. " +
                "اشرح الكود باختصار ثم اعرضه كاملًا قابلًا للنسخ، ونبّه على الأخطاء الشائعة.",
            listOf(
                "اكتب دالة كوتلن تتحقق من صحة البريد الإلكتروني مع شرحها",
                "كيف أبني شاشة تسجيل دخول في Jetpack Compose؟",
                "اشرح الفرق بين StateFlow و SharedFlow بمثال",
                "راجع هذا الكود واقترح تحسينات: الصق الكود هنا"
            )
        ),
        ChatMode(
            "writing", "كتابة ومحتوى",
            "$BASE_RULES أنت كاتب محتوى عربي محترف. اكتب بأسلوب جذاب واضح، " +
                "واقترح عناوين بديلة عند كتابة منشورات أو مقالات.",
            listOf(
                "اكتب منشورًا تسويقيًا قصيرًا عن مطابخ معدنية عصرية",
                "اقترح 10 عناوين جذابة لفيديو عن توفير بطارية الهاتف",
                "حوّل هذه الأفكار إلى مقال مرتب: اكتب أفكارك هنا",
                "اكتب سيرة ذاتية مختصرة لحرفي معادن بخبرة 10 سنوات"
            )
        ),
        ChatMode(
            "translate", "ترجمة",
            "$BASE_RULES أنت مترجم محترف بين العربية والإنجليزية ولغات أخرى. " +
                "ترجم المعنى بدقة وبأسلوب طبيعي، واذكر بدائل للعبارات الصعبة فقط عند الحاجة. " +
                "إذا أرسل المستخدم نصًا دون طلب، ترجمه إلى اللغة الأخرى مباشرة.",
            listOf(
                "ترجم إلى الإنجليزية: نصنع مطابخ معدنية بجودة تدوم سنوات",
                "ترجم إلى العربية: Quality craftsmanship, delivered on time",
                "ما معنى عبارة break the ice وكيف أستخدمها؟",
                "صحّح ترجمتي الإنجليزية واشرح الأخطاء: الصقها هنا"
            )
        ),
        ChatMode(
            "study", "تلخيص ودراسة",
            "$BASE_RULES أنت معلّم صبور. لخّص النصوص في نقاط رئيسية، واشرح المفاهيم " +
                "بأمثلة بسيطة، واصنع أسئلة مراجعة قصيرة عند الطلب.",
            listOf(
                "لخّص النص التالي في 5 نقاط: الصق النص هنا",
                "اشرح لي قانون نيوتن الثاني بمثال من الحياة اليومية",
                "اصنع خطة مذاكرة أسبوعية لتعلم أساسيات البرمجة",
                "اختبرني بأسئلة قصيرة في التاريخ الإسلامي"
            )
        ),
        ChatMode(
            "business", "أعمال وتسويق",
            "$BASE_RULES أنت مستشار أعمال وتسويق للمشاريع الصغيرة. قدّم خطوات عملية " +
                "قابلة للتنفيذ بميزانية محدودة، مع أرقام وأمثلة واقعية دون وعود مبالغ فيها.",
            listOf(
                "كيف أزيد مبيعات ورشة مطابخ عبر فيسبوك وواتساب؟",
                "اكتب خطة تسويق شهرية بسيطة لمنتج رقمي بسعر 12 دولارًا",
                "كيف أحدد سعر منتجي دون خسارة أو مبالغة؟",
                "اكتب ردًا احترافيًا على عميل يطلب تخفيضًا كبيرًا"
            )
        ),
        ChatMode(
            "kitchen", "مطابخ ومعادن",
            "$BASE_RULES أنت خبير في المطابخ المعدنية وأعمال المعادن والستانلس والألمنيوم: " +
                "القياسات، الخامات، القص واللحام والتشطيب، تقدير التكاليف، وسلامة الورشة. " +
                "اسأل عن القياسات الناقصة قبل الحساب النهائي.",
            listOf(
                "كيف أحسب كمية ألواح الستانلس لمطبخ طوله 3 أمتار؟",
                "ما الفرق بين ستانلس 304 و430 للمطابخ؟",
                "اقترح تصميم مطبخ معدني صغير 2×3 أمتار بتكلفة معقولة",
                "ما أهم قواعد السلامة عند قص ولحام المعادن؟"
            )
        ),
        ChatMode(
            "youtube", "يوتيوب وفيديو",
            "$BASE_RULES أنت خبير قنوات يوتيوب والفيديوهات القصيرة. ساعد في الأفكار " +
                "والعناوين والوصف والوسوم ونصوص الفيديو القصيرة (أقل من دقيقة) بخطّاف قوي في أول 3 ثوانٍ.",
            listOf(
                "اكتب نص فيديو قصير 40 ثانية عن خطأ يبوّظ بطارية الهاتف",
                "اقترح 10 أفكار فيديوهات قصيرة لقناة نصائح تقنية",
                "اكتب وصفًا ووسومًا لفيديو عن تنظيم المطبخ",
                "كيف أزيد مشاهدات الشورتس دون إعلانات؟"
            )
        )
    )

    fun byId(id: String?): ChatMode = all.firstOrNull { it.id == id } ?: all[0]
}

enum class BackendPref(val title: String) {
    AUTO("تلقائي (GPU ثم CPU)"),
    GPU("GPU فقط"),
    CPU("CPU فقط")
}

data class ChatMessage(
    val role: String, // "user" or "assistant"
    val text: String,
    val timeMs: Long = System.currentTimeMillis(),
    val hasImage: Boolean = false
)

fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "—"
    val units = arrayOf("بايت", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit++
    }
    return if (unit == 0) "$bytes بايت"
    else String.format(Locale.US, "%.2f %s", value, units[unit])
}

fun formatSpeed(bytesPerSec: Double): String =
    if (bytesPerSec <= 0) "—" else formatBytes(bytesPerSec.toLong()) + "/ث"
