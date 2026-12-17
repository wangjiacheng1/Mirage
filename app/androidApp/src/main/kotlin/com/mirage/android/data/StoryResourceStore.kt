package com.mirage.android.data

import android.content.Context
import com.mirage.engine.prompt.StoryResourceLibrary

/** 保存公共资源和卡片引用，不把正文复制到卡库 JSON。 */
class StoryResourceStore(context: Context) {
    private val preferences = context.getSharedPreferences("mirage_story_resources", Context.MODE_PRIVATE)

    fun read(): StoryResourceLibrary = StoryResourceLibrary.decode(preferences.getString("library", null))

    fun write(library: StoryResourceLibrary) {
        preferences.edit().putString("library", library.encode()).apply()
    }
}
