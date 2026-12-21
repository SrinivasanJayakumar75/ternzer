package dev.dp.platform.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Cross-replica mutual exclusion backed by PostgreSQL session advisory locks. Each
 * scheduled worker job uses a stable name, so running multiple worker replicas only
 * executes each periodic job on the replica that acquires the lock.
 *
 * <p>A connection is held for the duration of the task. If unlocking fails the physical
 * connection is aborted instead of being returned to the pool with a stale lock.
 */
@Component
public class DistributedLock {

    private static final Logger log = LoggerFactory.getLogger(DistributedLock.class);

    private final DataSource dataSource;

    public DistributedLock(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public boolean runExclusive(String name, Runnable task) {
        return withLock(name, () -> {
            task.run();
            return Boolean.TRUE;
        }).isPresent();
    }

    public <T> Optional<T> withLock(String name, Supplier<T> task) {
        long key = lockKey(name);
        Connection connection;
        try {
            connection = dataSource.getConnection();
        } catch (SQLException e) {
            log.warn("distributed lock '{}' unavailable, skipping run: {}", name, e.getMessage());
            return Optional.empty();
        }

        boolean unlocked = false;
        try {
            try (PreparedStatement lock = connection.prepareStatement("select pg_try_advisory_lock(?)")) {
                lock.setLong(1, key);
                try (ResultSet rs = lock.executeQuery()) {
                    if (!rs.next() || !rs.getBoolean(1)) return Optional.empty();
                }
            }
            return Optional.ofNullable(task.get());
        } catch (SQLException e) {
            log.warn("distributed lock '{}' failed, skipping run: {}", name, e.getMessage());
            return Optional.empty();
        } finally {
            try (PreparedStatement unlock = connection.prepareStatement("select pg_advisory_unlock(?)")) {
                unlock.setLong(1, key);
                try (ResultSet rs = unlock.executeQuery()) {
                    unlocked = rs.next() && rs.getBoolean(1);
                }
            } catch (SQLException e) {
                log.warn("could not release advisory lock '{}': {}", name, e.getMessage());
            }
            try {
                if (unlocked) {
                    connection.close();
                } else {
                    // Never return a connection that may still hold a session advisory lock to the pool.
                    connection.abort(Runnable::run);
                }
            } catch (SQLException e) {
                log.debug("could not close connection for lock '{}': {}", name, e.getMessage());
            }
        }
    }

    /** Stable 64-bit FNV-1a key; Java's String.hashCode is too collision-prone for lock names. */
    static long lockKey(String name) {
        long hash = 0xcbf29ce484222325L;
        for (int i = 0; i < name.length(); i++) {
            hash ^= name.charAt(i);
            hash *= 0x100000001b3L;
        }
        return hash;
    }
}
