package com.adfree.music.data

import android.content.Context

enum class SourceMode(val label: String) {
    AUTO("Auto (direct, then Piped)"),
    DIRECT_ONLY("YouTube Music direct only"),
    PIPED_ONLY("Piped only"),
}

class Settings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var sourceMode: SourceMode
        get() = runCatching { SourceMode.valueOf(prefs.getString("source", null)!!) }
            .getOrDefault(SourceMode.AUTO)
        set(v) = prefs.edit().putString("source", v.name).apply()

    var sponsorBlock: Boolean
        get() = prefs.getBoolean("sponsorblock", true)
        set(v) = prefs.edit().putBoolean("sponsorblock", v).apply()
}
