package com.hisabbondhu.app.data.local

import android.content.Context
import com.hisabbondhu.app.data.prefs.BookSlot
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The database of each book. Once opened it stays open: a screen or a save that is just ending may still use it. */
class BookDatabases(private val context: Context) {
    private val open = ConcurrentHashMap<String, AppDatabase>()

    operator fun get(file: String): AppDatabase = open.getOrPut(file) { AppDatabase.build(context, file) }

    /** Removes everything in it now; the empty file goes at a later start ([removeUnused]). */
    suspend fun clear(file: String) = withContext(Dispatchers.IO) { get(file).clearAllTables() }

    /** Files of books that are no longer on this phone. [inUse] is read after the files, so a book made meanwhile is safe. */
    suspend fun removeUnused(inUse: suspend () -> Set<String>) = withContext(Dispatchers.IO) {
        val files = context.databaseList().filter { BOOK_FILE.matches(it) }
        val keep = inUse()
        files.filter { it !in keep && !open.containsKey(it) }.forEach { context.deleteDatabase(it) }
    }

    private companion object {
        val BOOK_FILE = Regex("hisabbondhu-.+\\.db")
    }
}
