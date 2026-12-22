package com.cellclaw.update

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cellclaw.config.AppConfig
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * 后台定期检查更新。有通知权限时发通知；没有权限时暂存，下次打开应用用对话框提示。
 */
@HiltWorker
class UpdateCheckWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val updateChecker: UpdateChecker,
    private val appConfig: AppConfig
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!appConfig.autoCheckUpdates) return Result.success()
        val info = updateChecker.check() ?: return Result.success()
        if (!updateChecker.isNewer(info.version)) return Result.success()
        val notified = updateChecker.notifyUpdate(info)
        if (!notified) {
            appConfig.pendingUpdateVersion = info.version
            appConfig.pendingUpdateUrl = info.apkUrl ?: info.releaseUrl
        }
        return Result.success()
    }
}
