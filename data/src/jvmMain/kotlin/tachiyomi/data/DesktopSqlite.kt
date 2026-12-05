package tachiyomi.data

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import java.util.Properties

/** Opens a JDBC SQLite driver; creates the schema on a new file, migrates an older one, like the Android helper. */
internal fun openSqlite(url: String, schema: SqlSchema<QueryResult.Value<Unit>>): SqlDriver {
    val driver = SingleConnectionDriver(url, Properties().apply { put("foreign_keys", "true") })
    val current = driver.executeQuery(
        null,
        "PRAGMA user_version",
        { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getLong(0) ?: 0L else 0L) },
        0,
    ).value
    val target = schema.version
    if (current == 0L) {
        schema.create(driver)
        driver.execute(null, "PRAGMA user_version = $target", 0)
    } else if (current < target) {
        schema.migrate(driver, current, target)
        driver.execute(null, "PRAGMA user_version = $target", 0)
    }
    return driver
}
