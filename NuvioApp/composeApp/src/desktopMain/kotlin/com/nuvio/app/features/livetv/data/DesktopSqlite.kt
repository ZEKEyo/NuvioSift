package com.nuvio.app.features.livetv.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_CREATE
import androidx.sqlite.driver.bundled.SQLITE_OPEN_FULLMUTEX
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READWRITE
import com.nuvio.app.core.storage.DesktopStorage
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Where Live TV keeps its files on the PC: `%APPDATA%\Nuvio Sift\livetv`. */
internal object DesktopLiveTvPaths {
    val base: Path by lazy { DesktopStorage.rootDir.resolve(DesktopStorage.LIVE_TV_FOLDER).also { Files.createDirectories(it) } }

    fun directory(name: String): Path {
        requireComponent(name)
        return base.resolve(name).also { Files.createDirectories(it) }
    }

    fun file(directory: String, name: String): Path {
        requireComponent(name)
        return directory(directory).resolve(name)
    }

    fun database(name: String): Path {
        requireComponent(name)
        return base.resolve(name)
    }

    private fun requireComponent(value: String) {
        require(value.isNotBlank() && value != "." && value != ".." && '/' !in value && '\\' !in value)
    }
}

/**
 * The same small SQLite layer the iPhone app uses (IosSqlite.kt), on the bundled SQLite driver, so the
 * guide and On Demand stores share their SQL. Each access opens its own connection; WAL lets a guide
 * being read and a guide being written overlap.
 */
internal class DesktopSqliteDatabase(private val path: Path) {
    constructor(fileName: String) : this(DesktopLiveTvPaths.database(fileName))

    private val initializationLock = ReentrantLock()
    private var initialized = false

    fun <T> access(block: (DesktopSqliteSession) -> T): T {
        initialize()
        return open().use { connection ->
            val session = DesktopSqliteSession(connection)
            session.exec("PRAGMA synchronous=NORMAL")
            session.exec("PRAGMA busy_timeout=5000")
            block(session)
        }
    }

    private fun initialize() = initializationLock.withLock {
        if (initialized) return
        open().use { connection ->
            val session = DesktopSqliteSession(connection)
            session.exec("PRAGMA busy_timeout=5000")
            session.exec("PRAGMA journal_mode=WAL")
        }
        initialized = true
    }

    private fun open(): SQLiteConnection {
        Files.createDirectories(path.toAbsolutePath().parent)
        return driver.open(path.toString(), SQLITE_OPEN_READWRITE or SQLITE_OPEN_CREATE or SQLITE_OPEN_FULLMUTEX)
    }

    private companion object {
        val driver by lazy { BundledSQLiteDriver() }
    }
}

internal class DesktopSqliteSession(private val db: SQLiteConnection) {
    fun exec(sql: String) = withStatement(sql) { it.drain() }

    fun execute(sql: String, args: List<Any?> = emptyList()): Int {
        withStatement(sql) { statement ->
            statement.bindAll(args)
            statement.run()
        }
        return changes()
    }

    fun lastInsertRowId(): Long = scalar("SELECT last_insert_rowid()")

    fun changes(): Int = scalar("SELECT changes()").toInt()

    private fun scalar(sql: String): Long = withStatement(sql) { it.firstLong() }

    fun <T> query(sql: String, args: List<Any?> = emptyList(), row: (DesktopSqliteRow) -> T): List<T> {
        val rows = ArrayList<T>()
        forEachRow(sql, args) { rows.add(row(it)) }
        return rows
    }

    fun forEachRow(sql: String, args: List<Any?>, consume: (DesktopSqliteRow) -> Unit) {
        withStatement(sql) { statement ->
            statement.bindAll(args)
            statement.forEachRow(consume)
        }
    }

    fun <T> transaction(block: () -> T): T {
        exec("BEGIN IMMEDIATE")
        return try {
            val result = block()
            exec("COMMIT")
            result
        } catch (error: Throwable) {
            runCatching { exec("ROLLBACK") }
            throw error
        }
    }

    fun <T> withStatement(sql: String, block: (DesktopSqliteStatement) -> T): T =
        db.prepare(sql).use { block(DesktopSqliteStatement(it)) }
}

internal class DesktopSqliteStatement(private val statement: SQLiteStatement) {
    fun bindAll(values: List<Any?>) {
        values.forEachIndexed { index, value -> bind(index + 1, value) }
    }

    fun bind(index: Int, value: Any?) {
        when (value) {
            null -> statement.bindNull(index)
            is String -> statement.bindText(index, value)
            is Boolean -> statement.bindLong(index, if (value) 1L else 0L)
            is Float -> statement.bindDouble(index, value.toDouble())
            is Double -> statement.bindDouble(index, value)
            is Number -> statement.bindLong(index, value.toLong())
            else -> error("Unsupported SQLite value: ${value::class.simpleName}")
        }
    }

    fun run() {
        statement.step()
    }

    fun drain() {
        while (statement.step()) Unit
    }

    fun firstLong(): Long = if (statement.step()) statement.getLong(0) else 0L

    fun forEachRow(consume: (DesktopSqliteRow) -> Unit) {
        val row = DesktopSqliteRow(statement)
        while (statement.step()) consume(row)
    }

    fun reset() {
        statement.reset()
        statement.clearBindings()
    }
}

internal class DesktopSqliteRow(private val statement: SQLiteStatement) {
    val columnCount: Int get() = statement.getColumnCount()

    fun index(name: String): Int = (0 until columnCount).firstOrNull { statement.getColumnName(it) == name } ?: -1

    fun isNull(index: Int): Boolean = statement.isNull(index)
    fun string(index: Int): String? = if (isNull(index)) null else statement.getText(index)
    fun string(name: String): String? = string(index(name))
    fun long(index: Int): Long = statement.getLong(index)
    fun long(name: String): Long = long(index(name))
    fun int(index: Int): Int = statement.getLong(index).toInt()
    fun int(name: String): Int = int(index(name))
    fun double(index: Int): Double = statement.getDouble(index)
    fun double(name: String): Double = double(index(name))
}
