package tachiyomi.data

/** What the SQLite driver throws when a statement fails (constraint, I/O...). */
expect open class DatabaseException : Exception
