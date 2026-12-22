package com.cellclaw.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 监听系统 DownloadManager 下载完成广播。
 * 只处理我们入队且仍在配置里的任务，避免被伪造广播干扰。
 */
class UpdateDownloadReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface UpdateEntryPoint {
        fun updateManager(): UpdateManager
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
        if (id <= 0L) return
        val pendingResult = goAsync()
        val manager = EntryPointAccessors
            .fromApplication(context.applicationContext, UpdateEntryPoint::class.java)
            .updateManager()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                manager.handleDownloadComplete(id)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
