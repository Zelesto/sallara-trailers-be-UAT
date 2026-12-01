package com.pgsa.trailers.service;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class StandaloneIncidentMigrationTest {

    @Test
    void allowsStandaloneIncidentsLinkedToDriverAndVehicle() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:standalone_incidents;DB_CLOSE_DELAY=-1");

        try (Connection connection = dataSource.getConnection()) {
            connection.createStatement().execute("CREATE TABLE driver (id BIGINT PRIMARY KEY)");
            connection.createStatement().execute("CREATE TABLE vehicle (id BIGINT PRIMARY KEY)");
            connection.createStatement().execute(
                    "CREATE TABLE incidents (id BIGINT PRIMARY KEY, trip_id BIGINT NOT NULL, reported_at TIMESTAMP)");
            applyMigration(connection);
            connection.createStatement().execute("INSERT INTO driver (id) VALUES (10)");
            connection.createStatement().execute("INSERT INTO vehicle (id) VALUES (20)");
            connection.createStatement().execute(
                    "INSERT INTO incidents (id, trip_id, driver_id, vehicle_id) VALUES (1, NULL, 10, 20)");

            var result = connection.createStatement().executeQuery(
                    "SELECT trip_id, driver_id, vehicle_id FROM incidents WHERE id = 1");
            result.next();
            assertNull(result.getObject("trip_id"));
            assertEquals(10L, result.getLong("driver_id"));
            assertEquals(20L, result.getLong("vehicle_id"));
        }
    }

    private void applyMigration(Connection connection) throws IOException, SQLException {
        try (InputStream stream = getClass().getClassLoader()
                .getResourceAsStream("db/migration/V7__standalone_driver_incidents.sql")) {
            if (stream == null) {
                throw new IOException("Standalone incident migration not found");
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
