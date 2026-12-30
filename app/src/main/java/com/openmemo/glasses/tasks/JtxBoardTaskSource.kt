package com.openmemo.glasses.tasks

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Tasks from jtx Board (at.techbee.jtx), where DAVx5 syncs CalDAV task lists. Its provider answers only callers
 * that name an account and say they are a sync app (`caller_is_syncadapter`); it rejects its local-only lists.
 * OpenMemo only reads. The accounts are the ones the phone's calendars belong to, since DAVx5 keeps a CalDAV
 * account's calendars and task lists under the same account.
 */
class JtxBoardTaskSource(private val context: Context) : TaskSource {
    override val id = "jtx"
    override val label = "jtx Board"
    override val permission = "at.techbee.jtx.permission.READ"

    override fun isInstalled(): Boolean =
        runCatching { context.packageManager.getPackageInfo(PACKAGE, 0) }.isSuccess

    override fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    override suspend fun lists(): List<TaskList> = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext emptyList()
        calendarAccounts().flatMap { (type, name) ->
            runCatching {
                context.contentResolver.query(
                    uri("collection", type, name), arrayOf("_id", "displayname", "supportsVTODO"), null, null, null
                )?.use { c ->
                    buildList {
                        while (c.moveToNext()) {
                            if (c.getInt(2) != 1) continue
                            val title = c.getString(1)?.trim().orEmpty().ifEmpty { "Tasks" }
                            add(TaskList(id, jtxListKey(type, name, c.getLong(0)), title))
                        }
                    }
                }.orEmpty()
            }.onFailure { Log.w(TAG, "jtx Board lists unreadable for a $type account", it) }.getOrDefault(emptyList())
        }
    }

    override suspend fun openTasks(list: TaskList, limit: Int): List<TaskItem> = withContext(Dispatchers.IO) {
        val (type, name, collection) = parseJtxListKey(list.key) ?: return@withContext emptyList()
        if (!hasPermission()) return@withContext emptyList()
        val selection = "component = 'VTODO' AND collectionId = ? AND (deleted IS NULL OR deleted = 0) " +
            "AND (status IS NULL OR status NOT IN ('COMPLETED', 'CANCELLED')) AND (percent IS NULL OR percent < 100) " +
            "AND recurid IS NULL"
        context.contentResolver.query(
            uri("icalobject", type, name), arrayOf("_id", "summary", "due", "duetimezone"), selection,
            arrayOf(collection.toString()), "CASE WHEN due IS NULL THEN 1 ELSE 0 END, due ASC, _id ASC"
        )?.use { c ->
            buildList {
                while (c.moveToNext() && size < limit) {
                    val title = c.getString(1)?.trim().orEmpty()
                    if (title.isEmpty()) continue
                    val due = if (c.isNull(2)) null else c.getLong(2)
                    add(TaskItem(c.getLong(0), title, due, c.getString(3) == ALL_DAY))
                }
            }
        }.orEmpty()
    }

    /** The phone's synced (not local) calendar accounts, as (type, name). */
    private fun calendarAccounts(): Set<Pair<String, String>> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return emptySet()
        }
        return runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.Calendars.ACCOUNT_NAME),
                null, null, null
            )?.use { c ->
                buildSet {
                    while (c.moveToNext()) {
                        val type = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        if (type != CalendarContract.ACCOUNT_TYPE_LOCAL) add(type to name)
                    }
                }
            }.orEmpty()
        }.getOrDefault(emptySet())
    }

    private fun uri(path: String, type: String, name: String): Uri =
        Uri.parse("content://$AUTHORITY/$path").buildUpon()
            .appendQueryParameter("caller_is_syncadapter", "true")
            .appendQueryParameter("account_name", name)
            .appendQueryParameter("account_type", type)
            .build()

    private companion object {
        const val TAG = "OpenMemoTasks"
        const val PACKAGE = "at.techbee.jtx"
        const val AUTHORITY = "at.techbee.jtx.provider"
        /** jtx Board's due time zone for a due date without a time. */
        const val ALL_DAY = "ALLDAY"
    }
}

/** A jtx Board list as OpenMemo saves it: account type, account name and collection id. */
internal fun jtxListKey(accountType: String, accountName: String, collectionId: Long): String =
    listOf(accountType, accountName, collectionId.toString()).joinToString("\n")

internal fun parseJtxListKey(key: String): Triple<String, String, Long>? {
    val parts = key.split("\n")
    if (parts.size != 3) return null
    val id = parts[2].toLongOrNull() ?: return null
    return Triple(parts[0], parts[1], id)
}
