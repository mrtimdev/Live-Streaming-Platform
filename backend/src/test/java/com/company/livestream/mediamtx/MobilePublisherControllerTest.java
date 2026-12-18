package com.company.livestream.mediamtx;

import com.company.livestream.security.MobilePublishCredentials;
import com.company.livestream.stream.LiveStream;
import com.company.livestream.stream.StreamService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class MobilePublisherControllerTest {
    @Test
    void audioAloneCannotConfirmLiveVideo() {
        var streams = mock(StreamService.class);
        var stream = mock(LiveStream.class);
        when(streams.findStreamByIdOrStreamId("stage")).thenReturn(stream);
        when(stream.getStreamId()).thenReturn("stage");
        when(stream.getStreamKeyHash()).thenReturn("hash");
        var credentials = mock(MobilePublishCredentials.class);
        when(credentials.matches("test", "whip", "stage", "hash")).thenReturn(true);
        var media = mock(MediaMtxClient.class);
        var controller = new MobilePublisherController(streams, null, null, credentials, null,
                media, mock(StreamControlService.class));
        when(media.listPaths()).thenReturn(Optional.of(List.of(path(List.of("Opus")))))
                .thenReturn(Optional.of(List.of(path(List.of("H264", "Opus")))));
        assertEquals(HttpStatus.CONFLICT, controller.readiness("stage", "program", "whip", "Bearer test").getStatusCode());
        var ready = controller.readiness("stage", "program", "whip", "Bearer test");
        assertEquals(HttpStatus.OK, ready.getStatusCode());
        assertEquals("900", ready.getHeaders().getFirst("X-Ingest-Bytes"));
    }

    private MediaMtxPathResponse.PathItem path(List<String> tracks) {
        return new MediaMtxPathResponse.PathItem("live/stage", true, null, 900, 0, null, tracks, List.of());
    }
}
