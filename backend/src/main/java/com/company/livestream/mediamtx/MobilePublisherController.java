package com.company.livestream.mediamtx;

import com.company.livestream.common.ApiResponse;
import com.company.livestream.exception.ResourceNotFoundException;
import com.company.livestream.security.MobilePublishCredentials;
import com.company.livestream.stream.*;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
public class MobilePublisherController {
    private final MediaMtxClient media;
    private final StreamControlService controls;
    private final StreamService streams;
    private final StreamCameraRepository cameras;
    private final StreamMapper mapper;
    private final MobilePublishCredentials credentials;
    private final BrowserBroadcastController proxy;

    public MobilePublisherController(StreamService streams, StreamCameraRepository cameras, StreamMapper mapper,
                                     MobilePublishCredentials credentials, BrowserBroadcastController proxy,
                                     MediaMtxClient media, StreamControlService controls) {
        this.media = media;
        this.controls = controls;
        this.streams = streams;
        this.cameras = cameras;
        this.mapper = mapper;
        this.credentials = credentials;
        this.proxy = proxy;
    }

    public record Setup(String rtmpUrl, String streamKey, String whipPath, String whipBearerToken) {}
    private record Feed(String streamId, String path, String hash, String resource) {}

    private Feed feed(String id, String angle) {
        LiveStream stream = streams.findStreamByIdOrStreamId(id);
        String streamId = stream.getStreamId();
        String base = "/api/mobile-whip/" + streamId + "/";
        if ("program".equals(angle)) {
            return new Feed(streamId, streamId, stream.getStreamKeyHash(), base + "program");
        }
        StreamCamera camera = cameras.findByStreamIdAndId(stream.getId(), angle)
                .orElseThrow(() -> new ResourceNotFoundException("Camera not found"));
        return new Feed(streamId, streamId + "/" + camera.getId(), camera.getStreamKeyHash(), base + camera.getId());
    }

    // SecurityConfig restricts /api/streams/** to administrators.
    @PostMapping("/api/streams/{id}/mobile-publisher/{angle}")
    public ResponseEntity<ApiResponse<Setup>> pair(@PathVariable String id, @PathVariable String angle) {
        Feed feed = feed(id, angle);
        String key = feed.path() + "?user=mobile&pass=" + credentials.issue("rtmp", feed.path(), feed.hash());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(
                new Setup(mapper.getRtmpPublicUrl(), key, feed.resource(),
                        credentials.issue("whip", feed.path(), feed.hash()))));
    }

    // WHIP clients carry only a feed-specific bearer. Never grant this token dashboard access.
    private Feed authorize(String id, String angle, String header, String protocol) {
        if (header == null || !header.startsWith("Bearer ")) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        Feed feed = feed(id, angle);
        if (!credentials.matches(header.substring(7), protocol, feed.path(), feed.hash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return feed;
    }

    // MediaMTX may acknowledge RTMP publish before it authorizes the first media packets.
    @GetMapping("/api/mobile-ready/{id}/{angle}/{protocol:rtmp|whip}")
    public ResponseEntity<Void> readiness(@PathVariable String id, @PathVariable String angle,
            @PathVariable String protocol, @RequestHeader(value = "Authorization", required = false) String header) {
        Feed feed = authorize(id, angle, header, protocol);
        if (controls.isLocked(feed.streamId())) throw new ResponseStatusException(HttpStatus.LOCKED);
        var paths = media.listPaths().orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        var active = paths.stream().filter(item -> ("live/" + feed.path()).equals(item.name()) && item.ready())
                .findFirst();
        if (active.isEmpty()) return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
        var tracks = active.get().tracks();
        if (tracks == null || tracks.stream().noneMatch(t -> "H264".equalsIgnoreCase(t) || "H265".equalsIgnoreCase(t))) {
            return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore()).build();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("X-Ingest-Bytes", Long.toString(active.get().bytesReceived())).build();
    }

    @PostMapping(value = "/api/mobile-whip/{id}/{angle}", consumes = "application/sdp")
    public ResponseEntity<String> publish(@PathVariable String id, @PathVariable String angle,
            @RequestHeader(value = "Authorization", required = false) String header, @RequestBody String offer) {
        Feed feed = authorize(id, angle, header, "whip");
        return proxy.publish(feed.streamId(), feed.path(), feed.resource(), offer);
    }

    @DeleteMapping("/api/mobile-whip/{id}/{angle}/{session}")
    public ResponseEntity<Void> stop(@PathVariable String id, @PathVariable String angle,
            @RequestHeader(value = "Authorization", required = false) String header, @PathVariable UUID session) {
        return proxy.closeSession(authorize(id, angle, header, "whip").path(), session);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Void> handleError(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).build();
    }
}
