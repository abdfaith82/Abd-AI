package com.abd.allai

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * State for the video tab. Held outside composition so switching tabs
 * mid-render does not cancel the render; process death resets it.
 */
object VideoTabState {
    val imageUris = mutableStateListOf<Uri>()
    var aspect by mutableStateOf(VideoAspect.VERTICAL)
    var secondsPerImage by mutableStateOf(3)
    var audioMode by mutableStateOf(VideoAudioMode.BUILTIN)
    var musicStyle by mutableStateOf(SoundSynth.Style.CLASSIC)
    var audioUri by mutableStateOf<Uri?>(null)
    var audioName by mutableStateOf<String?>(null)
    /** «وصف الحركة» — blank means classic Ken Burns («بدون وصف»). */
    var motionDescription by mutableStateOf("")
    var rendering by mutableStateOf(false)
        private set
    var progress by mutableStateOf(0)
        private set
    var status by mutableStateOf("اختر صورة أو أكثر ثم اضغط «إنشاء الفيديو»")
        private set
    var resultUri by mutableStateOf<Uri?>(null)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    fun start(context: android.content.Context) {
        if (rendering) {
            job?.cancel()
            return
        }
        if (imageUris.isEmpty()) {
            status = "اختر صورة واحدة على الأقل أولًا"
            return
        }
        if (audioMode == VideoAudioMode.FILE && audioUri == null) {
            status = "اختر ملفًا صوتيًا أو بدّل وضع الصوت"
            return
        }
        val motionSteps = MotionDescriptionParser.parse(motionDescription)
        if (motionDescription.isNotBlank() && motionSteps.isEmpty()) {
            status = "لم أفهم أي حركة من الوصف — جرّب كلمات مثل: تقترب، ترقص، " +
                "تدور، تقفز، تهتز… أو امسح الوصف للرندر العادي (بدون وصف)"
            return
        }
        val request = VideoRenderRequest(
            imageUris = imageUris.toList(),
            aspect = aspect,
            secondsPerImage = secondsPerImage,
            audioMode = audioMode,
            musicStyle = musicStyle,
            audioUri = audioUri,
            motionSteps = motionSteps,
        )
        rendering = true
        progress = 0
        resultUri = null
        status = "بدء الرندر…"
        val appContext = context.applicationContext
        job = scope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    VideoTools.render(appContext, request) { pct, label ->
                        scope.launch {
                            progress = pct
                            status = label
                        }
                    }
                }
                resultUri = result.uri
                status = result.warning ?: "تم ✅ حُفظ في Movies/AbdAI"
            } catch (e: CancellationException) {
                status = "أُلغي الرندر"
            } catch (e: Exception) {
                status = "خطأ: ${e.message ?: "فشل الرندر"}"
            } finally {
                rendering = false
            }
        }
    }
}

/**
 * «الحل الهجين» state (v1.3): Cloudflare scene generation + Flow bridge.
 * Held outside composition like [VideoTabState]; settings persist via
 * [Store] (typed by the user, nothing embedded in the app).
 */
object HybridState {
    var workerUrl by mutableStateOf("")
    var workerSecret by mutableStateOf("")
    var settingsLoaded by mutableStateOf(false)
        private set
    var sceneDescription by mutableStateOf("")
    var sceneCount by mutableStateOf(6)
    var sceneStyle by mutableStateOf(SceneStyle.CINEMATIC)
    var busy by mutableStateOf(false)
        private set
    var status by mutableStateOf(
        "اربط Worker الخاص بك على Cloudflare (مجاني) لتوليد صور مشاهد " +
            "من وصفك، ثم حرّكها هنا بالكود"
    )
        private set
    var flowDescription by mutableStateOf("")
    var veoPrompt by mutableStateOf("")
    var flowStatus by mutableStateOf("")
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun loadSettings(context: android.content.Context) {
        if (settingsLoaded) return
        val store = Store(context.applicationContext)
        workerUrl = store.workerUrl
        workerSecret = store.workerSecret
        settingsLoaded = true
    }

    fun saveSettings(context: android.content.Context) {
        val store = Store(context.applicationContext)
        store.workerUrl = workerUrl
        store.workerSecret = workerSecret
    }

    private fun missingSettings(): Boolean {
        if (workerUrl.isBlank() || workerSecret.isBlank()) {
            status = "أدخل رابط الـWorker والمفتاح السري أولًا " +
                "(من حساب Cloudflare المجاني الخاص بك — الشرح في README)"
            return true
        }
        return false
    }

    fun testConnection(context: android.content.Context) {
        if (busy || missingSettings()) return
        saveSettings(context)
        busy = true
        status = "اختبار الاتصال بالـWorker…"
        scope.launch {
            status = try {
                withContext(Dispatchers.IO) {
                    CloudflareClient.testConnection(workerUrl, workerSecret)
                }
            } catch (e: Exception) {
                e.message ?: "فشل اختبار الاتصال"
            } finally {
                busy = false
            }
        }
    }

    fun generateScenes(context: android.content.Context) {
        if (busy || VideoTabState.rendering || missingSettings()) return
        if (sceneDescription.isBlank()) {
            status = "اكتب وصف المشهد أولًا — مثال: شاب يركّب مطبخًا " +
                "حديثًا في ورشته ثم يعرضه بفخر"
            return
        }
        saveSettings(context)
        busy = true
        status = "توليد $sceneCount صور مشاهد على Cloudflare… قد يستغرق دقيقة"
        val appContext = context.applicationContext
        scope.launch {
            try {
                val prompts = PromptBuilder.scenePrompts(
                    sceneDescription, sceneCount, sceneStyle
                )
                val seed = (System.currentTimeMillis() % 100_000).toInt()
                val reply = withContext(Dispatchers.IO) {
                    CloudflareClient.generateScenes(
                        workerUrl, workerSecret, prompts, seed
                    )
                }
                if (reply.imagesBase64.isEmpty()) {
                    status = reply.error ?: "لم تصل أي صورة من الـWorker"
                } else {
                    val uris = withContext(Dispatchers.IO) {
                        CloudflareClient.saveScenesToCache(
                            appContext, reply.imagesBase64
                        )
                    }
                    VideoTabState.imageUris.clear()
                    VideoTabState.imageUris.addAll(uris)
                    status = reply.error
                        ?: "تم ✅ تولّدت ${uris.size} صور مشاهد — رتّبها أو " +
                            "احذف منها، اكتب وصف الحركة، ثم «إنشاء الفيديو»"
                }
            } catch (e: Exception) {
                status = e.message ?: "فشل توليد المشاهد"
            } finally {
                busy = false
            }
        }
    }

    fun prepareVeoPrompt() {
        if (flowDescription.isBlank()) {
            flowStatus = "اكتب وصف المقطع أولًا"
            return
        }
        veoPrompt = PromptBuilder.veoPrompt(flowDescription)
        flowStatus = "البرومبت جاهز — انسخه والصقه في Flow"
    }

    fun importFlowClip(context: android.content.Context, clipUri: Uri) {
        if (busy) return
        busy = true
        flowStatus = "استيراد مقطع Flow وإضافة الصوت…"
        val appContext = context.applicationContext
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    FlowClipImporter.import(
                        appContext, clipUri,
                        VideoTabState.audioMode,
                        VideoTabState.musicStyle,
                        VideoTabState.audioUri,
                    )
                }
                flowStatus = result.warning
                    ?: "تم ✅ حُفظ مقطع Flow في Movies/AbdAI"
            } catch (e: Exception) {
                flowStatus = "خطأ: ${e.message ?: "فشل الاستيراد"}"
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun VideoScreen() {
    val context = LocalContext.current
    val state = VideoTabState

    val imagesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            state.imageUris.clear()
            state.imageUris.addAll(uris.take(VideoTools.MAX_IMAGES))
        }
    }
    val audioLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            state.audioUri = uri
            state.audioName = queryDisplayName(context, uri) ?: "ملف صوتي مختار"
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Movie, contentDescription = null, tint = Gold)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "أدوات فيديو محلية",
                        fontWeight = FontWeight.Bold, color = Gold, fontSize = 17.sp
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "حوّل صور هاتفك إلى فيديو MP4 على الجهاز نفسه. اكتب «وصف " +
                        "الحركة» فيحرّك التطبيق الصورة بالكود كما وصفت وبالترتيب " +
                        "نفسه، أو اتركه فارغًا لحركة زوم وانسياب (Ken Burns). " +
                        "عدة صور = تسلسل بتلاشٍ بينها، مع موسيقى مدمجة أو ملف " +
                        "صوتي من عندك. مجاني وبدون إنترنت، ويُحفظ في Movies/AbdAI.",
                    color = TextMain, fontSize = 14.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "حد صريح: هذا تحريك للصورة كاملة بالكود حسب وصفك، وليس " +
                        "تحريك أجزاء الجسم ولا توليد مشاهد من نص مثل Veo.",
                    color = TextMuted, fontSize = 13.sp
                )
            }
        }

        // 0) Hybrid layer 1: Cloudflare scene generation (free tier)
        HybridCloudflareSection()

        // 1) Images
        Button(
            onClick = { imagesLauncher.launch("image/*") },
            enabled = !state.rendering,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(
                if (state.imageUris.isEmpty()) "اختيار الصور"
                else "الصور المختارة: ${state.imageUris.size} — تغيير"
            )
        }
        if (state.imageUris.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                state.imageUris.forEach { uri ->
                    Thumbnail(uri) {
                        if (!state.rendering) state.imageUris.remove(uri)
                    }
                }
            }
            Text(
                "اضغط صورة لإزالتها. صورة واحدة = فيديو بحركة زوم؛ عدة صور = تسلسل.",
                color = TextMuted, fontSize = 12.sp
            )
            if (state.imageUris.size > 1) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.imageUris.forEachIndexed { index, _ ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                if (!state.rendering && index > 0) {
                                    val uri = state.imageUris.removeAt(index)
                                    state.imageUris.add(index - 1, uri)
                                }
                            },
                            enabled = !state.rendering && index > 0,
                            label = { Text("${index + 1} ⬆ تقديم", fontSize = 12.sp) }
                        )
                    }
                }
            }
        }

        // 2) Motion description — «التحريك بالكود عن طريق الوصف»
        val motionSteps = remember(state.motionDescription) {
            MotionDescriptionParser.parse(state.motionDescription)
        }
        Text(
            "وصف الحركة — اكتب وسأحرّك الصورة بالكود",
            fontWeight = FontWeight.Bold, color = Gold, fontSize = 16.sp
        )
        OutlinedTextField(
            value = state.motionDescription,
            onValueChange = { state.motionDescription = it },
            enabled = !state.rendering,
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            placeholder = {
                Text("مثال: تقترب الصورة ثم تهتز وترقص وتدور وتقفز ثم تبتعد")
            },
            label = { Text("وصف الحركة (اتركه فارغًا للرندر العادي بدون وصف)") },
        )
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MotionExamples.forEach { example ->
                FilterChip(
                    selected = state.motionDescription == example,
                    onClick = { state.motionDescription = example },
                    enabled = !state.rendering,
                    label = { Text(example, fontSize = 12.sp) }
                )
            }
            if (state.motionDescription.isNotEmpty()) {
                FilterChip(
                    selected = false,
                    onClick = { state.motionDescription = "" },
                    enabled = !state.rendering,
                    label = { Text("مسح — بدون وصف", fontSize = 12.sp) }
                )
            }
        }
        when {
            motionSteps.isNotEmpty() -> {
                Text(
                    "فهمت هذه الحركات بالترتيب — المدة " +
                        "${"%.1f".format(MotionTimeline.totalSeconds(motionSteps))} ثانية" +
                        if (state.imageUris.size > 1) " لكل صورة" else "",
                    color = TextMain, fontSize = 13.sp
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    motionSteps.forEachIndexed { i, step ->
                        FilterChip(
                            selected = true,
                            onClick = {},
                            label = { Text("${i + 1}. ${step.kind.title}", fontSize = 12.sp) }
                        )
                    }
                }
            }
            state.motionDescription.isNotBlank() -> Text(
                "لم أفهم أي حركة بعد — جرّب كلمات مثل: تقترب، تبتعد، يمينًا، " +
                    "تهتز، ترقص، تقفز، تدور، دورة كاملة، تنقلب، تتمايل، تنبض، " +
                    "تظهر، تتلاشى… مع «ببطء/بسرعة» و«مرتين». أو امسح الوصف " +
                    "للرندر العادي (Ken Burns).",
                color = Gold, fontSize = 13.sp
            )
            else -> Text(
                "بدون وصف: حركة زوم وانسياب عادية (Ken Burns).",
                color = TextMuted, fontSize = 12.sp
            )
        }

        // 3) Aspect + duration
        Text("أبعاد الفيديو", fontWeight = FontWeight.SemiBold, color = TextMain)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VideoAspect.entries.forEach { aspect ->
                FilterChip(
                    selected = state.aspect == aspect,
                    onClick = { state.aspect = aspect },
                    enabled = !state.rendering,
                    label = { Text(aspect.title) }
                )
            }
        }
        if (motionSteps.isEmpty()) {
            Text(
                if (state.imageUris.size <= 1) "مدة الفيديو (ثوانٍ)" else "مدة كل صورة (ثوانٍ)",
                fontWeight = FontWeight.SemiBold, color = TextMain
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2, 3, 5, 8).forEach { seconds ->
                    FilterChip(
                        selected = state.secondsPerImage == seconds,
                        onClick = { state.secondsPerImage = seconds },
                        enabled = !state.rendering,
                        label = { Text("$seconds") }
                    )
                }
            }
        } else {
            Text(
                "المدة تأتي من وصف الحركة نفسه (مجموع الحركات، بين " +
                    "${MotionTimeline.MIN_SECONDS.toInt()} و" +
                    "${MotionTimeline.MAX_SECONDS.toInt()} ثانية لكل صورة).",
                color = TextMuted, fontSize = 12.sp
            )
        }

        // 3) Audio
        Text("الصوت", fontWeight = FontWeight.SemiBold, color = TextMain)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VideoAudioMode.entries.forEach { mode ->
                FilterChip(
                    selected = state.audioMode == mode,
                    onClick = { state.audioMode = mode },
                    enabled = !state.rendering,
                    label = { Text(mode.title) }
                )
            }
        }
        when (state.audioMode) {
            VideoAudioMode.BUILTIN -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val styles = listOf(
                    SoundSynth.Style.CLASSIC to "كلاسيك",
                    SoundSynth.Style.CALM to "هادئ",
                    SoundSynth.Style.ENERGETIC to "نشيط",
                    SoundSynth.Style.KIDS to "مرح",
                )
                styles.forEach { (style, title) ->
                    FilterChip(
                        selected = state.musicStyle == style,
                        onClick = { state.musicStyle = style },
                        enabled = !state.rendering,
                        label = { Text(title) }
                    )
                }
            }
            VideoAudioMode.FILE -> OutlinedButton(
                onClick = { audioLauncher.launch("audio/*") },
                enabled = !state.rendering,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.MusicNote, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(state.audioName ?: "اختيار ملف صوتي (mp3 / m4a / wav…)")
            }
            VideoAudioMode.NONE -> Unit
        }

        // 4) Render + result
        Button(
            onClick = { state.start(context) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (state.rendering) "إلغاء الرندر" else "إنشاء الفيديو على الهاتف")
        }
        if (state.rendering) {
            LinearProgressIndicator(
                progress = { state.progress / 100f },
                modifier = Modifier.fillMaxWidth()
            )
        }
        Text(state.status, color = TextMuted, fontSize = 14.sp)

        val result = state.resultUri
        if (result != null && !state.rendering) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(result, "video/mp4")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        })
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("فتح الفيديو") }
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "video/mp4"
                                putExtra(Intent.EXTRA_STREAM, result)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }, "مشاركة الفيديو")
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("مشاركة")
                }
            }
        }

        // 5) Hybrid layer 3: Google Flow (Veo) bridge
        FlowBridgeSection()
    }
}

@Composable
private fun HybridCloudflareSection() {
    val context = LocalContext.current
    val hybrid = HybridState
    hybrid.loadSettings(context)
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "توليد مشاهد بالذكاء (Cloudflare — مجاني)",
                fontWeight = FontWeight.Bold, color = Gold, fontSize = 16.sp
            )
            Text(
                "اكتب وصف المشهد بالعربية فيولّد Worker الخاص بك على " +
                    "Cloudflare صور المشاهد (FLUX) ضمن الحصة المجانية " +
                    "10,000 Neurons يوميًا — نحو 57 صورة أو 7–14 فيديو " +
                    "يوميًا بلا تكلفة، وعند نفادها تتوقف الطلبات دون " +
                    "فاتورة. ثم حرّك الصور هنا بالكود. الشخصيات شباب أو " +
                    "أطفال فقط دائمًا. الإعداد مرة واحدة: حساب Cloudflare " +
                    "مجاني ثم Worker من ملف cloudflare/worker.js في المشروع.",
                color = TextMain, fontSize = 13.sp
            )
            OutlinedTextField(
                value = hybrid.workerUrl,
                onValueChange = { hybrid.workerUrl = it },
                enabled = !hybrid.busy,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("رابط الـWorker (https://…workers.dev)") },
            )
            OutlinedTextField(
                value = hybrid.workerSecret,
                onValueChange = { hybrid.workerSecret = it },
                enabled = !hybrid.busy,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                label = { Text("المفتاح السري APP_SECRET") },
            )
            OutlinedButton(
                onClick = { hybrid.testConnection(context) },
                enabled = !hybrid.busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("اختبار الاتصال (لا يستهلك الحصة)") }
            OutlinedTextField(
                value = hybrid.sceneDescription,
                onValueChange = { hybrid.sceneDescription = it },
                enabled = !hybrid.busy,
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                placeholder = {
                    Text("مثال: شاب يركّب مطبخًا حديثًا في ورشته ثم يعرضه بفخر")
                },
                label = { Text("وصف المشهد بالعربية") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(4, 6, 8).forEach { count ->
                    FilterChip(
                        selected = hybrid.sceneCount == count,
                        onClick = { hybrid.sceneCount = count },
                        enabled = !hybrid.busy,
                        label = { Text("$count مشاهد") }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SceneStyle.entries.forEach { style ->
                    FilterChip(
                        selected = hybrid.sceneStyle == style,
                        onClick = { hybrid.sceneStyle = style },
                        enabled = !hybrid.busy,
                        label = { Text(style.title) }
                    )
                }
            }
            Button(
                onClick = { hybrid.generateScenes(context) },
                enabled = !hybrid.busy && !VideoTabState.rendering,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (hybrid.busy) "جارٍ التوليد…"
                    else "ولّد صور المشاهد ثم حرّكها هنا"
                )
            }
            if (hybrid.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Text(hybrid.status, color = TextMuted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun FlowBridgeSection() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val hybrid = HybridState
    val clipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) hybrid.importFlowClip(context, uri)
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "Google Flow (Veo) — جسر",
                fontWeight = FontWeight.Bold, color = Gold, fontSize = 16.sp
            )
            Text(
                "التطبيق يجهّز لك برومبت Veo احترافيًا من وصفك العربي " +
                    "وينسخه، وأنت تلصقه في Flow بمتصفح هاتفك وتولّد " +
                    "بنفسك، ثم تستورد المقطع هنا لإضافة الموسيقى والحفظ. " +
                    "لا أتمتة داخل Flow ولا متصفح مدمج.",
                color = TextMain, fontSize = 13.sp
            )
            Text(
                "تنبيه: رصيد Flow 50 كريديت يوميًا محفوظ لقنواتك، " +
                    "والمقطع الواحد 10 كريديت — لا تصرفه إلا بقرارك.",
                color = Gold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
            )
            OutlinedTextField(
                value = hybrid.flowDescription,
                onValueChange = { hybrid.flowDescription = it },
                enabled = !hybrid.busy,
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                placeholder = {
                    Text("مثال: شاب يفتح باب ورشته صباحًا ويدخل ضوء الشمس")
                },
                label = { Text("وصف مقطع Flow بالعربية") },
            )
            Button(
                onClick = {
                    hybrid.prepareVeoPrompt()
                    if (hybrid.veoPrompt.isNotEmpty()) {
                        clipboard.setText(AnnotatedString(hybrid.veoPrompt))
                    }
                },
                enabled = !hybrid.busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("جهّز برومبت Veo وانسخه") }
            if (hybrid.veoPrompt.isNotEmpty()) {
                OutlinedTextField(
                    value = hybrid.veoPrompt,
                    onValueChange = { hybrid.veoPrompt = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    label = { Text("برومبت Veo (قابل للنسخ والتعديل)") },
                )
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(hybrid.veoPrompt))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("نسخ البرومبت") }
            }
            OutlinedButton(
                onClick = {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://flow.google.com")
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("افتح Flow في المتصفح") }
            OutlinedButton(
                onClick = { clipLauncher.launch("video/*") },
                enabled = !hybrid.busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "استورد مقطع Flow (يُضاف له الصوت المختار أعلاه " +
                        "ويُحفظ في Movies/AbdAI)"
                )
            }
            if (hybrid.flowStatus.isNotEmpty()) {
                Text(hybrid.flowStatus, color = TextMuted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun Thumbnail(uri: Uri, onRemove: () -> Unit) {
    val context = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            VideoTools.decodeSampled(context, uri, maxDim = 256)
        }
    }
    Box(
        Modifier
            .size(72.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onRemove() }
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "صورة مختارة — اضغط للإزالة",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Icon(
            Icons.Filled.Close,
            contentDescription = null,
            tint = Gold,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(18.dp)
                .padding(2.dp)
        )
    }
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    } catch (e: Exception) {
        null
    }
}
