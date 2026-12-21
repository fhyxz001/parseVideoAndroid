package com.videoparser.app

import android.content.Context

/** 用户设置持久化：解析服务器地址与下载清晰度偏好 */
object SettingsStore {

    private const val PREFS_NAME = "video_parser_settings"
    private const val KEY_SERVER = "server_base_url"
    private const val KEY_DOWNLOAD_QUALITY = "download_quality_preference"

    fun getServer(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_SERVER, "") ?: ""
    }

    fun setServer(context: Context, value: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SERVER, value.trim().trimEnd('/'))
            .apply()
    }

    /** 默认画质优先；存储值损坏或不存在时同样回退到默认值。 */
    fun getDownloadQuality(context: Context): DownloadQualityPreference {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stored = prefs.getString(KEY_DOWNLOAD_QUALITY, null)
        return DownloadQualityPreference.entries.firstOrNull { it.name == stored }
            ?: DownloadQualityPreference.QUALITY_FIRST
    }

    fun setDownloadQuality(context: Context, value: DownloadQualityPreference) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DOWNLOAD_QUALITY, value.name)
            .apply()
    }
}
