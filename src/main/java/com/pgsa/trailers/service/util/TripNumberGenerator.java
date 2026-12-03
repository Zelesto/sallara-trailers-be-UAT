package com.pgsa.trailers.service.util;

import com.pgsa.trailers.service.SequenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TripNumberGenerator {
    private final SequenceService sequenceService;

    public String generate() {
        return sequenceService.generateFormattedSequence("trip", "TRP", null, 6);
    }
}
