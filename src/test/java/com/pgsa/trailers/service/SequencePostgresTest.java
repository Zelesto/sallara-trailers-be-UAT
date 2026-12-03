package com.pgsa.trailers.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;

@EnabledIfEnvironmentVariable(named = "SEQUENCE_TEST_URL", matches = ".+")
class SequencePostgresTest {
    @Test
    void allocatesDistinctNumbersAcrossConcurrentConnections() throws Exception {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(System.getenv("SEQUENCE_TEST_URL"),
                "seq_test", "");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        SequenceService service = new SequenceService(jdbc);
        String name = "test_" + UUID.randomUUID().toString().replace("-", "");
        var executor = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Long>> requests = new ArrayList<>();
            for (int i = 0; i < 80; i++) {
                requests.add(() -> service.getNextSequenceNumber(name, "2026"));
            }
            var results = executor.invokeAll(requests);
            var numbers = new HashSet<Long>();
            for (var result : results) {
                numbers.add(result.get());
            }
            assertEquals(80, numbers.size());
            assertEquals(1L, numbers.stream().min(Long::compareTo).orElseThrow());
            assertEquals(80L, numbers.stream().max(Long::compareTo).orElseThrow());
        } finally {
            executor.shutdownNow();
            jdbc.update("DELETE FROM sequence WHERE table_name = ? AND \"year\" = ?", name, "2026");
        }
    }
}
