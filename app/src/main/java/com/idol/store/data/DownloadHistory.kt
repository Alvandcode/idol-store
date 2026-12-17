package com.idol.store.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * تاریخچه محلی دانلودهای موفق.
 * فقط metadata و مسیر فایل ذخیره می‌شود؛ هیچ اطلاعاتی به سرور ارسال نمی‌شود.
 */
data class DownloadRecord(
    val key: String,
    val filePath: String,
    val fileName: String,
    val completedAt: Long,
    val sizeBytes: Long,
) {
    val appId: String get() = key.substringBefore('|')
    val tag: String get() = key.substringAfter('|', "")
    val file: File get() = File(filePath)
}

object DownloadHistory {
    private const val PREFS = "idol_download_history"
    private const val KEY_RECORDS = "records"
    private const val MAX_RECORDS = 40
    private val lock = Any()

    fun load(context: Context): List<DownloadRecord> = synchronized(lock) {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_RECORDS, "[]") ?: "[]"
        runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val record = DownloadRecord(
                        key = item.optString("key"),
                        filePath = item.optString("filePath"),
                        fileName = item.optString("fileName"),
                        completedAt = item.optLong("completedAt"),
                        sizeBytes = item.optLong("sizeBytes"),
                    )
                    if (record.key.isNotBlank() && record.filePath.isNotBlank()) add(record)
                }
            }.sortedByDescending { it.completedAt }
        }.getOrDefault(emptyList())
    }

    fun record(context: Context, key: String, file: File) = synchronized(lock) {
        if (!file.isFile || key.isBlank()) return@synchronized
        val records = load(context).filterNot { it.key == key }.toMutableList()
        records.add(
            0,
            DownloadRecord(
                key = key,
                filePath = file.absolutePath,
                fileName = file.name,
                completedAt = System.currentTimeMillis(),
                sizeBytes = file.length(),
            ),
        )
        val array = JSONArray()
        records.take(MAX_RECORDS).forEach { record ->
            array.put(
                JSONObject()
                    .put("key", record.key)
                    .put("filePath", record.filePath)
                    .put("fileName", record.fileName)
                    .put("completedAt", record.completedAt)
                    .put("sizeBytes", record.sizeBytes),
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECORDS, array.toString())
            .apply()
    }

    fun remove(context: Context, key: String) = synchronized(lock) {
        val array = JSONArray()
        load(context).filterNot { it.key == key }.forEach { record ->
            array.put(
                JSONObject()
                    .put("key", record.key)
                    .put("filePath", record.filePath)
                    .put("fileName", record.fileName)
                    .put("completedAt", record.completedAt)
                    .put("sizeBytes", record.sizeBytes),
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECORDS, array.toString())
            .apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_RECORDS)
            .apply()
    }
}
