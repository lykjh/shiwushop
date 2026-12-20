package com.shiwushop.integration;

import com.shiwushop.support.SystemEnvironment;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 仅在测试 MySQL 的固定专用 schema 演练建库与校验失败，不接触现有商城 schema。 */
class FlywayMigrationIT {
    private static final String SCHEMA = "shiwushop_migration_acceptance";
    private final JdbcTemplate server = SystemEnvironment.database();
    private final DriverManagerDataSource schema = new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:24306/" + SCHEMA + "?serverTimezone=Asia/Shanghai",
            System.getProperty("system.datasource.username"), System.getProperty("system.datasource.password"));
    private boolean created;

    @BeforeEach
    void createEmptySchema() {
        // 库已存在则直接失败，禁止覆盖或清理其他进程的现场。
        server.execute("CREATE DATABASE " + SCHEMA + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        created = true;
    }

    @AfterEach
    void removeOwnSchema() {
        if (created)
            server.execute("DROP DATABASE " + SCHEMA);
    }

    Flyway migrations() {
        return Flyway.configure().dataSource(schema).locations("classpath:db/migration").load();
    }

    @Test
    void emptySchemaMigratesCompletelyAndRestartIsIdempotent() {
        var first = migrations().migrate();
        assertTrue(first.migrationsExecuted > 0);
        assertTrue(migrations().validateWithResult().validationSuccessful);
        assertEquals(0, migrations().migrate().migrationsExecuted);
        assertEquals(0, migrations().info().pending().length);
    }

    @Test
    void alteredRecordedChecksumStopsMigration() {
        migrations().migrate();
        assertEquals(1, new JdbcTemplate(schema).update(
                "UPDATE flyway_schema_history SET checksum=123 WHERE installed_rank=1"));
        assertThrows(FlywayException.class, () -> migrations().migrate());
    }

    @Test
    void invalidMigrationNeverReportsSuccessAndBlocksTheNextRun(@TempDir Path directory) throws Exception {
        Path script = directory.resolve("V1__broken.sql");
        Files.writeString(script, "CREATE TABLE first_step(id BIGINT PRIMARY KEY);\nTHIS IS INVALID SQL;\n");
        var broken = Flyway.configure().dataSource(schema)
                .locations("filesystem:" + directory.toAbsolutePath()).load();
        assertThrows(FlywayException.class, broken::migrate);
        assertFalse(broken.validateWithResult().validationSuccessful);
        assertThrows(FlywayException.class, broken::migrate);
    }
}
