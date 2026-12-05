package tachiyomi.data

import app.cash.sqldelight.db.SqlDriver
import data.History
import data.Mangas

/** The manga database with the column adapters the app registers, for any SQLite driver. */
fun mangaDatabase(driver: SqlDriver): Database = Database(
    driver = driver,
    historyAdapter = History.Adapter(
        last_readAdapter = DateColumnAdapter,
    ),
    mangasAdapter = Mangas.Adapter(
        genreAdapter = StringListColumnAdapter,
        update_strategyAdapter = MangaUpdateStrategyColumnAdapter,
    ),
)
