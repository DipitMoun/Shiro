package shiro.library

import app.cash.sqldelight.Query
import app.cash.sqldelight.driver.jdbc.JdbcDriver
import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties
import java.util.concurrent.locks.ReentrantLock

/**
 * One SQLite connection for the whole app, used by one thread at a time.
 *
 * sqldelight 2.0.2's JdbcSqliteDriver opens a connection per transaction on a file database and
 * never closes it: handles pile up and, on Windows, the file stays locked after close().
 *
 * JdbcDriver asks for the connection for a statement run outside a transaction and for an outer
 * transaction (nested ones reuse it), and gives it back when that statement ends or that outer
 * transaction commits or rolls back. The lock is held for exactly that span.
 */
internal class SingleConnectionDriver(url: String, properties: Properties) : JdbcDriver() {

    private val connection: Connection = DriverManager.getConnection(url, properties)
    private val lock = ReentrantLock()
    private val listeners = LinkedHashMap<String, MutableSet<Query.Listener>>()

    override fun getConnection(): Connection {
        lock.lock()
        return connection
    }

    override fun closeConnection(connection: Connection) {
        lock.unlock()
    }

    override fun addListener(vararg queryKeys: String, listener: Query.Listener) {
        synchronized(listeners) {
            queryKeys.forEach { listeners.getOrPut(it) { LinkedHashSet() }.add(listener) }
        }
    }

    override fun removeListener(vararg queryKeys: String, listener: Query.Listener) {
        synchronized(listeners) {
            queryKeys.forEach { listeners[it]?.remove(listener) }
        }
    }

    override fun notifyListeners(vararg queryKeys: String) {
        val toNotify = LinkedHashSet<Query.Listener>()
        synchronized(listeners) {
            queryKeys.forEach { listeners[it]?.let(toNotify::addAll) }
        }
        toNotify.forEach(Query.Listener::queryResultsChanged)
    }

    override fun close() {
        lock.lock()
        try {
            connection.close()
        } finally {
            lock.unlock()
        }
    }
}
