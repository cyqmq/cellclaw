package com.cellclaw.ui.viewmodel

import org.junit.Assert.assertTrue
import org.junit.Test

/** 回归守卫：所有通过 hiltViewModel() 注入的 ViewModel 必须带 @HiltViewModel，否则进屏即崩。 */
class HiltViewModelAnnotationTest {

    @Test
    fun `every screen view model is annotated with HiltViewModel`() {
        val viewModels = listOf(
            AboutViewModel::class.java,
            ApprovalViewModel::class.java,
            ChatViewModel::class.java,
            DataSettingsViewModel::class.java,
            HistoryViewModel::class.java,
            ModelViewModel::class.java,
            SettingsViewModel::class.java,
            SetupViewModel::class.java,
            SkillsViewModel::class.java
        )
        for (clazz in viewModels) {
            // Hilt 只为带 @HiltViewModel 的类生成 <VM>_HiltModules（运行时类，位于同包）
            val generated = runCatching {
                Class.forName("${clazz.name}_HiltModules")
            }.getOrNull()
            assertTrue("${clazz.simpleName} 缺少 @HiltViewModel（未生成 Hilt 模块）", generated != null)
        }
    }
}
