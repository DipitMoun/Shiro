package tachiyomi.data

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import tachiyomi.data.handlers.anime.AndroidAnimeDatabaseHandler
import tachiyomi.mi.data.AnimeDatabase
import java.io.File
import java.util.Properties

/**
 * Opens the anime database on desktop: same schema, migrations and adapters as Android, through
 * JDBC. [handler] is the same handler class the Android app uses (it only needs a SqlDriver).
 */
class DesktopAnimeDatabase private constructor(val driver: SqlDriver) : AutoCloseable {

    val db: AnimeDatabase = animeDatabase(driver)
    val handler = AndroidAnimeDatabaseHandler(db, driver)

    override fun close() = driver.close()

    companion object {
        fun open(file: File): DesktopAnimeDatabase {
            file.parentFile?.mkdirs()
            return DesktopAnimeDatabase(createDriver("jdbc:sqlite:${file.absolutePath}"))
        }

        fun inMemory(): DesktopAnimeDatabase = DesktopAnimeDatabase(createDriver("jdbc:sqlite::memory:"))

        /** Creates the schema on a new file, migrates an older one, like the Android helper does. */
        private fun createDriver(url: String): SqlDriver {
            val driver = SingleConnectionDriver(url, Properties().apply { put("foreign_keys", "true") })
            val current = driver.executeQuery(
                null,
                "PRAGMA user_version",
                { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getLong(0) ?: 0L else 0L) },
                0,
            ).value
            val target = AnimeDatabase.Schema.version
            if (current == 0L) {
                AnimeDatabase.Schema.create(driver)
                driver.execute(null, "PRAGMA user_version = $target", 0)
            } else if (current < target) {
                AnimeDatabase.Schema.migrate(driver, current, target)
                driver.execute(null, "PRAGMA user_version = $target", 0)
            }
            return driver
        }
    }
}
