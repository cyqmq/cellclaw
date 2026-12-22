package com.cellclaw.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cellclaw.BuildConfig
import com.cellclaw.update.UpdateChecker
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AboutViewModel @Inject constructor(
    private val updateChecker: UpdateChecker
) : ViewModel() {

    sealed interface CheckState {
        data object Checking : CheckState
        data object UpToDate : CheckState
        data class UpdateAvailable(val info: UpdateChecker.UpdateInfo) : CheckState
        data class Failed(val message: String) : CheckState
    }

    private val _checkState = MutableStateFlow<CheckState?>(null)
    val checkState: StateFlow<CheckState?> = _checkState.asStateFlow()

    val currentVersion: String get() = BuildConfig.VERSION_NAME

    fun checkForUpdates() {
        if (_checkState.value is CheckState.Checking) return
        _checkState.value = CheckState.Checking
        viewModelScope.launch {
            val info = updateChecker.check()
            _checkState.value = when {
                info == null -> CheckState.Failed("检查失败，请检查网络后重试")
                updateChecker.isNewer(info.version) -> CheckState.UpdateAvailable(info)
                else -> CheckState.UpToDate
            }
        }
    }

    fun dismissResult() {
        _checkState.value = null
    }
}
