package com.openmemo.glasses.tasks

import android.content.Context

/**
 * A task list in a task app, such as a CalDAV list synced by DAVx5. [key] identifies it to its [TaskSource]
 * and is what OpenMemo saves; [name] is what the user picked it by, e.g. "Social".
 */
data class TaskList(val sourceId: String, val key: String, val name: String)

/**
 * An open task. [dueMs] is null when it has no due date; [dueAllDay] is a due date without a time. A [recurring]
 * task is a whole series, which OpenMemo never marks done.
 */
data class TaskItem(val id: Long, val title: String, val dueMs: Long?, val dueAllDay: Boolean, val recurring: Boolean = false)

/**
 * A task app OpenMemo reads to-dos from. Android has no common task store, as it has for calendars, so each
 * app gets its own source; the rest of OpenMemo only sees lists and tasks.
 */
interface TaskSource {
    val id: String
    /** The app's name, for the settings screen. */
    val label: String
    /** The runtime permission reading its tasks needs, or null. */
    val permission: String?
    /** The runtime permission marking a task done needs, or null. */
    val writePermission: String?

    fun isInstalled(): Boolean
    fun hasPermission(): Boolean
    fun hasWritePermission(): Boolean

    /** The task lists the user can choose from. */
    suspend fun lists(): List<TaskList>

    /** [list]'s open tasks, soonest due first, then those without a due date. */
    suspend fun openTasks(list: TaskList, limit: Int): List<TaskItem>

    /** Marks [task] in [list] done, for the task app to sync; false if it couldn't. The only write OpenMemo makes. */
    suspend fun complete(list: TaskList, task: TaskItem): Boolean
}

/** The task apps OpenMemo can read. */
class TaskSources(context: Context) {
    val all: List<TaskSource> = listOf(JtxBoardTaskSource(context))

    fun byId(id: String): TaskSource? = all.firstOrNull { it.id == id }
}
