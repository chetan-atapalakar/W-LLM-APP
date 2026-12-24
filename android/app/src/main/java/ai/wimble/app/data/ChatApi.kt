package ai.wimble.app.data

import android.os.Handler
import android.os.Looper
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ApiMessage(val role: String, val content: String)

class ChatApi(baseUrl: String, gatewayToken: String = "") {
    private val baseUrl = normalizeBaseUrl(baseUrl)
    private val gatewayToken = gatewayToken.trim()
    private val client = sharedClient
    private val mainHandler = Handler(Looper.getMainLooper())

    fun fetchModels(
        onResult: (Map<String, Boolean>) -> Unit,
        onError: (String) -> Unit
    ): Call {
        val request = authorizedRequest(
            Request.Builder().url(baseUrl.newBuilder().addPathSegments("v1/models").build())
        ).get().build()

        val call = client.newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, exception: IOException) {
                if (!call.isCanceled()) {
                    postError(onError, exception.message ?: "Could not reach the Wimble gateway.")
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    if (!response.isSuccessful) {
                        postError(onError, gatewayError(response))
                        return
                    }

                    try {
                        val body = response.body?.string()
                            ?: throw IOException("The model registry returned an empty response.")
                        val items = JSONObject(body).optJSONArray("data") ?: JSONArray()
                        val availability = buildMap {
                            for (index in 0 until items.length()) {
                                val item = items.optJSONObject(index) ?: continue
                                val label = item.optString("label").trim()
                                if (label.isNotEmpty()) put(label, item.optBoolean("available", false))
                            }
                        }
                        mainHandler.post { onResult(availability) }
                    } catch (exception: Exception) {
                        postError(onError, exception.message ?: "The model registry response was invalid.")
                    }
                }
            }
        })
        return call
    }

    fun stream(
        model: String,
        messages: List<ApiMessage>,
        onDelta: (String) -> Unit,
        onError: (String) -> Unit,
        onComplete: () -> Unit
    ): Call {
        require(messages.isNotEmpty()) { "At least one chat message is required." }

        val messageArray = JSONArray()
        messages.forEach { item ->
            messageArray.put(
                JSONObject()
                    .put("role", item.role)
                    .put("content", item.content)
            )
        }

        val payload = JSONObject()
            .put("model", model)
            .put("messages", messageArray)
            .put("stream", true)
            .toString()

        val request = authorizedRequest(
            Request.Builder()
                .url(baseUrl.newBuilder().addPathSegments("v1/chat/completions").build())
                .header("Accept", "text/event-stream")
        )
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val call = client.newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, exception: IOException) {
                if (!call.isCanceled()) {
                    postError(onError, exception.message ?: "Network connection failed.")
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    if (!response.isSuccessful) {
                        postError(onError, gatewayError(response))
                        return
                    }

                    val source = response.body?.source()
                    if (source == null) {
                        postError(onError, "The gateway returned an empty response.")
                        return
                    }

                    try {
                        var failed = false
                        var completionMarkerReceived = false
                        while (!call.isCanceled() && !source.exhausted()) {
                            val line = source.readUtf8Line() ?: continue
                            if (line.isBlank() || line.startsWith(":") || !line.startsWith("data:")) continue

                            val data = line.removePrefix("data:").trim()
                            if (data == "[DONE]") {
                                completionMarkerReceived = true
                                break
                            }

                            val event = runCatching { JSONObject(data) }.getOrNull() ?: continue
                            when (event.optString("type")) {
                                "delta" -> {
                                    val chunk = event.optString("text")
                                    if (chunk.isNotEmpty()) mainHandler.post { onDelta(chunk) }
                                }
                                "error" -> {
                                    failed = true
                                    postError(
                                        onError,
                                        event.optString("message", "The model provider returned an error.")
                                    )
                                    break
                                }
                            }
                        }

                        if (!failed && !call.isCanceled()) {
                            if (completionMarkerReceived) {
                                mainHandler.post { onComplete() }
                            } else {
                                postError(onError, "The response stream ended before completion.")
                            }
                        }
                    } catch (exception: Exception) {
                        if (!call.isCanceled()) {
                            postError(onError, exception.message ?: "The response stream was interrupted.")
                        }
                    }
                }
            }
        })
        return call
    }

    private fun authorizedRequest(builder: Request.Builder): Request.Builder {
        if (gatewayToken.isNotEmpty()) builder.header("Authorization", "Bearer $gatewayToken")
        return builder
    }

    private fun gatewayError(response: Response): String {
        val body = response.body?.string().orEmpty()
        val detail = runCatching { JSONObject(body).optString("detail") }.getOrNull().orEmpty()
        return detail.ifBlank { "Wimble gateway returned HTTP ${response.code}." }
    }

    private fun postError(callback: (String) -> Unit, message: String) {
        mainHandler.post { callback(message) }
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        val sharedClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .callTimeout(3, TimeUnit.MINUTES)
            .retryOnConnectionFailure(true)
            .build()

        fun normalizeBaseUrl(value: String): HttpUrl {
            val raw = value.trim()
            val withSlash = if (raw.endsWith("/")) raw else "$raw/"
            val url = withSlash.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Enter a valid backend URL.")
            require(url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null) {
                "Do not include credentials, query parameters or fragments in the backend URL."
            }
            require(
                url.scheme == "https" || isLocalDevelopmentHost(url.host)
            ) {
                "Use HTTPS for a remote backend. HTTP is allowed only for local development."
            }
            return url
        }

        fun isLocalDevelopmentHost(host: String): Boolean {
            if (host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2") return true
            if (host == "::1") return true
            val octets = host.split(".").mapNotNull { it.toIntOrNull() }
            if (octets.size == 4 && octets.all { it in 0..255 }) {
                if (octets[0] == 10 || (octets[0] == 192 && octets[1] == 168) ||
                    (octets[0] == 172 && octets[1] in 16..31) || octets[0] == 127
                ) return true
            }
            return false
        }
    }
}
