package tachiyomi.data

import app.cash.sqldelight.db.SqlDriver
import dataanime.Animehistory
import dataanime.Animes
import dataanime.Episodes
import tachiyomi.mi.data.AnimeDatabase

/** The anime database with the column adapters the app registers, for any SQLite driver. */
fun animeDatabase(driver: SqlDriver): AnimeDatabase = AnimeDatabase(
    driver = driver,
    animehistoryAdapter = Animehistory.Adapter(
        last_seenAdapter = DateColumnAdapter,
    ),
    animesAdapter = Animes.Adapter(
        genreAdapter = StringListColumnAdapter,
        update_strategyAdapter = AnimeUpdateStrategyColumnAdapter,
        fetch_typeAdapter = FetchTypeColumnAdapter,
        memoAdapter = MemoColumnAdapter,
    ),
    episodesAdapter = Episodes.Adapter(
        memoAdapter = MemoColumnAdapter,
    ),
)
