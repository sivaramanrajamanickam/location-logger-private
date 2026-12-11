package com.example.locationlogger

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlin.random.Random

/**
 * Stores the bot token and the set of authorized Telegram chat ids (you, and anyone
 * else you choose to share updates with, e.g. a parent).
 *
 * New recipients can only be added by sending the bot the current link code, which is
 * shown in this app's UI. That code is random and can be regenerated at any time, so a
 * leaked bot token alone never lets a stranger add themselves as a recipient.
 */
class Prefs(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "location_logger_secure_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var botToken: String?
        get() = prefs.getString("bot_token", null)
        set(value) = prefs.edit().putString("bot_token", value).apply()

    /** Comma-separated chat ids that are allowed to receive updates and issue commands. */
    var authorizedChatIds: Set<Long>
        get() = prefs.getString("chat_ids", "")
            .orEmpty()
            .split(",")
            .mapNotNull { it.trim().toLongOrNull() }
            .toSet()
        set(value) = prefs.edit().putString("chat_ids", value.joinToString(",")).apply()

    fun addAuthorizedChatId(chatId: Long) {
        authorizedChatIds = authorizedChatIds + chatId
    }

    fun removeAuthorizedChatId(chatId: Long) {
        authorizedChatIds = authorizedChatIds - chatId
    }

    var linkCode: String
        get() {
            val existing = prefs.getString("link_code", null)
            if (existing != null) return existing
            val generated = generateCode()
            linkCode = generated
            return generated
        }
        set(value) = prefs.edit().putString("link_code", value).apply()

    fun regenerateLinkCode(): String {
        val generated = generateCode()
        linkCode = generated
        return generated
    }

    private fun generateCode(): String = (100000 + Random.nextInt(900000)).toString()

    var lastUpdateId: Long
        get() = prefs.getLong("last_update_id", 0L)
        set(value) = prefs.edit().putLong("last_update_id", value).apply()

    var trackingEnabled: Boolean
        get() = prefs.getBoolean("tracking_enabled", false)
        set(value) = prefs.edit().putBoolean("tracking_enabled", value).apply()

    var intervalMinutes: Long
        get() = prefs.getLong("interval_minutes", 15L)
        set(value) = prefs.edit().putLong("interval_minutes", value).apply()

    fun clearAllLinks() {
        prefs.edit().remove("chat_ids").remove("last_update_id").apply()
    }
}
