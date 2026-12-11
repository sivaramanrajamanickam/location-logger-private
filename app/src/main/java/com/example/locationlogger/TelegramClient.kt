package com.example.locationlogger

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Thin wrapper over the public Telegram Bot HTTPS API. No third-party server is involved --
 * every call goes straight from this phone to api.telegram.org using the token you created
 * yourself via BotFather, and every incoming command is checked against the one chat id you
 * linked on first run.
 */
class TelegramClient(private val token: String) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS) // long-poll needs a generous read timeout
        .build()

    private val base = "https://api.telegram.org/bot$token"

    data class IncomingMessage(val updateId: Long, val chatId: Long, val text: String)

    /** Long-polls for new messages. Returns an empty list on timeout/no updates. */
    fun getUpdates(offset: Long, timeoutSeconds: Int = 25): List<IncomingMessage> {
        val url = "$base/getUpdates?timeout=$timeoutSeconds&offset=$offset"
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val body = response.body?.string() ?: return emptyList()
            val json = JSONObject(body)
            if (!json.optBoolean("ok", false)) return emptyList()
            val results = json.optJSONArray("result") ?: JSONArray()
            val out = mutableListOf<IncomingMessage>()
            for (i in 0 until results.length()) {
                val update = results.getJSONObject(i)
                val updateId = update.getLong("update_id")
                val message = update.optJSONObject("message") ?: continue
                val chat = message.optJSONObject("chat") ?: continue
                val chatId = chat.getLong("id")
                val text = message.optString("text", "")
                out.add(IncomingMessage(updateId, chatId, text))
            }
            return out
        }
    }

    fun sendMessage(chatId: Long, text: String) {
        val url = "$base/sendMessage"
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", chatId.toString())
            .addFormDataPart("text", text)
            .build()
        val request = Request.Builder().url(url).post(form).build()
        client.newCall(request).execute().close()
    }

    fun sendLocation(chatId: Long, latitude: Double, longitude: Double) {
        val url = "$base/sendLocation"
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", chatId.toString())
            .addFormDataPart("latitude", latitude.toString())
            .addFormDataPart("longitude", longitude.toString())
            .build()
        val request = Request.Builder().url(url).post(form).build()
        client.newCall(request).execute().close()
    }

    fun sendDocument(chatId: Long, filename: String, contents: String) {
        val url = "$base/sendDocument"
        val body = contents.toRequestBody("text/csv".toMediaType())
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", chatId.toString())
            .addFormDataPart("document", filename, body)
            .build()
        val request = Request.Builder().url(url).post(form).build()
        client.newCall(request).execute().close()
    }

    suspend fun sendMessageAsync(chatId: Long, text: String) = withContext(Dispatchers.IO) {
        sendMessage(chatId, text)
    }

    suspend fun sendLocationAsync(chatId: Long, lat: Double, lon: Double) = withContext(Dispatchers.IO) {
        sendLocation(chatId, lat, lon)
    }
}
