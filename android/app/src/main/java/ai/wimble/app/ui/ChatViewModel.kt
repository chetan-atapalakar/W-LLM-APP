package ai.wimble.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import ai.wimble.app.data.ApiMessage
import ai.wimble.app.data.ChatApi

data class ChatMessage(val role: String, val content: String)
data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val isSending: Boolean = false,
    val error: String? = null
)

class ChatViewModel : ViewModel() {
    var state by mutableStateOf(ChatUiState())
        private set
    var baseUrl by mutableStateOf("http://10.0.2.2:8000/")
        private set

    private var api = ChatApi(baseUrl)
    var modelAvailability by mutableStateOf<Map<String, Boolean>>(emptyMap())
        private set
    var modelStatusMessage by mutableStateOf<String?>(null)
        private set

    fun refreshModels() {
        api.fetchModels(
            onResult = { availability -> modelAvailability = availability; modelStatusMessage = null },
            onError = { message -> modelStatusMessage = message }
        )
    }

    fun setBaseUrl(value: String) {
        val normalized = value.trim()
        if (normalized.isBlank()) return
        baseUrl = if (normalized.endsWith('/')) normalized else "$normalized/"
        api = ChatApi(baseUrl)
    }

    fun send(text: String, model: String) {
        val prompt = text.trim()
        if (prompt.isEmpty() || state.isSending) return
        val history = state.messages + ChatMessage("user", prompt)
        state = state.copy(messages = history + ChatMessage("assistant", ""), isSending = true, error = null)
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
            },
            onComplete = {
                val current = state.messages.toMutableList()
                if (current.lastOrNull()?.let { it.role == "assistant" && it.content.isBlank() } == true) current.removeAt(current.lastIndex)
                state = state.copy(messages = current, isSending = false)
            }
        )
    }

    fun newChat() { state = ChatUiState() }
    fun dismissError() { state = state.copy(error = null) }
}
