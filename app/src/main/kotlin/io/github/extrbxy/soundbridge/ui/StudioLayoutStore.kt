package io.github.extrbxy.soundbridge.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal class StudioLayoutStore(context: Context) {
    private val prefs = context.getSharedPreferences("studio_layout", Context.MODE_PRIVATE)
    var layout by mutableStateOf(StudioLayout.decode(prefs.getString(KEY, null)))
        private set

    fun save(value: StudioLayout) {
        if (value == layout) return
        prefs.edit().putString(KEY, value.encode()).apply()
        layout = value
    }

    private companion object {
        const val KEY = "home_tiles"
    }
}
