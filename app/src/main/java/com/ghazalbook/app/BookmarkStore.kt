package com.ghazalbook.app

import android.content.Context

class BookmarkStore(context: Context) {
    private val prefs = context.getSharedPreferences("ghazal_book_prefs", Context.MODE_PRIVATE)

    fun getBookmarks(): Set<String> =
        prefs.getStringSet("bookmarks", emptySet())?.toSet() ?: emptySet()

    fun toggleBookmark(itemId: String): Set<String> {
        val current = getBookmarks().toMutableSet()
        if (!current.add(itemId)) {
            current.remove(itemId)
        }
        prefs.edit().putStringSet("bookmarks", current).apply()
        return current
    }

    fun isDarkMode(): Boolean = prefs.getBoolean("dark_mode", false)

    fun setDarkMode(enabled: Boolean) {
        prefs.edit().putBoolean("dark_mode", enabled).apply()
    }

    fun isKeepAwake(): Boolean = prefs.getBoolean("keep_awake", true)

    fun setKeepAwake(enabled: Boolean) {
        prefs.edit().putBoolean("keep_awake", enabled).apply()
    }
}
