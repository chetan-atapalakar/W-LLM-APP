package ai.wimble.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import ai.wimble.app.data.ApiMessage
import ai.wimble.app.data.ChatApi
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

class ConversationStore(application: Application) {
    private val preferences = application.getSharedPreferences("wimble_library", Application.MODE_PRIVATE)

    fun all(): List<SavedConversation> {
        val raw = preferences.getString("conversations", null) ?: return emptyList()
        return runCatching {
            val array = org.json.JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val messagesArray = item.optJSONArray("messages") ?: org.json.JSONArray()
                    val messages = buildList {
                        for (messageIndex in 0 until messagesArray.length()) {
                            val message = messagesArray.optJSONObject(messageIndex) ?: continue
                            add(ChatMessage(message.optString("role"), message.optString("content")))
                        }
                    }
                    add(SavedConversation(
                        id = item.optString("id"),
                        title = item.optString("title", "New conversation"),
                        model = item.optString("model", "W Synax"),
                        createdAt = item.optLong("createdAt"),
                        updatedAt = item.optLong("updatedAt"),
                        messages = messages
                    ))
                }
            }.filter { it.id.isNotBlank() }.sortedByDescending { it.updatedAt }
        }.getOrDefault(emptyList())
    }

    fun find(id: String): SavedConversation? = all().firstOrNull { it.id == id }

    fun save(conversation: SavedConversation) {
        val records = (all().filterNot { it.id == conversation.id } + conversation)
            .sortedByDescending { it.updatedAt }
            .take(100)
        val array = org.json.JSONArray()
        records.forEach { record ->
            val messages = org.json.JSONArray()
            record.messages.forEach { message ->
                messages.put(org.json.JSONObject().put("role", message.role).put("content", message.content))
            }
            array.put(org.json.JSONObject()
                .put("id", record.id)
                .put("title", record.title)
                .put("model", record.model)
                .put("createdAt", record.createdAt)
                .put("updatedAt", record.updatedAt)
                .put("messages", messages))
        }
        preferences.edit().putString("conversations", array.toString()).apply()
    }

    fun delete(id: String) {
        val array = org.json.JSONArray()
        all().filterNot { it.id == id }.forEach { record ->
            val messages = org.json.JSONArray()
            record.messages.forEach { message ->
                messages.put(org.json.JSONObject().put("role", message.role).put("content", message.content))
            }
            array.put(org.json.JSONObject()
                .put("id", record.id)
                .put("title", record.title)
                .put("model", record.model)
                .put("createdAt", record.createdAt)
                .put("updatedAt", record.updatedAt)
                .put("messages", messages))
        }
        preferences.edit().putString("conversations", array.toString()).apply()
    }
}

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private val store = ConversationStore(application)

    var state by mutableStateOf(ChatUiState())
        private set
    var conversations by mutableStateOf(store.all())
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
        if (state.messages.none { it.role == "user" }) return
        val now = System.currentTimeMillis()
        val id = currentConversationId ?: UUID.randomUUID().toString().also { currentConversationId = it }
        val firstPrompt = state.messages.firstOrNull { it.role == "user" }?.content.orEmpty()
        val title = firstPrompt.replace("\n", " ").trim().take(52).ifBlank { "New conversation" }
        val previous = store.find(id)
        store.save(SavedConversation(
            id = id,
            title = title,
            model = activeModel,
            createdAt = previous?.createdAt ?: now,
            updatedAt = now,
            messages = state.messages.filterNot { it.role == "assistant" && it.content.isBlank() }
        ))
        conversations = store.all()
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
        val record = store.find(id) ?: return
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
        store.delete(id)
        conversations = store.all()
        if (currentConversationId == id) newChat()
    }

    fun dismissError() { state = state.copy(error = null) }
}
