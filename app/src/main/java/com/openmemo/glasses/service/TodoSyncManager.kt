package com.openmemo.glasses.service

import com.openmemo.glasses.bluetooth.ConnectionState
import com.openmemo.glasses.bluetooth.GlassesEvent
import com.openmemo.glasses.bluetooth.GlassesTransport
import com.openmemo.glasses.data.SettingsStore
import com.openmemo.glasses.protocol.HebrewGlyphEngine
import com.openmemo.glasses.protocol.MemoProtocol
import com.openmemo.glasses.protocol.TodoPayload
import com.openmemo.glasses.tasks.TaskItem
import com.openmemo.glasses.tasks.TaskList
import com.openmemo.glasses.tasks.TaskSources
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class TodoSyncState(
    val todos: List<TaskItem> = emptyList(),
    val statusMessage: String = "No task list chosen"
)

/**
 * Fills the glasses' To-Do card (9) with the open tasks of the list the user chose in a task app, and answers
 * the glasses opening the card. A to-do ticked off on the glasses is confirmed and leaves the card, as with the
 * official app; if the user allows it, it is marked done in the task app too.
 */
class TodoSyncManager(
    private val settingsStore: SettingsStore,
    private val transport: GlassesTransport,
    val sources: TaskSources
) {
    private val _state = MutableStateFlow(TodoSyncState())
    val state: StateFlow<TodoSyncState> = _state.asStateFlow()

    /** The tasks on the card, by the id the glasses know them by. */
    @Volatile private var onCard: Map<Int, TaskItem> = emptyMap()

    suspend fun refresh(): List<TaskItem> {
        val cfg = settingsStore.settings.value
        val source = sources.byId(cfg.todoSourceId)
        val todos = when {
            cfg.todoListKey.isEmpty() || source == null -> emptyList<TaskItem>().also { status("No task list chosen") }
            !source.isInstalled() -> emptyList<TaskItem>().also { status("${source.label} is not installed") }
            !source.hasPermission() -> emptyList<TaskItem>().also { status("Allow OpenMemo to read ${source.label}") }
            else -> runCatching { source.openTasks(TaskList(source.id, cfg.todoListKey, cfg.todoListName), MAX_TODOS) }
                .onSuccess { status("${it.size} open tasks in ${cfg.todoListName}") }
                .onFailure { status("${source.label} could not be read: ${it.message}") }
                .getOrDefault(emptyList())
        }
        _state.value = _state.value.copy(todos = todos)
        return todos
    }

    /** Sends the open tasks to the To-Do card; [reply] answers the glasses opening it (0x02/0x11). */
    suspend fun syncToGlasses(reply: Boolean = false): Boolean {
        val todos = refresh()
        if (transport.status.value.state != ConnectionState.CONNECTED) return false
        return push(todos, reply)
    }

    /** A to-do was ticked off on the glasses: confirm it, then send the card without it. */
    suspend fun onTickedOff(event: GlassesEvent.CardItemDone) {
        transport.sendNoWait(MemoProtocol.todoDoneAck(event.card, event.kind, event.json))
        val done = onCard[event.itemId] ?: return
        val left = _state.value.todos.filterNot { it.id == done.id }
        _state.value = _state.value.copy(todos = left)
        push(left, reply = false)
        val cfg = settingsStore.settings.value
        val source = sources.byId(cfg.todoSourceId) ?: return
        if (!cfg.todoMarkDone || cfg.todoListKey.isEmpty()) return
        val list = TaskList(source.id, cfg.todoListKey, cfg.todoListName)
        status(
            when {
                done.recurring -> "A repeating task left the card; ${source.label} keeps the series"
                source.complete(list, done) -> "Marked done in ${source.label}"
                else -> "Couldn't mark it done in ${source.label}"
            }
        )
    }

    private suspend fun push(todos: List<TaskItem>, reply: Boolean): Boolean {
        val cfg = settingsStore.settings.value
        transport.ensureGlyphsForText(todos.joinToString("\n") { it.title })
        val zone = TimeZone.getDefault()
        val payloads = glassesTodoPayloads(todos) { task ->
            TodoPayload(
                id = 0,
                title = HebrewGlyphEngine.shapeForGlasses(task.title, cfg.visualRtlOrder),
                due = todoDueLabel(task.dueMs, task.dueAllDay, zone, cfg.clock24h, Locale.getDefault())
            )
        }
        onCard = payloads.associate { (payload, task) -> payload.id to task }
        return transport.sendAckTracked(
            MemoProtocol.pushTodos(payloads.map { it.first }, reply), waitAck = true, timeoutMs = 2000L
        ) != null
    }

    private fun status(text: String) {
        _state.value = _state.value.copy(statusMessage = text)
    }

    private companion object {
        const val MAX_TODOS = 15
    }
}

/**
 * The due date the glasses print under a to-do, as the official app writes it: "Dec 8 All Day" (HCI capture);
 * with a time, "Dec 8 14:00". No year, as
 * the official app writes none. Empty without a due date. A date-only due is stored as UTC midnight.
 */
internal fun todoDueLabel(dueMs: Long?, allDay: Boolean, zone: TimeZone, clock24h: Boolean, locale: Locale): String {
    if (dueMs == null) return ""
    val dayZone = if (allDay) TimeZone.getTimeZone("UTC") else zone
    val day = SimpleDateFormat("MMM d", locale).apply { timeZone = dayZone }.format(Date(dueMs))
    if (allDay) return "$day All Day"
    val time = SimpleDateFormat(if (clock24h) "HH:mm" else "h:mm a", locale).apply { timeZone = zone }.format(Date(dueMs))
    return "$day $time"
}

/**
 * The To-Do card's items as the glasses get them, each with its task. [todos] come soonest first; as on the
 * Calendar card, they go furthest-first with the soonest numbered highest, so the soonest is on top.
 */
internal fun glassesTodoPayloads(todos: List<TaskItem>, payload: (TaskItem) -> TodoPayload): List<Pair<TodoPayload, TaskItem>> =
    todos.mapIndexed { idx, task -> payload(task).copy(id = todos.size - idx) to task }.asReversed()
