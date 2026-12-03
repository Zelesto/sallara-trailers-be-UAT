package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.DebriefRequestDTO;
import com.pgsa.trailers.entity.ops.Pod;
import com.pgsa.trailers.repository.PodRepository;
import com.pgsa.trailers.repository.TripRepository;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MobilePodSyncTest {
    private final PodRepository pods = mock(PodRepository.class);
    private final TripRepository trips = mock(TripRepository.class);
    private final SupabaseStorageService storage = mock(SupabaseStorageService.class);
    private final FileConversionService conversion = mock(FileConversionService.class);
    private final SequenceService sequence = mock(SequenceService.class);
    private final PodService service = new PodService(pods, trips, storage, conversion, sequence);

    @Test
    void storageFailureIsNotReportedAsSuccessfulScan() {
        when(trips.existsById(1L)).thenReturn(true);
        when(sequence.generateFormattedSequence("pod", "POD")).thenReturn("POD-1");
        when(pods.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(storage.uploadAndConvertFile(any(), anyString(), eq(conversion)))
                .thenThrow(new IllegalStateException("Storage unavailable"));
        MockMultipartFile file = new MockMultipartFile("file", "pod.jpg", "image/jpeg", new byte[]{1});

        assertThrows(RuntimeException.class,
                () -> service.scanPod(1L, "Driver", "2026-01-01", "Customer", null, file));
    }

    @Test
    void debriefVerificationRequiresAFileAndRecordsVerifier() {
        Pod pod = new Pod();
        when(pods.findById(1L)).thenReturn(Optional.of(pod));
        when(pods.save(pod)).thenReturn(pod);
        DebriefRequestDTO request = new DebriefRequestDTO();
        request.setStatus("VERIFIED");
        assertThrows(IllegalStateException.class, () -> service.debriefPod(1L, request));
        pod.setFileUrl("https://example.test/pod.pdf");
        service.debriefPod(1L, request);
        assertNotNull(pod.getVerifiedBy());
        assertNotNull(pod.getVerifiedAt());
    }
}
