package com.abd.allai

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * Owns the LiteRT-LM Engine + Conversation.
 *
 * Rules from the official Android docs, all enforced here:
 * - initialize() runs on a background thread.
 * - Engine and Conversation are owned by ONE single-thread executor
 *   (create / stream / cancel / close all go through it).
 * - close() is called at most once per Engine/Conversation, and an Engine
 *   whose initialize() failed is never closed.
 */
class EngineManager {

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "abd-ai-engine").apply { isDaemon = true }
    }
    private val dispatcher: CoroutineDispatcher = executor.asCoroutineDispatcher()

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var engineClosed = false
    private var conversationClosed = true

    @Volatile
    var backendUsed: String? = null
        private set

    val isReady: Boolean get() = engine != null

    /**
     * Load [model] from [modelFile]. AUTO tries GPU first, then CPU.
     * Returns the backend name actually used ("GPU"/"CPU").
     * Throws with an Arabic message if every attempt fails.
     */
    suspend fun load(
        model: AiModel,
        modelFile: File,
        cacheDir: File,
        pref: BackendPref
    ): String = withContext(dispatcher) {
        closeConversationLocked()
        closeEngineLocked()

        val attempts: List<Pair<String, () -> Backend>> = when (pref) {
            BackendPref.AUTO -> listOf("GPU" to { Backend.GPU() }, "CPU" to { Backend.CPU() })
            BackendPref.GPU -> listOf("GPU" to { Backend.GPU() })
            BackendPref.CPU -> listOf("CPU" to { Backend.CPU() })
        }

        var lastError: Throwable? = null
        for ((name, makeBackend) in attempts) {
            val candidate = Engine(
                EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = makeBackend(),
                    visionBackend = if (model.multimodal) makeBackend() else null,
                    audioBackend = if (model.multimodal) Backend.CPU() else null,
                    maxNumTokens = model.maxNumTokens,
                    maxNumImages = if (model.multimodal) 1 else null,
                    cacheDir = cacheDir.absolutePath
                )
            )
            try {
                candidate.initialize()
                engine = candidate
                engineClosed = false
                backendUsed = name
                return@withContext name
            } catch (t: Throwable) {
                // Docs: do not close an engine that failed to initialize.
                lastError = t
            }
        }
        backendUsed = null
        throw IllegalStateException(
            "تعذر تحميل النموذج على هذا الهاتف. جرّب المعالج CPU من الإعدادات أو نموذجًا أخف." +
                (lastError?.message?.let { "\n($it)" } ?: "")
        )
    }

    /** Start a fresh conversation (new mode / temperature / restored history). */
    suspend fun newConversation(
        systemPrompt: String,
        temperature: Float,
        history: List<ChatMessage>
    ) {
        withContext(dispatcher) {
            val eng = engine ?: throw IllegalStateException("المحرك غير جاهز")
            closeConversationLocked()
            val initial = history
                .filter { it.text.isNotBlank() }
                .takeLast(20)
                .map { m ->
                    if (m.role == "user") Message.user(m.text) else Message.model(m.text)
                }
            conversation = eng.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(systemPrompt),
                    initialMessages = initial,
                    samplerConfig = SamplerConfig(
                        topK = 40,
                        topP = 0.95,
                        temperature = temperature.toDouble()
                    )
                )
            )
            conversationClosed = false
        }
    }

    /**
     * Stream a reply as text chunks. Chunks are normally deltas; if a build
     * ever sends cumulative text we detect it and emit only the new part.
     */
    fun send(text: String, imageFile: File?): Flow<String> {
        val conv = conversation
            ?: throw IllegalStateException("لا توجد محادثة جاهزة — انتظر تحميل النموذج")
        val parts = mutableListOf<Content>()
        if (imageFile != null) parts += Content.ImageFile(imageFile.absolutePath)
        parts += Content.Text(text)
        var accumulated = ""
        return conv.sendMessageAsync(Contents.of(parts))
            .map { message: Message ->
                val chunk = message.contents.contents
                    .filterIsInstance<Content.Text>()
                    .joinToString("") { it.text }
                val delta = when {
                    chunk.isEmpty() -> ""
                    chunk.startsWith(accumulated) && chunk.length > accumulated.length ->
                        chunk.substring(accumulated.length)
                    else -> chunk
                }
                accumulated += delta
                delta
            }
            .flowOn(dispatcher)
    }

    /** Stop generation. Routed through the owning executor thread. */
    suspend fun cancel() {
        withContext(dispatcher) {
            runCatching { conversation?.cancelProcess() }
        }
    }

    suspend fun closeAll() {
        withContext(dispatcher) {
            closeConversationLocked()
            closeEngineLocked()
        }
    }

    /** Fire-and-forget shutdown for ViewModel.onCleared(). */
    fun shutdown() {
        executor.execute {
            closeConversationLocked()
            closeEngineLocked()
        }
        executor.shutdown()
    }

    private fun closeConversationLocked() {
        val conv = conversation
        if (conv != null && !conversationClosed) {
            conversationClosed = true
            runCatching { conv.close() }
        }
        conversation = null
    }

    private fun closeEngineLocked() {
        val eng = engine
        if (eng != null && !engineClosed) {
            engineClosed = true
            runCatching { eng.close() }
        }
        engine = null
        backendUsed = null
    }
}
