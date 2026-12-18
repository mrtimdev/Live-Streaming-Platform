package com.company.livestream;

import com.company.livestream.stream.StreamDtos;
import com.company.livestream.stream.StreamService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.fail;

/** Opt in only alongside the isolated MediaMTX and Android publisher loopback harness. */
@EnabledIfEnvironmentVariable(named = "LP_MEDIA_LOOPBACK", matches = "1")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
        "server.address=127.0.0.1", "server.port=18081",
        "app.mediamtx.rtmp-public-url=${LP_RTMP_URL:rtmp://127.0.0.1:19359/live}",
        "app.mediamtx.api-url=http://127.0.0.1:19997",
        "app.mediamtx.monitor-interval-ms=1000"
})
@ActiveProfiles("test")
class MobileLoopbackTest {
    @MockitoBean(answers = org.mockito.Answers.RETURNS_DEEP_STUBS)
    StringRedisTemplate redis;

    @Test
    void receivesLiveHlsFromMobilePublisher(@Autowired StreamService streams) throws Exception {
        streams.createStream(new StreamDtos.CreateStreamRequest("Loopback", null, null, "mobile-test", null), "admin");
        System.out.println("READY_FOR_MOBILE_PUBLISHER");
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(
                "http://127.0.0.1:18888/live/mobile-test/index.m3u8")).timeout(Duration.ofSeconds(25)).build();
        long deadline = System.nanoTime() + 90_000_000_000L;
        while (System.nanoTime() < deadline) {
            Thread.sleep(1000);
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200 && response.body().startsWith("#EXTM3U")) {
                Thread.sleep(Long.getLong("mobile.loopback.holdMs", 5000L));
                return;
            }
        }
        fail("No HLS manifest received");
    }
}
