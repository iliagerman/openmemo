package com.openmemo.glasses.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.tasks.TaskList
import kotlinx.coroutines.launch

/** Which task list fills the glasses' To-Do card. */
@Composable
fun TodoCardSettings(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    val todo by app.todoSync.state.collectAsState()
    val scope = rememberCoroutineScope()
    val source = app.todoSync.sources.byId(s.todoSourceId) ?: app.todoSync.sources.all.first()
    var granted by remember { mutableIntStateOf(0) }
    val hasPermission = remember(granted) { source.hasPermission() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted++ }
    // Marking done is switched on only once the task app's write permission is granted.
    val askWrite = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) app.settingsStore.update { it.copy(todoMarkDone = true) }
    }
    var lists by remember { mutableStateOf<List<TaskList>>(emptyList()) }
    LaunchedEffect(hasPermission) { if (hasPermission) lists = source.lists() }
    LaunchedEffect(hasPermission, s.todoListKey) { app.todoSync.refresh() }

    SectionLabel("To-Do card")
    GroupCard {
        when {
            !source.isInstalled() -> SettingRow(
                "${source.label} is not installed",
                "The card shows open tasks from ${source.label}, where DAVx5 syncs CalDAV task lists"
            )
            !hasPermission -> SettingRow(
                "Allow reading ${source.label}",
                "To show a task list's open tasks on the glasses",
                onClick = { source.permission?.let { ask.launch(it) } }
            )
            else -> {
                val saved = s.todoListKey.takeIf { it.isNotEmpty() }?.let { key ->
                    lists.firstOrNull { it.key == key } ?: TaskList(source.id, key, s.todoListName)
                }
                ChoiceRow(
                    "Task list", listOf<TaskList?>(null) + lists, saved, label = { it?.name ?: "None" },
                    subtitle = if (lists.isEmpty()) "No CalDAV task lists found in ${source.label}" else null
                ) { picked ->
                    app.settingsStore.update {
                        it.copy(todoSourceId = source.id, todoListKey = picked?.key.orEmpty(), todoListName = picked?.name.orEmpty())
                    }
                    scope.launch { app.todoSync.syncToGlasses() }
                }
                if (saved != null) {
                    RowDivider()
                    SwitchRow(
                        "Mark done in ${source.label}", s.todoMarkDone && source.hasWritePermission(),
                        "Ticking a to-do off on the glasses completes it there, to sync. This is all OpenMemo writes."
                    ) { on ->
                        when {
                            !on -> app.settingsStore.update { it.copy(todoMarkDone = false) }
                            source.hasWritePermission() -> app.settingsStore.update { it.copy(todoMarkDone = true) }
                            else -> source.writePermission?.let { askWrite.launch(it) }
                        }
                    }
                    RowDivider()
                    SettingRow("Send to glasses now", todo.statusMessage, onClick = { scope.launch { app.todoSync.syncToGlasses() } })
                }
            }
        }
    }
    Text(
        "Give a task a due date to order the card: dated tasks come first, the soonest on top, and the glasses show " +
            "the date under each. Tasks without a due date follow, oldest first. Ticking one off on the glasses marks it " +
            "done in ${source.label} if that's switched on (not repeating tasks); otherwise it comes back the next " +
            "time the card loads.",
        color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
    )
}
