package com.fileark.storage;

import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;

/** SQLite 连接源（WAL + 外键约束 + busy_timeout） */
public final class Database implements AutoCloseable {

    private final SQLiteDataSource dataSource;

    public Database(Path dbFile) {
        try {
            Files.createDirectories(dbFile.toAbsolutePath().getParent());
        } catch (IOException e) {
            throw new IllegalStateException("无法创建数据目录: " + dbFile.getParent(), e);
        }
        SQLiteConfig config = new SQLiteConfig();
        config.setBusyTimeout(5000);
        config.enforceForeignKeys(true);
        config.setJournalMode(SQLiteConfig.JournalMode.WAL);
        dataSource = new SQLiteDataSource(config);
        dataSource.setUrl("jdbc:sqlite:" + dbFile.toAbsolutePath());
        try (Connection conn = dataSource.getConnection();
             var st = conn.createStatement()) {
            st.execute("PRAGMA busy_timeout=5000");
            st.execute("PRAGMA journal_mode=WAL");
            st.execute("PRAGMA foreign_keys=ON");
        } catch (SQLException e) {
            throw new IllegalStateException("初始化 SQLite 连接失败: " + dbFile, e);
        }
    }

    public Connection open() throws SQLException {
        Connection conn = dataSource.getConnection();
        try (var st = conn.createStatement()) {
            st.execute("PRAGMA busy_timeout=5000");
            st.execute("PRAGMA foreign_keys=ON");
        } catch (SQLException e) {
            try {
                conn.close();
            } catch (SQLException suppressed) {
                e.addSuppressed(suppressed);
            }
            throw e;
        }
        return conn;
    }

    @Override
    public void close() {
    }
}
