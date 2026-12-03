package com.pgsa.trailers.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Year;

@Service
@RequiredArgsConstructor
public class SequenceService {

    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public String generateFormattedSequence(String tableName, String prefix, String year, Integer padLength) {
        String sequenceYear = year == null || year.isBlank() ? String.valueOf(Year.now().getValue()) : year;
        int padding = padLength == null ? 3 : padLength;
        long number = getNextSequenceNumber(tableName, sequenceYear);
        return String.format("%s-%s-%0" + padding + "d", prefix, sequenceYear, number);
    }

    @Transactional
    public String generateFormattedSequence(String tableName, String prefix) {
        return generateFormattedSequence(tableName, prefix, null, 3);
    }

    @Transactional
    public Long getNextSequenceNumber(String tableName, String year) {
        String sequenceYear = year == null || year.isBlank() ? String.valueOf(Year.now().getValue()) : year;
        Long number = jdbcTemplate.queryForObject("""
                INSERT INTO sequence (table_name, "year", next_number, created_at, updated_at)
                VALUES (?, ?, 2, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                ON CONFLICT (table_name, "year") DO UPDATE
                SET next_number = GREATEST(sequence.next_number, 1) + 1,
                    updated_at = CURRENT_TIMESTAMP
                RETURNING next_number - 1
                """, Long.class, tableName, sequenceYear);
        if (number == null) {
            throw new IllegalStateException("Sequence allocation returned no number for " + tableName);
        }
        return number;
    }
}
