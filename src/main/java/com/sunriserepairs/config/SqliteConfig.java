package com.sunriserepairs.config;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SqliteConfig {

    public SqliteConfig(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode=WAL;");
            statement.execute("PRAGMA synchronous=NORMAL;");
            statement.execute("PRAGMA busy_timeout=10000;");
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to initialize SQLite PRAGMAs", ex);
        }
    }
}
