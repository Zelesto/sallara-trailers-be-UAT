package com.pgsa.trailers.service;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertThrows;

class DriverMobileMigrationTest {

    @Test
    void driverMobileMigrationsCreateTablesAndUniqueActionKeys() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:driver_mobile_migrations;DB_CLOSE_DELAY=-1");

        try (Connection connection = dataSource.getConnection()) {
            connection.createStatement().execute("CREATE TABLE driver (id BIGINT PRIMARY KEY)");
            connection.createStatement().execute("CREATE TABLE trip (id BIGINT PRIMARY KEY)");
            applyMigration(connection, "V3__driver_mobile_action_receipts.sql");
            applyMigration(connection, "V4__driver_mobile_workflows.sql");
            connection.createStatement().execute("INSERT INTO driver (id) VALUES (1)");
            connection.createStatement().execute(
                    "INSERT INTO driver_mobile_action_receipts (driver_id, client_action_id, action_type, response_json) " +
                            "VALUES (1, 'e75f95c8-a61a-46f8-b203-7245c93d81f7', 'PUNCH', '{}')");

            assertThrows(SQLException.class, () -> connection.createStatement().execute(
                    "INSERT INTO driver_mobile_action_receipts (driver_id, client_action_id, action_type, response_json) " +
                            "VALUES (1, 'e75f95c8-a61a-46f8-b203-7245c93d81f7', 'PUNCH', '{}')"));
        }
    }

    private void applyMigration(Connection connection, String filename) throws IOException, SQLException {
        String path = "db/migration/" + filename;
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(path)) {
            if (stream == null) {
                throw new IOException("Migration resource not found: " + path);
            }
            String sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            for (String statement : sql.split(";")) {
                if (!statement.isBlank()) {
                    connection.createStatement().execute(statement);
                }
            }
        }
    }
}
