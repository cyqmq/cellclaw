package com.cellclaw.update

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * 后台周期检查更新：发现新版本后交给 UpdateManager 用 DownloadManager 后台下载，
 * 应用在后台时下载完成会发「点击安装」通知。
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
