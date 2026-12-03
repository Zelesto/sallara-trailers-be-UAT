package com.pgsa.trailers;

import com.pgsa.trailers.service.SequenceService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TrailersApplicationTests {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SequenceService sequenceService = new SequenceService(jdbc);

    @Test
    void formatsAllocatedNumberWithRequestedPrefix() {
        when(jdbc.queryForObject(anyString(), eq(Long.class), eq("load"), eq("2026"))).thenReturn(15L);
        assertEquals("LOAD-2026-000015", sequenceService.generateFormattedSequence("load", "LOAD", "2026", 6));
        verify(jdbc).queryForObject(contains("ON CONFLICT"), eq(Long.class), eq("load"), eq("2026"));
    }

    @Test
    void databaseFailuresAreNotConvertedToTimestampNumbers() {
        when(jdbc.queryForObject(anyString(), eq(Long.class), eq("pod"), eq("2026")))
                .thenThrow(new DataAccessResourceFailureException("database unavailable"));
        assertThrows(DataAccessResourceFailureException.class,
                () -> sequenceService.generateFormattedSequence("pod", "POD", "2026", 3));
    }
}
