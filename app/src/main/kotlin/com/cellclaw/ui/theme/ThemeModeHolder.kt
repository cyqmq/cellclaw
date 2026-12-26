package com.cellclaw.ui.theme

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 主题模式（system / light / dark）与内置主题色（mist / blush / sage / iris）的全局可观察状态。
 * 设置页切换后立即生效，不依赖重建 Activity；主题色保存在独立的 SharedPreferences 中。
 */
object ThemeModeHolder {
    private val _mode = MutableStateFlow("system")
    val mode: StateFlow<String> = _mode.asStateFlow()

    private val _accent = MutableStateFlow(ClawAccent.Mist.id)
    val accent: StateFlow<String> = _accent.asStateFlow()

    private var prefs: SharedPreferences? = null

    /** 在 Activity 创建时调用一次，恢复上次选择的主题色。 */
    fun init(context: Context) {
        val p = context.applicationContext
            .getSharedPreferences("cellclaw_appearance", Context.MODE_PRIVATE)
        prefs = p
        _accent.value = ClawAccent.fromId(p.getString("accent", ClawAccent.Mist.id)).id
    }

    fun update(mode: String) {
        _mode.value = mode
    }

    fun setAccent(id: String) {
        val accent = ClawAccent.fromId(id)
        _accent.value = accent.id
        prefs?.edit()?.putString("accent", accent.id)?.apply()
    }
}
