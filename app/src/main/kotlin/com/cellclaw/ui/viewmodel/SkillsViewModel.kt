package com.cellclaw.ui.viewmodel

import androidx.lifecycle.ViewModel
import com.cellclaw.agent.PermissionProfile
import com.cellclaw.config.AppConfig
import com.cellclaw.skills.Skill
import com.cellclaw.skills.SkillRegistry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class SkillsViewModel @Inject constructor(
    private val skillRegistry: SkillRegistry,
    private val appConfig: AppConfig
) : ViewModel() {

    val skills: StateFlow<List<Skill>> = skillRegistry.skills

    val permissionProfile: PermissionProfile
        get() = runCatching {
            PermissionProfile.valueOf(appConfig.permissionProfile)
        }.getOrDefault(PermissionProfile.FULL_AUTO)

    fun saveSkill(skill: Skill) {
        skillRegistry.saveSkill(skill)
    }

    fun setEnabled(id: String, enabled: Boolean) {
        skillRegistry.setEnabled(id, enabled)
    }

    fun duplicateSkill(id: String) {
        skillRegistry.duplicateSkill(id)
    }

    fun removeSkill(id: String) {
        skillRegistry.removeSkill(id)
    }

    fun restoreDefault(id: String) {
        skillRegistry.restoreBuiltin(id)
    }
}
