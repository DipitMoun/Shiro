package tachiyomi.data

import app.cash.sqldelight.db.SqlDriver
import tachiyomi.data.handlers.manga.AndroidMangaDatabaseHandler
import java.io.File

/** The manga database on desktop: same schema, migrations, adapters and handler as Android. */
class DesktopMangaDatabase private constructor(val driver: SqlDriver) : AutoCloseable {

    val db: Database = mangaDatabase(driver)
    val handler = AndroidMangaDatabaseHandler(db, driver)

    override fun close() = driver.close()

    companion object {
        fun open(file: File): DesktopMangaDatabase {
            file.parentFile?.mkdirs()
            return DesktopMangaDatabase(openSqlite("jdbc:sqlite:${file.absolutePath}", Database.Schema))
        }

        fun inMemory(): DesktopMangaDatabase = DesktopMangaDatabase(openSqlite("jdbc:sqlite::memory:", Database.Schema))
    }
}
