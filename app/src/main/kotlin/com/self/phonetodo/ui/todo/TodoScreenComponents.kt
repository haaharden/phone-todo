package com.self.phonetodo.ui.todo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.phonetodo.data.UsageRepository
import com.self.phonetodo.model.AppSettings
import com.self.phonetodo.model.Category
import com.self.phonetodo.model.Todo
import com.self.phonetodo.model.TodoData
import com.self.phonetodo.model.UsageOverview
import com.self.phonetodo.domain.ReminderCalculator
import kotlinx.coroutines.launch

@Composable
internal fun TodoPaperSheet(
    todos: List<Todo>,
    categoryNameMap: Map<String, String>,
    nowMillis: Long,
    showCategoryName: Boolean,
    emptyTitle: String,
    emptySubtitle: String,
    emptyActionLabel: String?,
    onEmptyAction: () -> Unit,
    onToggleTodo: (String) -> Unit,
    onEditTodo: (Todo) -> Unit,
    dimSurface: Boolean = false,
    isCarryoverZone: Boolean = false,
) {
    val errorTint = MaterialTheme.colorScheme.error
    val containerColor = when {
        dimSurface -> MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
        else -> MaterialTheme.colorScheme.surface
    }
    val borderColor = if (isCarryoverZone) {
        errorTint.copy(alpha = 0.24f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        border = BorderStroke(0.5.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isCarryoverZone) {
                    Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .drawWithContent {
                            // Subtle warm-rose paper wash + crisp 2.5dp left carmine rail
                            drawRect(color = errorTint.copy(alpha = 0.038f))
                            drawContent()
                            drawRect(
                                color = errorTint.copy(alpha = 0.78f),
                                topLeft = Offset.Zero,
                                size = Size(2.5.dp.toPx(), size.height),
                            )
                        }
                } else {
                    Modifier
                },
            ),
    ) {
        if (todos.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 34.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(emptyTitle, style = MaterialTheme.typography.titleMedium)
                Text(
                    emptySubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (emptyActionLabel != null) {
                    TextButton(
                        onClick = onEmptyAction,
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text(emptyActionLabel, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                todos.forEachIndexed { index, todo ->
                    TodoPaperRow(
                        todo = todo,
                        categoryName = if (showCategoryName) todo.categoryId?.let { categoryNameMap[it] } else null,
                        nowMillis = nowMillis,
                        onToggle = { onToggleTodo(todo.id) },
                        onClick = { onEditTodo(todo) },
                    )
                    if (index < todos.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 52.dp, end = 16.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ScopeTabHeader(
    title: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        ),
        horizontalAlignment = Alignment.Start,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = "$count",
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            )
        }
        Spacer(Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .width(if (selected) 24.dp else 0.dp)
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

@Composable
internal fun CategoryPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun WatchDialTelemetryStrip(
    overview: UsageOverview,
    settings: AppSettings,
    pendingCount: Int,
    onClick: () -> Unit,
) {
    val threshold = settings.dailyUnlockWarningThreshold.coerceAtLeast(1)
    val unlockRatio = (overview.todayUnlocks.toFloat() / threshold.toFloat()).coerceIn(0f, 1f)
    val warnUnlock = overview.todayUnlocks >= threshold
    val warnTime = (overview.todayScreenMillis / 60_000L) >= settings.dailyScreenMinutesWarningThreshold
    val accent = if (warnUnlock || warnTime) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${overview.todayUnlocks}",
                    style = MaterialTheme.typography.displayMedium,
                    color = if (warnUnlock) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(2.dp))
                Text("今日解锁", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Column(modifier = Modifier.weight(1.25f)) {
                Text(
                    text = UsageRepository.formatDurationShort(overview.todayScreenMillis),
                    style = MaterialTheme.typography.displayMedium,
                    color = if (warnTime) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(2.dp))
                Text("屏幕使用", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Column(
                modifier = Modifier.weight(0.75f),
                horizontalAlignment = Alignment.End,
            ) {
                Text(
                    text = "$pendingCount",
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(2.dp))
                Text("待完成", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(MaterialTheme.colorScheme.outlineVariant),
        ) {
            if (unlockRatio > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(unlockRatio.coerceAtLeast(0.03f))
                        .height(2.dp)
                        .background(accent),
                )
            }
        }
    }
}

@Composable
internal fun TodoPaperRow(
    todo: Todo,
    categoryName: String?,
    nowMillis: Long,
    onToggle: () -> Unit,
    onClick: () -> Unit,
) {
    val reminder = todo.reminder
    val isPast = !todo.done && ReminderCalculator.isPastCarryover(todo, nowMillis)
    val isFiredRed = !todo.done && (isPast || (reminder != null && ReminderCalculator.isFiredOrOverdue(reminder, nowMillis)))
    val pastUnscheduledText = if (isPast && reminder == null) ReminderCalculator.pastUnscheduledLabel(todo, nowMillis) else null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .size(22.dp)
                .clip(CircleShape)
                .then(
                    if (todo.done) {
                        Modifier.background(MaterialTheme.colorScheme.primary)
                    } else {
                        Modifier.border(
                            width = 1.6.dp,
                            color = when {
                                isFiredRed -> MaterialTheme.colorScheme.error
                                todo.pinned -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.outline
                            },
                            shape = CircleShape,
                        )
                    },
                )
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            if (todo.done) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = "已完成",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }

        Spacer(Modifier.width(14.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (todo.pinned && !todo.done) {
                    Box(
                        modifier = Modifier
                            .padding(end = 7.dp)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondary),
                    )
                }
                Text(
                    text = todo.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (todo.done) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    textDecoration = if (todo.done) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (reminder != null || pastUnscheduledText != null || !categoryName.isNullOrBlank()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (reminder != null) {
                        val tint = when {
                            todo.done -> MaterialTheme.colorScheme.onSurfaceVariant
                            isFiredRed -> MaterialTheme.colorScheme.error
                            todo.strongAlert -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (todo.strongAlert && !todo.done) {
                                    Icons.Rounded.NotificationsActive
                                } else {
                                    Icons.Rounded.Alarm
                                },
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = ReminderCalculator.summary(reminder),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isFiredRed) FontWeight.SemiBold else FontWeight.Medium,
                                color = tint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else if (pastUnscheduledText != null) {
                        Text(
                            text = pastUnscheduledText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                        )
                    }

                    if (!categoryName.isNullOrBlank()) {
                        Text(
                            text = categoryName,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
