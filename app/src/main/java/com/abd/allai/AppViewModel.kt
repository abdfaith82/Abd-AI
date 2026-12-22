package com.abd.allai

import android.app.ActivityManager
import android.app.Application
import android.net.Uri
import android.os.StatFs
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

sealed interface ModelState {
    data object NotDownloaded : ModelState
    data class Partial(val bytes: Long) : ModelState
    data class Downloading(val progress: DownloadProgress) : ModelState
    data object Ready : ModelState
    data class Failed(val message: String, val partialBytes: Long) : ModelState
}

sealed interface EngineState {
    data object NoModel : EngineState
    data object Loading : EngineState
    data class Ready(val backend: String) : EngineState
    data class Failed(val message: String) : EngineState
}

enum class Tab(val title: String) {
    CHAT("المحادثة"), VIDEO("فيديو"), MODELS("النماذج"), SETTINGS("الإعدادات"), ABOUT("حول")
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = Store(app)
    private val engineManager = EngineManager()
    private val modelsDir = File(app.filesDir, "models").apply { mkdirs() }
    private val cacheDir = File(app.cacheDir, "litertlm").apply { mkdirs() }

    var tab by mutableStateOf(Tab.CHAT)
    var input by mutableStateOf("")
    val messages = mutableStateListOf<ChatMessage>()
    var isGenerating by mutableStateOf(false)
        private set
    var engineState by mutableStateOf<EngineState>(EngineState.NoModel)
        private set
    var activeModelId by mutableStateOf<String?>(store.activeModelId)
        private set
    var mode by mutableStateOf(Modes.byId(store.modeId))
        private set
    var backendPref by mutableStateOf(store.backendPref)
        private set
    var temperature by mutableStateOf(store.temperature)
        private set
    var notice by mutableStateOf<String?>(null)
    var attachedImagePath by mutableStateOf<String?>(null)
        private set
    var attachedFileName by mutableStateOf<String?>(null)
        private set
    private var attachedFileText: String? = null

    val modelStates = mutableStateMapOf<String, ModelState>()
    private val downloadJobs = mutableMapOf<String, Job>()
    private var generationJob: Job? = null
    private var stopRequested = false

    val ramGb: Double
    var freeStorageBytes by mutableStateOf(0L)
        private set

    val activeModel: AiModel? get() = ModelCatalog.byId(activeModelId)
    val recommendedModel: AiModel get() = ModelCatalog.recommendedForRam(ramGb)

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    init {
        val am = app.getSystemService(ActivityManager::class.java)
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        ramGb = info.totalMem / (1024.0 * 1024.0 * 1024.0)
        refreshStorage()
        messages.addAll(store.loadChat())
        refreshModelStates()
        // Auto-activate: stored choice if ready, else any ready model.
        val ready = ModelCatalog.models.filter { modelStates[it.id] == ModelState.Ready }
        val chosen = ready.firstOrNull { it.id == activeModelId } ?: ready.firstOrNull()
        if (chosen != null) {
            activeModelId = chosen.id
            store.activeModelId = chosen.id
            loadEngine(chosen)
        } else {
            tab = Tab.MODELS
        }
    }

    // ---------- files / storage ----------

    fun modelFile(model: AiModel) = File(modelsDir, model.fileName)
    private fun partFile(model: AiModel) = File(modelsDir, model.fileName + ".part")

    fun refreshStorage() {
        freeStorageBytes = runCatching {
            StatFs(modelsDir.absolutePath).availableBytes
        }.getOrDefault(0L)
    }

    private fun refreshModelStates() {
        ModelCatalog.models.forEach { model ->
            if (downloadJobs[model.id]?.isActive == true) return@forEach
            val final = modelFile(model)
            val part = partFile(model)
            modelStates[model.id] = when {
                final.exists() && final.length() == model.sizeBytes -> ModelState.Ready
                part.exists() && part.length() > 0 -> ModelState.Partial(part.length())
                else -> ModelState.NotDownloaded
            }
        }
        refreshStorage()
    }

    // ---------- download ----------

    fun startDownload(model: AiModel) {
        if (downloadJobs[model.id]?.isActive == true) return
        refreshStorage()
        val already = partFile(model).takeIf { it.exists() }?.length() ?: 0L
        val needed = model.sizeBytes - already
        if (freeStorageBytes < needed + 200L * 1024 * 1024) {
            notice = "مساحة التخزين غير كافية: تحتاج ${formatBytes(needed)} " +
                "والمتاح ${formatBytes(freeStorageBytes)}. حرّر مساحة ثم حاول مجددًا."
            return
        }
        notice = "بدأ تنزيل ${model.nameEn} (${formatBytes(model.sizeBytes)}). " +
            "يمكنك مغادرة الشاشة داخل التطبيق وسيستمر التنزيل."
        downloadJobs[model.id] = viewModelScope.launch {
            modelStates[model.id] = ModelState.Downloading(
                DownloadProgress(already, model.sizeBytes, 0.0)
            )
            try {
                Downloader.download(
                    url = model.url,
                    partFile = partFile(model),
                    finalFile = modelFile(model),
                    expectedBytes = model.sizeBytes
                ) { progress ->
                    modelStates[model.id] = ModelState.Downloading(progress)
                }
                modelStates[model.id] = ModelState.Ready
                notice = "اكتمل تنزيل ${model.nameEn}. يعمل الآن دون إنترنت."
                if (activeModelId == null || engineState !is EngineState.Ready) {
                    selectModel(model)
                }
            } catch (e: CancellationException) {
                val bytes = partFile(model).takeIf { it.exists() }?.length() ?: 0L
                modelStates[model.id] =
                    if (bytes > 0) ModelState.Partial(bytes) else ModelState.NotDownloaded
                notice = "أُوقف التنزيل مؤقتًا — يمكنك الاستئناف من حيث توقف."
                throw e
            } catch (e: Exception) {
                val bytes = partFile(model).takeIf { it.exists() }?.length() ?: 0L
                modelStates[model.id] = ModelState.Failed(
                    e.message ?: "حدث خطأ أثناء التنزيل", bytes
                )
                notice = "فشل تنزيل ${model.nameEn}: ${e.message ?: "خطأ غير معروف"}"
            } finally {
                downloadJobs.remove(model.id)
                refreshStorage()
            }
        }
    }

    fun pauseDownload(model: AiModel) {
        downloadJobs[model.id]?.cancel()
    }

    fun deleteModel(model: AiModel) {
        if (downloadJobs[model.id]?.isActive == true) return
        viewModelScope.launch {
            val wasActive = activeModelId == model.id
            if (wasActive) {
                stopGeneration()
                engineManager.closeAll()
                engineState = EngineState.NoModel
                activeModelId = null
                store.activeModelId = null
            }
            withContext(Dispatchers.IO) {
                modelFile(model).delete()
                partFile(model).delete()
            }
            refreshModelStates()
            notice = "حُذف نموذج ${model.nameEn} من الهاتف."
        }
    }

    // ---------- engine ----------

    fun selectModel(model: AiModel) {
        if (modelStates[model.id] != ModelState.Ready) {
            notice = "نزّل النموذج أولًا ثم اختره."
            return
        }
        if (isGenerating) {
            notice = "انتظر انتهاء الرد الحالي أو أوقفه أولًا."
            return
        }
        activeModelId = model.id
        store.activeModelId = model.id
        loadEngine(model)
    }

    fun retryEngine() {
        val model = activeModel ?: run {
            notice = "اختر نموذجًا منزّلًا أولًا."
            tab = Tab.MODELS
            return
        }
        loadEngine(model)
    }

    private fun loadEngine(model: AiModel) {
        engineState = EngineState.Loading
        viewModelScope.launch {
            try {
                val backend = engineManager.load(
                    model = model,
                    modelFile = modelFile(model),
                    cacheDir = cacheDir,
                    pref = backendPref
                )
                engineManager.newConversation(mode.systemPrompt, temperature, messages.toList())
                engineState = EngineState.Ready(backend)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                engineState = EngineState.Failed(
                    e.message ?: "تعذر تحميل النموذج. جرّب نموذجًا أخف أو معالج CPU."
                )
            }
        }
    }

    private fun recreateConversation(clearHistory: Boolean) {
        if (engineState !is EngineState.Ready) return
        viewModelScope.launch {
            runCatching {
                engineManager.newConversation(
                    mode.systemPrompt,
                    temperature,
                    if (clearHistory) emptyList() else messages.toList()
                )
            }.onFailure {
                engineState = EngineState.Failed(it.message ?: "تعذر بدء محادثة جديدة")
            }
        }
    }

    // ---------- chat ----------

    fun setMode(newMode: ChatMode) {
        if (newMode.id == mode.id) return
        if (isGenerating) {
            notice = "انتظر انتهاء الرد الحالي أو أوقفه أولًا."
            return
        }
        mode = newMode
        store.modeId = newMode.id
        messages.clear()
        store.clearChat()
        clearAttachments()
        recreateConversation(clearHistory = true)
        notice = "وضع «${newMode.title}» — بدأت محادثة جديدة."
    }

    fun newChat() {
        if (isGenerating) stopGeneration()
        messages.clear()
        store.clearChat()
        clearAttachments()
        input = ""
        recreateConversation(clearHistory = true)
    }

    fun clearHistory() {
        newChat()
        notice = "مُسح سجل المحادثة من الهاتف."
    }

    fun send(textOverride: String? = null) {
        val userText = (textOverride ?: input).trim()
        if (userText.isEmpty() && attachedFileText == null && attachedImagePath == null) return
        if (isGenerating) return
        val model = activeModel
        if (model == null || engineState !is EngineState.Ready) {
            notice = when {
                model == null -> "نزّل نموذجًا واختره أولًا من تبويب النماذج."
                engineState is EngineState.Loading -> "النموذج يُحمَّل الآن… انتظر لحظات."
                else -> "المحرك غير جاهز. اضغط إعادة المحاولة أو اختر نموذجًا آخر."
            }
            if (model == null) tab = Tab.MODELS
            return
        }
        val imageFile = attachedImagePath?.let { File(it) }?.takeIf { it.exists() }
        if (imageFile != null && !model.multimodal) {
            notice = "النموذج النشط (${model.nameEn}) نصي فقط ولا يفهم الصور. " +
                "اختر Gemma 4 E2B أو E4B لإرفاق الصور."
            return
        }

        val displayText = buildString {
            if (userText.isNotEmpty()) append(userText)
            attachedFileName?.let {
                if (isNotEmpty()) append("\n")
                append("[ملف مرفق: $it]")
            }
            if (imageFile != null) {
                if (isNotEmpty()) append("\n")
                append("[صورة مرفقة]")
            }
        }
        val promptText = buildString {
            append(userText.ifEmpty { "حلّل المرفق واشرحه باختصار." })
            attachedFileText?.let {
                append("\n\n--- محتوى الملف المرفق (${attachedFileName ?: "ملف"}) ---\n")
                append(it)
                append("\n--- نهاية الملف ---")
            }
        }

        messages.add(ChatMessage("user", displayText, hasImage = imageFile != null))
        messages.add(ChatMessage("assistant", ""))
        val assistantIndex = messages.lastIndex
        input = ""
        clearAttachments()
        isGenerating = true
        stopRequested = false

        generationJob = viewModelScope.launch {
            val builder = StringBuilder()
            try {
                engineManager.send(promptText, imageFile)
                    .catch { e ->
                        if (!stopRequested) throw e
                    }
                    .collect { delta ->
                        if (delta.isNotEmpty()) {
                            builder.append(delta)
                            if (assistantIndex <= messages.lastIndex) {
                                messages[assistantIndex] =
                                    messages[assistantIndex].copy(text = builder.toString())
                            }
                        }
                    }
                if (builder.isEmpty()) {
                    builder.append(
                        if (stopRequested) "(أُوقف التوليد)"
                        else "لم يصل رد من النموذج. حاول صياغة السؤال بشكل آخر."
                    )
                } else if (stopRequested) {
                    builder.append("\n\n(أُوقف التوليد)")
                }
            } catch (e: CancellationException) {
                if (builder.isEmpty()) builder.append("(أُوقف التوليد)")
                else builder.append("\n\n(أُوقف التوليد)")
            } catch (e: Exception) {
                builder.append(
                    "\n\nحدث خطأ أثناء التوليد: ${e.message ?: "خطأ غير معروف"}\n" +
                        "جرّب محادثة جديدة أو نموذجًا أخف أو معالج CPU من الإعدادات."
                )
            } finally {
                if (assistantIndex <= messages.lastIndex) {
                    messages[assistantIndex] =
                        messages[assistantIndex].copy(text = builder.toString().trim())
                }
                isGenerating = false
                store.saveChat(messages.toList())
            }
        }
    }

    fun stopGeneration() {
        if (!isGenerating) return
        stopRequested = true
        viewModelScope.launch { engineManager.cancel() }
        generationJob?.cancel()
    }

    // ---------- attachments ----------

    fun attachImage(uri: Uri) {
        val model = activeModel
        if (model != null && !model.multimodal) {
            notice = "النموذج النشط (${model.nameEn}) نصي فقط ولا يفهم الصور. " +
                "نزّل واختر Gemma 4 E2B أو E4B لإرفاق الصور."
            return
        }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val dir = File(getApplication<Application>().cacheDir, "attached")
                        .apply { mkdirs() }
                    val dest = File(dir, "img_${System.currentTimeMillis()}.jpg")
                    val inputStream = getApplication<Application>().contentResolver
                        .openInputStream(uri) ?: error("تعذر فتح الصورة")
                    inputStream.use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                    }
                    dest.absolutePath
                }
            }.onSuccess {
                attachedImagePath = it
                notice = "أُرفقت الصورة — اكتب سؤالك عنها ثم أرسل."
            }.onFailure {
                notice = "تعذر إرفاق الصورة: ${it.message ?: "خطأ غير معروف"}"
            }
        }
    }

    fun attachTextFile(uri: Uri, displayName: String?) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val raw = getApplication<Application>().contentResolver
                        .openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("تعذر فتح الملف")
                    raw
                }
            }.onSuccess { raw ->
                val maxChars = 12_000
                attachedFileText = raw.take(maxChars)
                attachedFileName = displayName ?: "ملف نصي"
                notice = if (raw.length > maxChars) {
                    "أُرفق الملف، لكنه طويل: سيُرسل أول $maxChars حرف فقط للنموذج."
                } else {
                    "أُرفق الملف (${raw.length} حرف) — اطلب تلخيصه أو تحليله."
                }
                if (input.isBlank()) input = "لخّص هذا الملف في نقاط رئيسية"
            }.onFailure {
                notice = "تعذر قراءة الملف: ${it.message ?: "خطأ غير معروف"}. " +
                    "تأكد أنه ملف نصي txt أو md."
            }
        }
    }

    fun clearAttachments() {
        attachedImagePath = null
        attachedFileName = null
        attachedFileText = null
    }

    // ---------- settings ----------

    fun setBackendPref(pref: BackendPref) {
        if (pref == backendPref) return
        backendPref = pref
        store.backendPref = pref
        val model = activeModel
        if (model != null && modelStates[model.id] == ModelState.Ready && !isGenerating) {
            loadEngine(model)
        }
        notice = "المعالج: ${pref.title}"
    }

    fun setTemperature(value: Float) {
        temperature = value
        store.temperature = value
    }

    fun applyTemperature() {
        // Temperature is part of the conversation sampler; recreate keeping history.
        recreateConversation(clearHistory = false)
        notice = "طُبّقت درجة الإبداع على المحادثة."
    }

    // ---------- TTS ----------

    fun speak(text: String) {
        val clean = text.replace(Regex("[#*_>`]"), "").take(3500)
        if (clean.isBlank()) return
        val existing = tts
        if (existing != null && ttsReady) {
            existing.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "abd-ai")
            return
        }
        tts = TextToSpeech(getApplication()) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts
                val result = engine?.setLanguage(Locale("ar"))
                ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                    result != TextToSpeech.LANG_NOT_SUPPORTED
                if (ttsReady) {
                    engine?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "abd-ai")
                } else {
                    notice = "النطق بالعربية غير متوفر على هذا الهاتف. " +
                        "ثبّت صوتًا عربيًا من إعدادات تحويل النص إلى كلام."
                }
            } else {
                notice = "تعذر تشغيل محرك النطق على هذا الهاتف."
            }
        }
    }

    fun stopSpeaking() {
        tts?.stop()
    }

    override fun onCleared() {
        tts?.shutdown()
        engineManager.shutdown()
        super.onCleared()
    }
}
