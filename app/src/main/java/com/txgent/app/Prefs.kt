package com.txgent.app

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray

/**
 * Local, private storage. Uses Android Keystore-backed EncryptedSharedPreferences
 * when available, with a private SharedPreferences fallback.
 */
object Prefs {
    private const val NAME = "txgent_secure_prefs"
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val ctx = context.applicationContext
        prefs = try {
            val masterKey = MasterKey.Builder(ctx)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                ctx,
                NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            ctx.getSharedPreferences("${NAME}_fallback", Context.MODE_PRIVATE)
        }
    }

    private fun p(): SharedPreferences =
        prefs ?: throw IllegalStateException("Prefs.init() has not been called")

    fun putString(key: String, value: String) = p().edit().putString(key, value).apply()

    fun getString(key: String, def: String = ""): String =
        p().getString(key, def) ?: def

    fun putInt(key: String, value: Int) = p().edit().putInt(key, value).apply()

    fun getInt(key: String, def: Int = 0): Int = p().getInt(key, def)

    fun putBool(key: String, value: Boolean) = p().edit().putBoolean(key, value).apply()

    fun getBool(key: String, def: Boolean = false): Boolean = p().getBoolean(key, def)

    fun getJsonArray(key: String): JSONArray = try {
        JSONArray(getString(key, "[]"))
    } catch (e: Exception) {
        JSONArray()
    }

    fun putJsonArray(key: String, arr: JSONArray) = putString(key, arr.toString())
}
