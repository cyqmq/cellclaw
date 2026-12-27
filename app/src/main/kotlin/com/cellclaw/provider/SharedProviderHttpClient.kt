package com.cellclaw.provider

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 所有 Provider 实例共享的 OkHttpClient：
 * 连接池与线程池只保留一份，避免子代理每轮新建 Provider 时重复创建 OkHttpClient 造成线程/套接字泄漏。
 * 超时与原各 Provider 一致：连接 30s、读取 120s、写入 30s。
 */
internal object SharedProviderHttpClient {
    val instance: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
