package com.cellclaw.di

import android.content.Context
import androidx.room.Room
import com.cellclaw.memory.KnowledgeDao
import com.cellclaw.memory.MEMORY_MIGRATIONS
import com.cellclaw.memory.MemoryDb
import com.cellclaw.memory.MemoryFactDao
import com.cellclaw.memory.MessageDao
import com.cellclaw.notifications.FeedbackLearning
import com.cellclaw.notifications.FeedbackPersistence
import com.cellclaw.notifications.InterruptDecisionLog
import com.cellclaw.notifications.NotificationStore
import com.cellclaw.notifications.SharedPrefsFeedbackPersistence
import com.cellclaw.agent.RateLimitStore
import com.cellclaw.agent.SharedPrefsRateLimitStore
import com.cellclaw.agent.subagent.AndroidSubAgentResultNotifier
import com.cellclaw.agent.subagent.ProviderSubAgentLlm
import com.cellclaw.agent.subagent.SubAgentLlm
import com.cellclaw.agent.subagent.SubAgentResultNotifier
import com.cellclaw.security.FieldCipher
import com.cellclaw.security.KeystoreFieldCipher
import com.cellclaw.provider.AnthropicProvider
import com.cellclaw.provider.GeminiProvider
import com.cellclaw.provider.OpenAIProvider
import com.cellclaw.provider.OpenRouterProvider
import com.cellclaw.tools.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideMemoryDb(@ApplicationContext context: Context): MemoryDb {
        return Room.databaseBuilder(
            context,
            MemoryDb::class.java,
            "cellclaw_memory"
        )
            // 只做事务式结构迁移，绝不在版本升级时清空历史会话与记忆
            .addMigrations(*MEMORY_MIGRATIONS)
            .build()
    }

    @Provides
    fun provideMessageDao(db: MemoryDb): MessageDao = db.messageDao()

    @Provides
    fun provideMemoryFactDao(db: MemoryDb): MemoryFactDao = db.memoryFactDao()

    @Provides
    fun provideScheduledTaskDao(db: MemoryDb): com.cellclaw.scheduler.ScheduledTaskDao = db.scheduledTaskDao()

    @Provides
    fun provideKnowledgeDao(db: MemoryDb): KnowledgeDao = db.knowledgeDao()

    @Provides
    @Singleton
    fun provideFieldCipher(impl: KeystoreFieldCipher): FieldCipher = impl

    @Provides
    @Singleton
    fun provideRateLimitStore(impl: SharedPrefsRateLimitStore): RateLimitStore = impl

    @Provides
    @Singleton
    fun provideNotificationStore(): NotificationStore = NotificationStore()

    @Provides
    @Singleton
    fun provideInterruptDecisionLog(): InterruptDecisionLog = InterruptDecisionLog()

    @Provides
    @Singleton
    fun provideFeedbackPersistence(@ApplicationContext context: Context): FeedbackPersistence =
        SharedPrefsFeedbackPersistence(context)

    @Provides
    @Singleton
    fun provideFeedbackLearning(persistence: FeedbackPersistence): FeedbackLearning =
        FeedbackLearning(persistence)

    @Provides
    @Singleton
    fun provideSubAgentLlm(impl: ProviderSubAgentLlm): SubAgentLlm = impl

    @Provides
    @Singleton
    fun provideSubAgentResultNotifier(impl: AndroidSubAgentResultNotifier): SubAgentResultNotifier = impl

    @Provides
    @Singleton
    fun provideAnthropicProvider(): AnthropicProvider = AnthropicProvider()

    @Provides
    @Singleton
    fun provideOpenAIProvider(): OpenAIProvider = OpenAIProvider()

    @Provides
    @Singleton
    fun provideGeminiProvider(): GeminiProvider = GeminiProvider()

    @Provides
    @Singleton
    fun provideOpenRouterProvider(): OpenRouterProvider = OpenRouterProvider()

    @Provides
    @Singleton
    fun provideToolRegistry(
        smsRead: SmsReadTool,
        smsSend: SmsSendTool,
        phoneCall: PhoneCallTool,
        phoneLog: PhoneLogTool,
        contactsSearch: ContactsSearchTool,
        contactsAdd: ContactsAddTool,
        calendarQuery: CalendarQueryTool,
        calendarCreate: CalendarCreateTool,
        location: LocationTool,
        cameraSnap: CameraSnapTool,
        cameraRecord: CameraRecordTool,
        notification: NotificationTool,
        clipboardRead: ClipboardReadTool,
        clipboardWrite: ClipboardWriteTool,
        fileRead: FileReadTool,
        fileWrite: FileWriteTool,
        fileList: FileListTool,
        scriptExec: ScriptExecTool,
        sensor: SensorTool,
        settings: SettingsTool,
        browserOpen: BrowserOpenTool,
        browserSearch: BrowserSearchTool,
        appLaunch: AppLaunchTool,
        appAutomate: AppAutomateTool,
        screenRead: ScreenReadTool,
        emailSend: EmailSendTool,
        screenCapture: ScreenCaptureTool,
        visionAnalyze: VisionAnalyzeTool,
        notificationListen: NotificationListenTool,
        schedulerTool: SchedulerTool,
        messagingOpen: MessagingOpenTool,
        messagingRead: MessagingReadTool,
        messagingReply: MessagingReplyTool,
        heartbeatContext: HeartbeatContextTool,
        knowledgeSearch: KnowledgeSearchTool,
        knowledgeAdd: KnowledgeAddTool,
        vaultTool: VaultTool,
        spawnAgent: SpawnAgentTool,
        waitAgent: WaitAgentTool,
        listAgents: ListAgentsTool,
        cancelAgent: CancelAgentTool
    ): ToolRegistry {
        return ToolRegistry().apply {
            register(
                smsRead, smsSend,
                phoneCall, phoneLog,
                contactsSearch, contactsAdd,
                calendarQuery, calendarCreate,
                location,
                cameraSnap, cameraRecord,
                notification,
                clipboardRead, clipboardWrite,
                fileRead, fileWrite, fileList,
                scriptExec,
                sensor,
                settings,
                browserOpen, browserSearch,
                appLaunch, appAutomate, screenRead,
                emailSend,
                screenCapture, visionAnalyze,
                notificationListen,
                schedulerTool,
                messagingOpen, messagingRead, messagingReply,
                heartbeatContext,
                knowledgeSearch, knowledgeAdd,
                vaultTool,
                spawnAgent, waitAgent, listAgents, cancelAgent
            )
        }
    }
}
