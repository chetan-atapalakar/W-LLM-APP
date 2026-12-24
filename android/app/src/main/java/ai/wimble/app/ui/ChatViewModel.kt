package ai.wimble.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import ai.wimble.app.data.ApiMessage
import ai.wimble.app.data.ChatApi
import ai.wimble.app.data.ConversationEntity
import ai.wimble.app.data.MessageEntity
import ai.wimble.app.data.SecureTokenStore
import ai.wimble.app.data.WimbleDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class ChatMessage(val role: String, val content: String)
data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val isSending: Boolean = false,
    val error: String? = null
)

data class SavedConversation(
    val id: String,
    val title: String,
    val model: String,
    val createdAt: Long,
    val updatedAt: Long,
    val messages: List<ChatMessage>,
    val pinned: Boolean
)

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private val database = WimbleDatabase.get(application)
    private val dao = database.conversationDao()
    private val tokenStore = SecureTokenStore(application)
    private val persistenceMutex = Mutex()
    private val deletedConversationIds = ConcurrentHashMap.newKeySet<String>()

    private var activeChatCall: Call? = null
    private var activeModelCall: Call? = null
    private var requestGeneration = 0L
    private var modelRefreshGeneration = 0L

    var state by mutableStateOf(ChatUiState())
        private set
    var conversations by mutableStateOf<List<SavedConversation>>(emptyList())
        private set
    var currentConversationId by mutableStateOf<String?>(null)
        private set
    var activeModel by mutableStateOf("W Velocx")
        private set
    var baseUrl by mutableStateOf("http://10.0.2.2:8000/")
        private set
    var gatewayToken by mutableStateOf(tokenStore.read().orEmpty())
        private set
    var baseUrlError by mutableStateOf<String?>(null)
        private set
    var modelAvailability by mutableStateOf<Map<String, Boolean>>(emptyMap())
        private set
    var modelStatusMessage by mutableStateOf<String?>(null)
        private set

    private var api = ChatApi(baseUrl, gatewayToken)

    init {
        refreshConversations()
    }

    fun refreshConversations() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                persistenceMutex.withLock { loadConversationRecords() }
            }.onSuccess { saved ->
                withContext(Dispatchers.Main.immediate) { conversations = saved }
            }.onFailure { exception ->
                withContext(Dispatchers.Main.immediate) {
                    state = state.copy(error = "Could not load Library: ${exception.message ?: "database error"}")
                }
            }
        }
    }

    private suspend fun loadConversationRecords(): List<SavedConversation> {
        return dao.getAll().map { item ->
            val record = item.conversation
            SavedConversation(
                id = record.id,
                title = record.title,
                model = record.model,
                createdAt = record.createdAt,
                updatedAt = record.updatedAt,
                messages = item.messages.sortedBy { it.position }.map { ChatMessage(it.role, it.content) },
                pinned = record.pinned
            )
        }
    }

    fun refreshModels() {
        val generation = ++modelRefreshGeneration
        activeModelCall?.cancel()
        activeModelCall = api.fetchModels(
            onResult = { availability ->
                if (generation == modelRefreshGeneration) {
                    modelAvailability = availability
                    modelStatusMessage = null
                    activeModelCall = null
                }
            },
            onError = { message ->
                if (generation == modelRefreshGeneration) {
                    modelStatusMessage = message
                    activeModelCall = null
                }
            }
        )
    }

    fun setBaseUrl(value: String): Boolean {
        return try {
            val candidate = ChatApi(value, gatewayToken)
            val normalized = value.trim().let { if (it.endsWith("/")) it else "$it/" }
            if (state.isSending) persistCurrent()
            cancelActiveRequest()
            activeModelCall?.cancel()
            modelRefreshGeneration++
            baseUrl = normalized
            api = candidate
            baseUrlError = null
            modelAvailability = emptyMap()
            true
        } catch (exception: IllegalArgumentException) {
            baseUrlError = exception.message ?: "Invalid backend URL."
            false
        }
    }

    fun updateConnection(url: String, token: String): Boolean {
        return try {
            val normalizedUrl = url.trim().let {
                if (it.endsWith("/")) it else "$it/"
            }
            val normalizedToken = token.trim()
            val candidate = ChatApi(normalizedUrl, normalizedToken)

            // Validate the URL first; persist the credential before mutating live state.
            if (normalizedToken != gatewayToken) tokenStore.write(normalizedToken)

            val changed = normalizedUrl != baseUrl || normalizedToken != gatewayToken
            if (changed) {
                if (state.isSending) persistCurrent()
                cancelActiveRequest()
                activeModelCall?.cancel()
                modelRefreshGeneration++
            }

            baseUrl = normalizedUrl
            gatewayToken = normalizedToken
            api = candidate
            baseUrlError = null
            modelAvailability = emptyMap()
            if (changed) refreshModels()
            true
        } catch (exception: Exception) {
            baseUrlError = exception.message ?: "Could not update the Wimble connection."
            false
        }
    }

    fun updateGatewayToken(value: String): Boolean {
        val normalized = value.trim()
        return try {
            tokenStore.write(normalized)
            gatewayToken = normalized
            api = ChatApi(baseUrl, gatewayToken)
            refreshModels()
            baseUrlError = null
            true
        } catch (exception: Exception) {
            baseUrlError = "Could not securely store the gateway token: ${exception.message ?: "device security error"}"
            false
        }
    }

    private fun persistCurrent() {
        val snapshot = state.messages.filterNot { it.role == "assistant" && it.content.isBlank() }
        if (snapshot.none { it.role == "user" }) return

        val now = System.currentTimeMillis()
        val id = currentConversationId ?: UUID.randomUUID().toString().also { currentConversationId = it }
        val generatedTitle = snapshot.firstOrNull { it.role == "user" }?.content
            ?.replace("\n", " ")?.trim()?.take(52)?.ifBlank { "New conversation" }
            ?: "New conversation"
        val model = activeModel
        val rows = snapshot.mapIndexed { index, message ->
            MessageEntity(
                conversationId = id,
                role = message.role,
                content = message.content,
                position = index
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                persistenceMutex.withLock {
                    if (id in deletedConversationIds) {
                        loadConversationRecords()
                    } else {
                        database.withTransaction {
                            val existing = dao.getConversation(id)
                            dao.upsertConversation(
                                ConversationEntity(
                                    id = id,
                                    title = if (existing?.titleEdited == true) existing.title else generatedTitle,
                                    model = model,
                                    createdAt = existing?.createdAt ?: now,
                                    updatedAt = now,
                                    pinned = existing?.pinned ?: false,
                                    titleEdited = existing?.titleEdited ?: false
                                )
                            )
                            dao.deleteMessages(id)
                            if (rows.isNotEmpty()) dao.insertMessages(rows)
                        }
                        loadConversationRecords()
                    }
                }
            }.onSuccess { saved ->
                withContext(Dispatchers.Main.immediate) { conversations = saved }
            }.onFailure { exception ->
                withContext(Dispatchers.Main.immediate) {
                    state = state.copy(error = "Could not save conversation: ${exception.message ?: "database error"}")
                }
            }
        }
    }

    private fun cancelActiveRequest() {
        requestGeneration++
        activeChatCall?.cancel()
        activeChatCall = null
        if (state.isSending) {
            val current = state.messages.toMutableList()
            if (current.lastOrNull()?.let { it.role == "assistant" && it.content.isBlank() } == true) {
                current.removeAt(current.lastIndex)
            }
            state = state.copy(messages = current, isSending = false)
        }
    }

    private fun isCurrentRequest(generation: Long, conversationId: String): Boolean {
        return generation == requestGeneration && currentConversationId == conversationId
    }

    fun send(text: String, model: String) {
        val prompt = text.trim()
        if (prompt.isEmpty() || state.isSending) return
        if (prompt.length > 50_000) {
            state = state.copy(error = "Messages must be 50,000 characters or fewer.")
            return
        }

        val conversationId = currentConversationId ?: UUID.randomUUID().toString()
        currentConversationId = conversationId
        activeModel = model
        val generation = ++requestGeneration
        val history = state.messages + ChatMessage("user", prompt)
        state = state.copy(messages = history + ChatMessage("assistant", ""), isSending = true, error = null)
        persistCurrent()

        val contextWindow = history.takeLast(100).let { recent ->
            // Claude Messages requires the first conversation turn to be a user turn.
            if (recent.firstOrNull()?.role == "assistant") recent.drop(1) else recent
        }
        val apiHistory = contextWindow.map { ApiMessage(it.role, it.content) }
        activeChatCall = api.stream(
            model = model,
            messages = apiHistory,
            onDelta = { chunk ->
                if (isCurrentRequest(generation, conversationId)) {
                    val current = state.messages.toMutableList()
                    val last = current.lastOrNull()
                    if (last?.role == "assistant") {
                        current[current.lastIndex] = last.copy(content = last.content + chunk)
                        state = state.copy(messages = current)
                    }
                }
            },
            onError = { message ->
                if (isCurrentRequest(generation, conversationId)) {
                    activeChatCall = null
                    val current = state.messages.toMutableList()
                    if (current.lastOrNull()?.let { it.role == "assistant" && it.content.isBlank() } == true) {
                        current.removeAt(current.lastIndex)
                    }
                    state = state.copy(messages = current, isSending = false, error = message)
                    persistCurrent()
                }
            },
            onComplete = {
                if (isCurrentRequest(generation, conversationId)) {
                    activeChatCall = null
                    val current = state.messages.toMutableList()
                    val finalAssistant = current.lastOrNull()
                    val hasResponseContent = finalAssistant?.role == "assistant" &&
                        finalAssistant.content.isNotBlank()
                    if (finalAssistant?.role == "assistant" && finalAssistant.content.isBlank()) {
                        current.removeAt(current.lastIndex)
                    }
                    state = state.copy(
                        messages = current,
                        isSending = false,
                        error = if (hasResponseContent) null else "The model returned an empty response."
                    )
                    persistCurrent()
                }
            }
        )
    }

    fun openConversation(id: String) {
        if (id in deletedConversationIds) return
        val record = conversations.firstOrNull { it.id == id } ?: return
        persistCurrent()
        cancelActiveRequest()
        currentConversationId = record.id
        activeModel = record.model
        state = ChatUiState(messages = record.messages)
    }

    fun newChat() {
        persistCurrent()
        cancelActiveRequest()
        currentConversationId = null
        activeModel = "W Velocx"
        state = ChatUiState()
    }

    fun renameConversation(id: String, newTitle: String) {
        val normalized = newTitle.trim().replace("\\s+".toRegex(), " ")
        if (normalized.isBlank() || normalized.length > 80) {
            state = state.copy(error = "A conversation title must contain 1–80 characters.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                persistenceMutex.withLock {
                    dao.renameConversation(id, normalized)
                    loadConversationRecords()
                }
            }.onSuccess { saved ->
                withContext(Dispatchers.Main.immediate) { conversations = saved }
            }.onFailure { exception ->
                withContext(Dispatchers.Main.immediate) {
                    state = state.copy(error = "Could not rename conversation: ${exception.message ?: "database error"}")
                }
            }
        }
    }

    fun setConversationPinned(id: String, pinned: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                persistenceMutex.withLock {
                    dao.setPinned(id, pinned)
                    loadConversationRecords()
                }
            }.onSuccess { saved ->
                withContext(Dispatchers.Main.immediate) { conversations = saved }
            }.onFailure { exception ->
                withContext(Dispatchers.Main.immediate) {
                    state = state.copy(error = "Could not update pinned conversation: ${exception.message ?: "database error"}")
                }
            }
        }
    }

    fun deleteConversation(id: String) {
        deletedConversationIds.add(id)
        val wasCurrentConversation = currentConversationId == id
        if (wasCurrentConversation) cancelActiveRequest()

        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                persistenceMutex.withLock {
                    dao.deleteConversationById(id)
                    loadConversationRecords()
                }
            }.onSuccess { saved ->
                withContext(Dispatchers.Main.immediate) {
                    if (currentConversationId == id) {
                        currentConversationId = null
                        activeModel = "W Synax"
                        state = ChatUiState()
                    }
                    conversations = saved
                }
            }.onFailure { exception ->
                deletedConversationIds.remove(id)
                withContext(Dispatchers.Main.immediate) {
                    state = state.copy(error = "Could not delete conversation: ${exception.message ?: "database error"}")
                    if (wasCurrentConversation && currentConversationId == id) persistCurrent()
                }
            }
        }
    }

    fun dismissError() {
        state = state.copy(error = null)
    }

    override fun onCleared() {
        cancelActiveRequest()
        activeModelCall?.cancel()
        super.onCleared()
    }
}
