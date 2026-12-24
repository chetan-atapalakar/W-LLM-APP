package ai.wimble.app.data

import android.os.Handler
import android.os.Looper
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ApiMessage(val role: String, val content: String)

class ChatApi(baseUrl: String) {
    private val baseUrl = baseUrl.trim().let { if (it.endsWith('/')) it else "$it/" }
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
    private val main = Handler(Looper.getMainLooper())

    fun fetchModels(onResult: (Map<String, Boolean>) -> Unit, onError: (String) -> Unit) {
        val request = Request.Builder().url(baseUrl + "v1/models").get().build()
        Thread {
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        main.post { onError("Model registry returned HTTP " + response.code + ".") }
                        return@use
                    }
                    val body = response.body?.string().orEmpty()
                    val data = JSONObject(body).optJSONArray("data") ?: JSONArray()
                    val availability = mutableMapOf<String, Boolean>()
                    for (index in 0 until data.length()) {
                        val item = data.optJSONObject(index) ?: continue
                        val label = item.optString("label")
                        if (label.isNotBlank()) availability[label] = item.optBoolean("available")
                    }
                    main.post { onResult(availability) }
                }
            } catch (exception: Exception) {
                main.post { onError(exception.message ?: "Could not reach the Wimble gateway.") }
            }
        }.start()
    }

    fun stream(model: String, messages: List<ApiMessage>, onDelta: (String) -> Unit, onError: (String) -> Unit, onComplete: () -> Unit) {
        val messageArray = JSONArray()
        messages.forEach { messageArray.put(JSONObject().put("role", message.role).put("content", message.content)) }
        val payload = JSONObject().put("model", model).put("messages", messageArray).toString()
        val request = Request.Builder()
            .url(baseUrl + "v1/chat/completions")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        Thread {
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val body = response.body?.string().orEmpty()
                        val detail = runCatching { JSONObject(body).optString("detail") }.getOrNull().orEmpty()
                        val message = detail.ifBlank { "Wimble gateway returned HTTP " + response.code + "." }
                        main.post { onError(message) }
                        return@use
                    }
                    val source = response.body?.source()
                    if (source == null) {
                        main.post { onError("The gateway returned an empty response.") }
                        return@use
                    }
                    var completed = false
                    while (!source.exhausted()) {
                        val line = source.readUtf8Line() ?: continue
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data == "[DONE]") {
                            completed = true
                            main.post { onComplete() }
                            break
                        }
                        val event = runCatching { JSONObject(data) }.getOrNull() ?: continue
                        when (event.optString("type")) {
                            "delta" -> event.optString("text").takeIf { it.isNotEmpty() }?.let { chunk -> main.post { onDelta(chunk) } }
                            "error" -> {
                                val message = event.optString("message", "The model provider returned an error.")
                                main.post { onError(message) }
                                completed = true
                                break
                            }
                        }
                    }
                    if (!completed) main.post { onComplete() }
                }
            } catch (exception: Exception) {
                main.post { onError(exception.message ?: "Network connection failed.") }
            }
        }.start()
    }
}
