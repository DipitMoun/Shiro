package tachiyomi.data

import app.cash.sqldelight.db.SqlDriver
import tachiyomi.data.handlers.anime.AndroidAnimeDatabaseHandler
import tachiyomi.mi.data.AnimeDatabase
import java.io.File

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
            return DesktopAnimeDatabase(openSqlite("jdbc:sqlite:${file.absolutePath}", AnimeDatabase.Schema))
        }

        fun inMemory(): DesktopAnimeDatabase = DesktopAnimeDatabase(openSqlite("jdbc:sqlite::memory:", AnimeDatabase.Schema))
    }
}
