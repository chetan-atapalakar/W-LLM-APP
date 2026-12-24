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
import ai.wimble.app.data.WimbleDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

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
    val messages: List<ChatMessage>
)

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private val database = WimbleDatabase.get(application)
    private val dao = database.conversationDao()

    var state by mutableStateOf(ChatUiState())
        private set
    var conversations by mutableStateOf<List<SavedConversation>>(emptyList())
        private set
    var currentConversationId by mutableStateOf<String?>(null)
        private set
    var activeModel by mutableStateOf("W Synax")
        private set
    var baseUrl by mutableStateOf("http://10.0.2.2:8000/")
        private set
    var modelAvailability by mutableStateOf<Map<String, Boolean>>(emptyMap())
        private set
    var modelStatusMessage by mutableStateOf<String?>(null)
        private set

    private var api = ChatApi(baseUrl)

    init { refreshConversations() }

    fun refreshConversations() {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = dao.getAll().map { item ->
                val record = item.conversation
                SavedConversation(
                    id = record.id,
                    title = record.title,
                    model = record.model,
                    createdAt = record.createdAt,
                    updatedAt = record.updatedAt,
                    messages = item.messages.sortedBy { it.position }.map { ChatMessage(it.role, it.content) }
                )
            }
            withContext(Dispatchers.Main) { conversations = saved }
        }
    }

    fun refreshModels() {
        api.fetchModels(
            onResult = { availability -> modelAvailability = availability; modelStatusMessage = null },
            onError = { message -> modelStatusMessage = message }
        )
    }

    fun setBaseUrl(value: String) {
        val normalized = value.trim()
        if (normalized.isBlank()) return
        baseUrl = if (normalized.endsWith('/')) normalized else normalized + "/"
        api = ChatApi(baseUrl)
    }

    private fun persistCurrent() {
        val snapshot = state.messages.filterNot { it.role == "assistant" && it.content.isBlank() }
        if (snapshot.none { it.role == "user" }) return

        val now = System.currentTimeMillis()
        val id = currentConversationId ?: UUID.randomUUID().toString().also { currentConversationId = it }
        val title = snapshot.firstOrNull { it.role == "user" }?.content
            ?.replace("\n", " ")?.trim()?.take(52)?.ifBlank { "New conversation" }
            ?: "New conversation"
        val model = activeModel
        val messageRows = snapshot.mapIndexed { index, message ->
            MessageEntity(conversationId = id, role = message.role, content = message.content, position = index)
        }

        viewModelScope.launch(Dispatchers.IO) {
            database.withTransaction {
                val existing = dao.getConversation(id)
                dao.upsertConversation(ConversationEntity(
                    id = id,
                    title = title,
                    model = model,
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now
                ))
                dao.deleteMessages(id)
                if (messageRows.isNotEmpty()) dao.insertMessages(messageRows)
            }
            refreshConversations()
        }
    }

    fun send(text: String, model: String) {
        val prompt = text.trim()
        if (prompt.isEmpty() || state.isSending) return
        activeModel = model
        val history = state.messages + ChatMessage("user", prompt)
        state = state.copy(messages = history + ChatMessage("assistant", ""), isSending = true, error = null)
        persistCurrent()
        val apiHistory = history.map { ApiMessage(it.role, it.content) }

        api.stream(
            model = model,
            messages = apiHistory,
            onDelta = { chunk ->
                val current = state.messages.toMutableList()
                val last = current.lastOrNull()
                if (last?.role == "assistant") {
                    current[current.lastIndex] = last.copy(content = last.content + chunk)
                    state = state.copy(messages = current)
                }
            },
            onError = { message ->
                val current = state.messages.toMutableList()
                if (current.lastOrNull()?.let { it.role == "assistant" && it.content.isBlank() } == true) current.removeAt(current.lastIndex)
                state = state.copy(messages = current, isSending = false, error = message)
                persistCurrent()
            },
            onComplete = {
                val current = state.messages.toMutableList()
                if (current.lastOrNull()?.let { it.role == "assistant" && it.content.isBlank() } == true) current.removeAt(current.lastIndex)
                state = state.copy(messages = current, isSending = false)
                persistCurrent()
            }
        )
    }

    fun openConversation(id: String) {
        val record = conversations.firstOrNull { it.id == id } ?: return
        currentConversationId = record.id
        activeModel = record.model
        state = ChatUiState(messages = record.messages)
    }

    fun newChat() {
        persistCurrent()
        currentConversationId = null
        activeModel = "W Synax"
        state = ChatUiState()
    }

    fun deleteConversation(id: String) {
        if (currentConversationId == id) {
            currentConversationId = null
            activeModel = "W Synax"
            state = ChatUiState()
        }
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteConversationById(id)
            refreshConversations()
        }
    }

    fun dismissError() { state = state.copy(error = null) }
}
