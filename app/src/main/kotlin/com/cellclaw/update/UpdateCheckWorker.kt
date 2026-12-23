package com.cellclaw.update

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * 后台周期检查更新：只检查并提示（由 UpdateManager 弹出「更新 / 忽略」对话框），
 * 不自动下载、不自动安装。
 */
@HiltWorker
class UpdateCheckWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val updateManager: UpdateManager
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        updateManager.checkInBackground()
        return Result.success()
    }
}
