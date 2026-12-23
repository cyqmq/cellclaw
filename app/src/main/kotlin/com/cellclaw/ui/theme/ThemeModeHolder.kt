package com.cellclaw.ui.theme

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 主题模式（system / light / dark）的全局可观察状态。
 * 设置页切换后立即生效，不依赖重建 Activity。
 */
object ThemeModeHolder {
    private val _mode = MutableStateFlow("system")
    val mode: StateFlow<String> = _mode.asStateFlow()

    fun update(mode: String) {
        _mode.value = mode
    }
}
