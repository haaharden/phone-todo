package com.self.phonetodo

import android.app.Application
import androidx.glance.appwidget.updateAll
import com.self.phonetodo.data.SettingsRepository
import com.self.phonetodo.data.TodoRepository
import com.self.phonetodo.data.UsageRepository
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.model.PhoneTodoRuntimeHost
import com.self.phonetodo.model.Todo
import com.self.phonetodo.model.UsageOverview
import com.self.phonetodo.overlay.UnlockBannerController
import com.self.phonetodo.reminder.NotificationHelper
import com.self.phonetodo.reminder.ReminderScheduler
import com.self.phonetodo.sync.GithubSyncManager
import com.self.phonetodo.widget.PhoneTodoWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class PhoneTodoApp : Application(), PhoneTodoRuntimeHost {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var todoRepository: TodoRepository
        private set
    lateinit var usageRepository: UsageRepository
        private set
    lateinit var reminderScheduler: ReminderScheduler
        private set
    lateinit var unlockBannerController: UnlockBannerController
        private set
    lateinit var githubSyncManager: GithubSyncManager
        private set

    private var syncDebounceJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)

        settingsRepository = SettingsRepository(this)
        todoRepository = TodoRepository(this)
        usageRepository = UsageRepository(this)
        reminderScheduler = ReminderScheduler(this, todoRepository)
        unlockBannerController = UnlockBannerController(
            context = this,
            usageRepository = usageRepository,
            settingsRepository = settingsRepository,
        )
        githubSyncManager = GithubSyncManager(
            todoRepository = todoRepository,
            settingsRepository = settingsRepository,
        )

        todoRepository.onDataMutated = { data, triggerSync ->
            reminderScheduler.syncAll(data, fireMissed = false)
            refreshWidgetAsync()
            if (triggerSync && settingsRepository.settings.value.githubSyncEnabled) {
                scheduleDebouncedSync()
            }
        }

        reminderScheduler.syncAll(fireMissed = true)
        usageRepository.refresh()
    }

    // --- PhoneTodoRuntimeHost implementation (decouples Receivers / Services / Widgets from PhoneTodoApp) ---

    override fun findActiveTodo(todoId: String): Todo? =
        todoRepository.data.value.activeTodos().firstOrNull { it.id == todoId }

    override fun toggleTodoDone(todoId: String) {
        todoRepository.toggleTodoDone(todoId)
    }

    override fun snoozeReminder(todoId: String, minutes: Long) {
        todoRepository.snoozeReminder(todoId, minutes)
    }

    override fun advanceReminderAfterFired(todoId: String, firedAt: Long) {
        todoRepository.advanceReminderAfterFired(todoId, firedAt)
    }

    override fun syncReminders(fireMissed: Boolean) {
        reminderScheduler.syncAll(fireMissed = fireMissed)
    }

    override fun isKeepAliveServiceEnabled(): Boolean =
        settingsRepository.settings.value.keepAliveServiceEnabled

    override fun onScreenOff() {
        usageRepository.recordScreenOff()
        unlockBannerController.dismissAnimated()
        refreshWidgetAsync()
    }

    override fun onPhoneUnlocked(nowMs: Long) {
        usageRepository.recordUnlock(nowMs)
        unlockBannerController.onPhoneUnlocked(forcePreview = false)
        refreshWidgetAsync()
    }

    override fun ensureUsageActiveIfInteractive(interactiveAndUnlocked: Boolean) {
        usageRepository.ensureActiveSessionIfInteractive(interactiveAndUnlocked)
    }

    override fun onPeriodicTick() {
        usageRepository.refresh()
        reminderScheduler.syncAll(fireMissed = true)
        checkMemoTidyReminder()
    }

    fun checkMemoTidyReminder(nowMs: Long = System.currentTimeMillis()) {
        val s = settingsRepository.settings.value
        val data = todoRepository.data.value
        val today = PlannerEngine.todayDayKey(nowMs)
        val status = PlannerEngine.evaluateMemoTidy(
            activeMemos = data.activeMemos(),
            memoLastTidiedAt = data.memoLastTidiedAt,
            enabled = s.memoTidyEnabled,
            threshold = s.memoTidyThreshold,
            maxDays = s.memoTidyMaxDays,
            lastRemindedDay = s.memoLastRemindedDay,
            nowMs = nowMs,
        )
        if (status.needsTidy && !status.snoozedToday) {
            NotificationHelper.showMemoTidyNotification(this, status.bannerTitle, status.bannerSubtitle)
            settingsRepository.update { it.copy(memoLastRemindedDay = today) }
        }
    }

    override fun refreshUsageOverview(nowMs: Long): UsageOverview =
        usageRepository.refresh(nowMs)

    override fun activePendingTodos(): List<Todo> =
        todoRepository.data.value.activeTodos().filter { !it.done }

    fun scheduleDebouncedSync() {
        syncDebounceJob?.cancel()
        syncDebounceJob = appScope.launch {
            delay(3_000L)
            githubSyncManager.syncNow()
        }
    }

    fun syncIfStale(minIntervalMs: Long = 60_000L) {
        val s = settingsRepository.settings.value
        if (!s.githubSyncEnabled) return
        val last = s.lastSyncAt ?: 0L
        if (System.currentTimeMillis() - last < minIntervalMs) return
        appScope.launch {
            githubSyncManager.syncNow()
        }
    }

    fun refreshWidgetAsync() {
        appScope.launch {
            runCatching { PhoneTodoWidget().updateAll(this@PhoneTodoApp) }
        }
    }
}
