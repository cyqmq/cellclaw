package com.cellclaw.ui.viewmodel

import androidx.lifecycle.ViewModel
import com.cellclaw.BuildConfig
import com.cellclaw.update.UpdateManager
import com.cellclaw.update.UpdateState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class AboutViewModel @Inject constructor(
    private val updateManager: UpdateManager
) : ViewModel() {

    val updateState: StateFlow<UpdateState> = updateManager.state

    val currentVersion: String get() = BuildConfig.VERSION_NAME

    fun checkForUpdates() = updateManager.manualCheck()

    fun installUpdate() = updateManager.installReady()
}
