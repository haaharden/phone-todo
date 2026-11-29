package com.self.phonetodo

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.domain.ReminderCalculator
import com.self.phonetodo.model.PlanScope
import com.self.phonetodo.model.Todo
import com.self.phonetodo.permission.XiaomiPermissionHelper
import com.self.phonetodo.reminder.NotificationHelper
import com.self.phonetodo.service.PhoneTodoForegroundService
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.TodoMotion
import com.self.phonetodo.ui.components.applePress
import com.self.phonetodo.ui.importer.ImportScreen
import com.self.phonetodo.ui.memo.MemoScreen
import com.self.phonetodo.ui.settings.SettingsActions
import com.self.phonetodo.ui.settings.SettingsScreen
import com.self.phonetodo.ui.settings.SettingsUiState
import com.self.phonetodo.ui.stats.StatsScreen
import com.self.phonetodo.ui.theme.PhoneToDoTheme
import com.self.phonetodo.ui.todo.HabitManagerScreen
import com.self.phonetodo.ui.todo.QuickPlanDialog
import com.self.phonetodo.ui.todo.TodoEditorSheet
import com.self.phonetodo.ui.todo.TodoScreen
import com.self.phonetodo.update.AppUpdater
import com.self.phonetodo.update.ReleaseUpdateInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

private enum class MainTab { TODOS, MEMOS, STATS }
private enum class OverlayPage { NONE, IMPORT, SETTINGS, HABITS }

private data class UndoBannerState(
    val id: Long,
    val message: String,
    val onUndo: () -> Unit,
)

class MainActivity : ComponentActivity() {

    private var hasOverlayPermState by mutableStateOf(false)
    private var requestedTabState by mutableStateOf<MainTab?>(null)
    private var requestedTodoIdState by mutableStateOf<String?>(null)
    private var resumeTickState by mutableIntStateOf(0)

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        ensureMonitorServiceRunning()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !XiaomiPermissionHelper.hasNotificationPermission(this)
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        handleIntentExtras(intent)
        hasOverlayPermState = XiaomiPermissionHelper.hasOverlayPermission(this)
        ensureMonitorServiceRunning()

        val app = application as PhoneTodoApp
        setContent {
            val settings by app.settingsRepository.settings.collectAsState()
            PhoneToDoTheme(themeMode = settings.themeMode) {
                PhoneTodoRoot(
                    app = app,
                    activity = this,
                    hasOverlayPermission = hasOverlayPermState,
                    resumeTick = resumeTickState,
                    requestedTab = requestedTabState,
                    onRequestedTabConsumed = { requestedTabState = null },
                    requestedTodoId = requestedTodoIdState,
                    onRequestedTodoIdConsumed = { requestedTodoIdState = null },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasOverlayPermState = XiaomiPermissionHelper.hasOverlayPermission(this)
        resumeTickState++
        val app = application as PhoneTodoApp
        app.usageRepository.refresh()
        app.reminderScheduler.syncAll(fireMissed = true)
        app.checkMemoTidyReminder()
        app.syncIfStale()
        ensureMonitorServiceRunning()
    }

    private fun ensureMonitorServiceRunning() {
        val app = application as PhoneTodoApp
        if (app.settingsRepository.settings.value.keepAliveServiceEnabled) {
            PhoneTodoForegroundService.start(this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntentExtras(intent)
    }

    private fun handleIntentExtras(intent: Intent?) {
        when (intent?.getStringExtra(EXTRA_OPEN_TAB)) {
            "stats" -> requestedTabState = MainTab.STATS
            "memos" -> requestedTabState = MainTab.MEMOS
        }
        intent?.getStringExtra(EXTRA_TODO_ID)?.takeIf { it.isNotBlank() }?.let { todoId ->
            requestedTodoIdState = todoId
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val EXTRA_TODO_ID = "todoId"
    }
}

@Composable
private fun PhoneTodoRoot(
    app: PhoneTodoApp,
    activity: MainActivity,
    hasOverlayPermission: Boolean,
    resumeTick: Int,
    requestedTab: MainTab?,
    onRequestedTabConsumed: () -> Unit,
    requestedTodoId: String?,
    onRequestedTodoIdConsumed: () -> Unit,
) {
    val todoData by app.todoRepository.data.collectAsState()
    val recoveryNotice by app.todoRepository.recoveryNotice.collectAsState()
    val usageOverview by app.usageRepository.overview.collectAsState()
    val settings by app.settingsRepository.settings.collectAsState()
    val isMonitorRunning by PhoneTodoForegroundService.isRunning.collectAsState()
    val scope = rememberCoroutineScope()

    val view = LocalView.current
    var currentTab by remember { mutableStateOf(MainTab.TODOS) }
    var overlayPage by remember { mutableStateOf(OverlayPage.NONE) }
    var lastOverlayPage by remember { mutableStateOf(OverlayPage.SETTINGS) }
    if (overlayPage != OverlayPage.NONE) {
        lastOverlayPage = overlayPage
    }
    var selectedCategoryFilter by remember { mutableStateOf<String?>(null) }
    var latestRelease by remember { mutableStateOf<ReleaseUpdateInfo?>(null) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var undoBanner by remember { mutableStateOf<UndoBannerState?>(null) }

    var showEditorSheet by remember { mutableStateOf(false) }
    var editingTodo by remember { mutableStateOf<Todo?>(null) }
    var reschedulingTodo by remember { mutableStateOf<Todo?>(null) }
    var activePlanScope by remember { mutableStateOf(PlanScope.DAY) }
    var activePlanTarget by remember { mutableStateOf<String?>(PlannerEngine.todayDayKey()) }
    var activeIsToday by remember { mutableStateOf(true) }

    // Live 30s clock tick + immediate refresh on resume so header date, overdue red flags, and midnight carryover stay live
    LaunchedEffect(resumeTick) {
        nowMillis = System.currentTimeMillis()
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMillis = System.currentTimeMillis()
        }
    }

    // Auto-dismiss 3.5s Undo pill
    LaunchedEffect(undoBanner?.id) {
        if (undoBanner != null) {
            delay(3_500L)
            undoBanner = null
        }
    }

    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            currentTab = requestedTab
            overlayPage = OverlayPage.NONE
            onRequestedTabConsumed()
        }
    }

    // Deep-link from reminder notification directly into the matching todo editor
    LaunchedEffect(requestedTodoId, todoData) {
        if (requestedTodoId != null) {
            val target = todoData.activeTodos().firstOrNull { it.id == requestedTodoId }
            currentTab = MainTab.TODOS
            overlayPage = OverlayPage.NONE
            if (target != null) {
                editingTodo = target
                showEditorSheet = true
            }
            onRequestedTodoIdConsumed()
        }
    }

    // Surface backup recovery notice immediately if data.json was auto-recovered on startup
    LaunchedEffect(recoveryNotice) {
        val msg = recoveryNotice
        if (!msg.isNullOrBlank()) {
            Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
            app.todoRepository.consumeRecoveryNotice()
        }
    }

    // Quiet background check for a newer GitHub Release on launch
    LaunchedEffect(settings.githubUpdateRepo) {
        if (settings.githubUpdateRepo.isNotBlank()) {
            AppUpdater.checkLatestRelease(settings.githubUpdateRepo).onSuccess { info ->
                latestRelease = info
            }
        }
    }

    LaunchedEffect(currentTab) {
        if (currentTab == MainTab.STATS) {
            app.usageRepository.refresh()
        }
    }

    // Back gesture from Stats tab returns cleanly to Todos tab
    BackHandler(enabled = overlayPage == OverlayPage.NONE && !showEditorSheet && currentTab != MainTab.TODOS) {
        currentTab = MainTab.TODOS
    }

    val currentLocalDate = remember(nowMillis) {
        Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDate()
    }
    val todayFormatted = remember(currentLocalDate) {
        val wd = when (currentLocalDate.dayOfWeek) {
            DayOfWeek.MONDAY -> "星期一"
            DayOfWeek.TUESDAY -> "星期二"
            DayOfWeek.WEDNESDAY -> "星期三"
            DayOfWeek.THURSDAY -> "星期四"
            DayOfWeek.FRIDAY -> "星期五"
            DayOfWeek.SATURDAY -> "星期六"
            DayOfWeek.SUNDAY -> "星期日"
        }
        "${currentLocalDate.monthValue}月${currentLocalDate.dayOfMonth}日  $wd"
    }

    val activeMemos = remember(todoData) { todoData.activeMemos() }
    val archivedMemos = remember(todoData) { todoData.archivedMemos() }
    val memoTidyStatus = remember(activeMemos, todoData.memoLastTidiedAt, settings, nowMillis) {
        PlannerEngine.evaluateMemoTidy(
            activeMemos = activeMemos,
            memoLastTidiedAt = todoData.memoLastTidiedAt,
            enabled = settings.memoTidyEnabled,
            threshold = settings.memoTidyThreshold,
            maxDays = settings.memoTidyMaxDays,
            lastRemindedDay = settings.memoLastRemindedDay,
            nowMs = nowMillis,
        )
    }

    val overlayVisible = overlayPage != OverlayPage.NONE
    val mainScale by animateFloatAsState(
        targetValue = if (overlayVisible) 0.955f else 1f,
        animationSpec = TodoMotion.SpringSmooth,
        label = "todoMainScale",
    )
    val scrimAlpha by animateFloatAsState(
        targetValue = if (overlayVisible) 0.24f else 0f,
        animationSpec = tween(220),
        label = "todoScrimAlpha",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Main app layer (kept mounted & gently recessed when Settings/Import slide over)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = mainScale
                    scaleY = mainScale
                }
                .statusBarsPadding(),
        ) {
            // Editorial Top Header (calm, left-aligned, generous breathing room)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val (topTitle, topSub, warnSub) = when (currentTab) {
                        MainTab.STATS -> Triple("用机节律", todayFormatted, false)
                        MainTab.MEMOS -> {
                            val sub = if (memoTidyStatus.needsTidy) {
                                "未收纳 ${memoTidyStatus.activeCount} / ${memoTidyStatus.threshold} 条 · 建议收纳"
                            } else {
                                "未收纳 ${memoTidyStatus.activeCount} / ${memoTidyStatus.threshold} 条 · 随手记，定期收纳"
                            }
                            Triple("碎碎念", sub, memoTidyStatus.needsTidy)
                        }
                        MainTab.TODOS -> when (activePlanScope) {
                            PlanScope.DAY -> Triple(
                                if (activeIsToday) "今天" else "日规划",
                                "$todayFormatted · 习惯与日计划",
                                false,
                            )
                            PlanScope.WEEK -> Triple("本周规划", "含本周内每日任务", false)
                            PlanScope.MONTH -> Triple("本月规划", "含本月周任务与日任务", false)
                            PlanScope.BACKLOG -> Triple("待办池", "未排期事项，不催办不变红", false)
                        }
                    }
                    Text(
                        text = topTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = topSub,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (warnSub) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (warnSub) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (settings.githubSyncEnabled) {
                    IconButton(
                        onClick = {
                            TodoHaptics.tap(view)
                            scope.launch {
                                val res = app.githubSyncManager.syncNow()
                                val msg = res.getOrElse { it.message ?: "同步失败" }
                                Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                    ) {
                        Icon(
                            Icons.Rounded.Sync,
                            contentDescription = "同步",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                IconButton(
                    onClick = {
                        TodoHaptics.tap(view)
                        overlayPage = OverlayPage.SETTINGS
                    },
                ) {
                    Box {
                        Icon(
                            Icons.Rounded.Settings,
                            contentDescription = "设置",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (latestRelease?.isNewer == true) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondary),
                            )
                        }
                    }
                }
            }

            // Main content area
            Box(modifier = Modifier.weight(1f)) {
                when (currentTab) {
                    MainTab.TODOS -> TodoScreen(
                        todoData = todoData,
                        usageOverview = usageOverview,
                        settings = settings,
                        nowMillis = nowMillis,
                        hasOverlayPermission = hasOverlayPermission,
                        isMonitorRunning = isMonitorRunning,
                        isTopScreen = overlayPage == OverlayPage.NONE && !showEditorSheet && reschedulingTodo == null,
                        selectedCategoryFilter = selectedCategoryFilter,
                        onSelectCategoryFilter = { selectedCategoryFilter = it },
                        onPlanContextChanged = { sc, tgt, isToday ->
                            activePlanScope = sc
                            activePlanTarget = tgt
                            activeIsToday = isToday
                        },
                        onToggleTodo = { id ->
                            val res = app.todoRepository.toggleTodoDone(id)
                            if (res != null) {
                                val prev = res.previous
                                if (res.advancedNextAt != null) {
                                    val tz = prev.reminder?.timeZone ?: settings.defaultTimeZone
                                    val nextLabel = ReminderCalculator.formatIn(res.advancedNextAt, tz)
                                    undoBanner = UndoBannerState(
                                        id = System.nanoTime(),
                                        message = "已完成本次 · 下次 $nextLabel",
                                        onUndo = { app.todoRepository.restoreTodo(prev) },
                                    )
                                } else if (res.autoCompletedParentTitle != null) {
                                    val pTitle = res.autoCompletedParentTitle.take(12)
                                    undoBanner = UndoBannerState(
                                        id = System.nanoTime(),
                                        message = "子任务全清 · 已完成「$pTitle」",
                                        onUndo = { app.todoRepository.restoreTodo(prev) },
                                    )
                                } else if (!prev.done) {
                                    val label = prev.text.take(14) + if (prev.text.length > 14) "…" else ""
                                    undoBanner = UndoBannerState(
                                        id = System.nanoTime(),
                                        message = "已完成「$label」",
                                        onUndo = { app.todoRepository.restoreTodo(prev) },
                                    )
                                }
                            }
                        },
                        onEditTodo = {
                            editingTodo = it
                            showEditorSheet = true
                        },
                        onQuickReschedule = { reschedulingTodo = it },
                        onBatchSetPlan = { ids, sc, tgt, toastMsg ->
                            val n = app.todoRepository.batchSetPlan(ids, sc, tgt)
                            if (n > 0) Toast.makeText(activity, "$toastMsg（$n 项）", Toast.LENGTH_SHORT).show()
                        },
                        onAddSubtask = { parentId, subText ->
                            app.todoRepository.addSubtask(parentId, subText)
                        },
                        onToggleHabitCheck = { hid, dayKey ->
                            app.todoRepository.toggleHabitCheck(hid, dayKey)
                        },
                        onOpenHabits = { overlayPage = OverlayPage.HABITS },
                        onAddCategory = { app.todoRepository.addCategory(it) },
                        onToggleShowDone = {
                            app.settingsRepository.update { it.copy(showDone = !it.showDone) }
                        },
                        onOpenStats = { currentTab = MainTab.STATS },
                        onRequestOverlayPermission = {
                            XiaomiPermissionHelper.openPermissionPage(activity, "overlay")
                        },
                        onRestartMonitor = {
                            app.settingsRepository.update { it.copy(keepAliveServiceEnabled = true) }
                            PhoneTodoForegroundService.start(activity)
                        },
                    )

                    MainTab.MEMOS -> MemoScreen(
                        activeMemos = activeMemos,
                        archivedMemos = archivedMemos,
                        tidyStatus = memoTidyStatus,
                        nowMillis = nowMillis,
                        onAddMemo = { app.todoRepository.addMemo(it) },
                        onUpdateMemo = { id, text -> app.todoRepository.updateMemo(id, text) },
                        onArchiveMemo = { memo ->
                            val prev = app.todoRepository.archiveMemo(memo.id)
                            if (prev != null) {
                                undoBanner = UndoBannerState(
                                    id = System.nanoTime(),
                                    message = "已收纳这条碎碎念",
                                    onUndo = { app.todoRepository.unarchiveMemo(prev.id) },
                                )
                            }
                        },
                        onUnarchiveMemo = { app.todoRepository.unarchiveMemo(it) },
                        onArchiveAll = {
                            val n = app.todoRepository.archiveAllActiveMemos()
                            if (n > 0) Toast.makeText(activity, "已收纳 $n 条碎碎念", Toast.LENGTH_SHORT).show()
                        },
                        onConvertToTodo = { memo ->
                            app.todoRepository.convertMemoToTodo(memo.id, PlanScope.BACKLOG, null)
                            Toast.makeText(activity, "已转入待办池并收纳", Toast.LENGTH_SHORT).show()
                        },
                        onDeleteMemo = { memo ->
                            val deleted = app.todoRepository.deleteMemo(memo.id)
                            if (deleted != null) {
                                undoBanner = UndoBannerState(
                                    id = System.nanoTime(),
                                    message = "已删除碎碎念",
                                    onUndo = { app.todoRepository.restoreMemo(deleted) },
                                )
                            }
                        },
                        onClearArchived = {
                            val n = app.todoRepository.clearArchivedMemos()
                            if (n > 0) Toast.makeText(activity, "已清空 $n 条归档", Toast.LENGTH_SHORT).show()
                        },
                        onSnoozeToday = {
                            val todayStr = PlannerEngine.todayDayKey(nowMillis)
                            app.settingsRepository.update { it.copy(memoLastRemindedDay = todayStr) }
                            Toast.makeText(activity, "今日已暂停收纳提醒", Toast.LENGTH_SHORT).show()
                        },
                        onOpenSettings = { overlayPage = OverlayPage.SETTINGS },
                    )

                    MainTab.STATS -> StatsScreen(
                        overview = usageOverview,
                        settings = settings,
                        onRequestUsagePermission = {
                            XiaomiPermissionHelper.openPermissionPage(activity, "usage_stats")
                        },
                    )
                }
            }
        }

        // Sleek 3.5s Undo Pill above the bottom dock (rescues accidental completion/deletion)
        AnimatedVisibility(
            visible = undoBanner != null && overlayPage == OverlayPage.NONE,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 84.dp),
        ) {
            val activeUndo = undoBanner
            if (activeUndo != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.onBackground,
                    contentColor = MaterialTheme.colorScheme.background,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = activeUndo.message,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(8.dp))
                        TextButton(
                            onClick = {
                                activeUndo.onUndo()
                                undoBanner = null
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "撤销",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }

        // Floating Translucent Capsule Bottom Dock (permanently centered) + independent trailing Circular FAB
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .fillMaxWidth(),
        ) {
            AppleFloatingDock(
                currentTab = currentTab,
                showMemoBadge = memoTidyStatus.needsTidy,
                onSelectTab = { next ->
                    if (next != currentTab) {
                        TodoHaptics.tick(view)
                        currentTab = next
                    }
                },
                modifier = Modifier.align(Alignment.CenterStart),
            )

            AnimatedVisibility(
                visible = currentTab == MainTab.TODOS,
                enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.82f, animationSpec = TodoMotion.SpringSnappy),
                exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.82f, animationSpec = TodoMotion.SpringSnappy),
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .size(52.dp)
                        .applePress(
                            scaleDown = 0.90f,
                            hapticTick = false,
                            onClick = {
                                TodoHaptics.confirm(view)
                                editingTodo = null
                                showEditorSheet = true
                            },
                        ),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = "新建待办",
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }

        // Depth scrim behind sliding overlay pages
        if (scrimAlpha > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha)),
            )
        }

        // Secondary full-screen overlay pages with Apple layered spring push/pop & back-gesture support
        if (overlayVisible) {
            BackHandler {
                overlayPage = if (overlayPage == OverlayPage.IMPORT) OverlayPage.SETTINGS else OverlayPage.NONE
            }
        }
        AnimatedVisibility(
            visible = overlayVisible,
            enter = slideInHorizontally(animationSpec = TodoMotion.SpringOffsetPage) { it } + fadeIn(tween(180)),
            exit = slideOutHorizontally(animationSpec = TodoMotion.SpringOffsetPage) { it } + fadeOut(tween(160)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                AnimatedContent(
                    targetState = if (overlayPage != OverlayPage.NONE) overlayPage else lastOverlayPage,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    },
                    label = "overlaySubpage",
                ) { targetPage ->
                    when (targetPage) {
                        OverlayPage.HABITS -> HabitManagerScreen(
                            habits = todoData.activeHabits(),
                            todayKey = PlannerEngine.todayDayKey(nowMillis),
                            onAddHabit = { hName, freq, wds, wTarget, col ->
                                app.todoRepository.addHabit(
                                    name = hName,
                                    frequencyKind = freq,
                                    weekdays = wds,
                                    weeklyTarget = wTarget,
                                    color = col,
                                )
                            },
                            onUpdateHabit = { app.todoRepository.updateHabit(it) },
                            onToggleHabitCheck = { hid, dk -> app.todoRepository.toggleHabitCheck(hid, dk) },
                            onDeleteHabit = { app.todoRepository.deleteHabit(it) },
                            onBack = { overlayPage = OverlayPage.NONE },
                        )

                        OverlayPage.IMPORT -> ImportScreen(
                            existingTodoIds = todoData.todos.map { it.id }.toSet(),
                            defaultTimeZone = settings.defaultTimeZone,
                            onBack = { overlayPage = OverlayPage.SETTINGS },
                            onConfirmImport = { cats, todos ->
                                app.todoRepository.bulkImport(cats, todos)
                            },
                        )

                        OverlayPage.SETTINGS, OverlayPage.NONE -> SettingsScreen(
                            state = SettingsUiState(
                                settings = settings,
                                todoData = todoData,
                                hasSavedGithubToken = app.settingsRepository.hasGithubToken(),
                                isMonitorRunning = isMonitorRunning,
                                latestRelease = latestRelease,
                            ),
                            actions = SettingsActions(
                                onReleaseChecked = { latestRelease = it },
                                onUpdateSettings = { transform -> app.settingsRepository.update(transform) },
                                onToggleKeepAlive = { enabled ->
                                    app.settingsRepository.update { it.copy(keepAliveServiceEnabled = enabled) }
                                    if (enabled) PhoneTodoForegroundService.start(activity)
                                    else PhoneTodoForegroundService.stop(activity)
                                },
                                onPreviewUnlockBanner = {
                                    if (!XiaomiPermissionHelper.hasOverlayPermission(activity)) {
                                        Toast.makeText(activity, "请先开启「显示悬浮窗」权限", Toast.LENGTH_SHORT).show()
                                        XiaomiPermissionHelper.openPermissionPage(activity, "overlay")
                                    } else {
                                        app.unlockBannerController.onPhoneUnlocked(forcePreview = true)
                                    }
                                },
                                onGithubConnectAndSync = { repo, token ->
                                    app.githubSyncManager.connectAndSync(repo, token)
                                },
                                onGithubSyncNow = { app.githubSyncManager.syncNow() },
                                onGithubDisconnect = { app.githubSyncManager.disconnect() },
                                onSendTestNotification = { strong ->
                                    NotificationHelper.sendTestNotification(activity, strong = strong)
                                },
                                onScheduleDelayedStrongTest = {
                                    app.reminderScheduler.scheduleDelayedTestStrongAlert(15L)
                                    Toast.makeText(activity, "已安排 15 秒后强提醒，请立即锁屏测试", Toast.LENGTH_LONG).show()
                                },
                                onOpenImport = { overlayPage = OverlayPage.IMPORT },
                                onBack = { overlayPage = OverlayPage.NONE },
                            ),
                        )
                    }
                }
            }
        }

        if (showEditorSheet) {
            val defaultCat = when (selectedCategoryFilter) {
                null, "__inbox__" -> null
                else -> selectedCategoryFilter
            }
            val liveEditing = editingTodo?.let { ed ->
                todoData.activeTodos().firstOrNull { it.id == ed.id } ?: ed
            }
            val liveSubtasks = liveEditing?.let { parent ->
                todoData.activeTodos()
                    .filter { it.parentId == parent.id }
                    .sortedWith(compareBy<Todo> { it.done }.thenBy { it.createdAt })
            }.orEmpty()

            TodoEditorSheet(
                editingTodo = liveEditing,
                categories = todoData.activeCategories(),
                defaultCategoryId = defaultCat,
                defaultTimeZone = settings.defaultTimeZone,
                defaultPlanScope = activePlanScope,
                defaultPlanTarget = activePlanTarget,
                defaultReminderOn = false,
                subtasks = liveSubtasks,
                onToggleSubtask = { subId -> app.todoRepository.toggleTodoDone(subId) },
                onAddSubtask = liveEditing?.let { parent ->
                    { subText -> app.todoRepository.addSubtask(parent.id, subText) }
                },
                onSetSubtaskPlan = { subId, sc, tgt -> app.todoRepository.setTodoPlan(subId, sc, tgt) },
                onDeleteSubtask = { subId -> app.todoRepository.deleteTodo(subId) },
                onDismiss = { showEditorSheet = false },
                onSave = { text, catId, reminder, strongAlert, pinned, pScope, pTarget, autoSaved ->
                    val target = liveEditing
                    if (target == null) {
                        app.todoRepository.addTodo(
                            text = text,
                            categoryId = catId,
                            reminder = reminder,
                            strongAlert = strongAlert,
                            pinned = pinned,
                            planScope = pScope,
                            planTarget = pTarget,
                        )
                    } else {
                        app.todoRepository.updateTodo(
                            target.copy(
                                text = text.trim(),
                                categoryId = catId,
                                reminder = reminder,
                                strongAlert = strongAlert,
                                pinned = pinned,
                                planScope = pScope,
                                planTarget = pTarget,
                            ),
                        )
                    }
                    showEditorSheet = false
                    if (autoSaved) {
                        Toast.makeText(activity, "已自动保存", Toast.LENGTH_SHORT).show()
                    }
                },
                onDelete = liveEditing?.let { target ->
                    {
                        val deleted = app.todoRepository.deleteTodo(target.id)
                        showEditorSheet = false
                        if (deleted != null) {
                            val label = deleted.text.take(14) + if (deleted.text.length > 14) "…" else ""
                            undoBanner = UndoBannerState(
                                id = System.nanoTime(),
                                message = "已删除「$label」",
                                onUndo = { app.todoRepository.restoreTodo(deleted) },
                            )
                        }
                    }
                },
                onFinishPermanently = liveEditing?.let { target ->
                    {
                        val finished = app.todoRepository.finishTodoPermanently(target.id)
                        showEditorSheet = false
                        if (finished != null) {
                            val label = finished.text.take(14) + if (finished.text.length > 14) "…" else ""
                            undoBanner = UndoBannerState(
                                id = System.nanoTime(),
                                message = "已结束重复「$label」",
                                onUndo = { app.todoRepository.restoreTodo(finished) },
                            )
                        }
                    }
                },
            )
        }

        val quickRescheduleTarget = reschedulingTodo
        if (quickRescheduleTarget != null) {
            QuickPlanDialog(
                todo = quickRescheduleTarget,
                todayKey = PlannerEngine.todayDayKey(nowMillis),
                onSelectPlan = { sc, tgt ->
                    app.todoRepository.setTodoPlan(quickRescheduleTarget.id, sc, tgt)
                },
                onDismiss = { reschedulingTodo = null },
            )
        }
    }
}

@Composable
private fun AppleFloatingDock(
    currentTab: MainTab,
    showMemoBadge: Boolean,
    onSelectTab: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = remember {
        listOf(
            MainTab.TODOS to "规划",
            MainTab.MEMOS to "碎碎念",
            MainTab.STATS to "统计",
        )
    }
    val selectedIdx = tabs.indexOfFirst { it.first == currentTab }.coerceAtLeast(0)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 8.dp,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .padding(4.dp)
                .width(228.dp)
                .height(44.dp),
        ) {
            val segmentWidth = maxWidth / tabs.size
            val thumbOffset by animateDpAsState(
                targetValue = segmentWidth * selectedIdx,
                animationSpec = TodoMotion.SpringDpSnappy,
                label = "dockThumbOffset",
            )

            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .width(segmentWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.onBackground),
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { (tab, label) ->
                    val selected = currentTab == tab
                    val textColor by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(180),
                        label = "dockLabelColor",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(24.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSelectTab(tab) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = textColor,
                            )
                            if (tab == MainTab.MEMOS && showMemoBadge) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.secondary),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
