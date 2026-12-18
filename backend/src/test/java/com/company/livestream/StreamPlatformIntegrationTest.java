package com.company.livestream;

import com.company.livestream.common.Constants;
import com.company.livestream.stream.StreamDtos;
import com.company.livestream.user.User;
import com.company.livestream.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StreamPlatformIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @MockitoBean
    private com.company.livestream.mediamtx.MediaMtxClient mediaMtxClient;

    private String adminToken;
    private String regularUserToken;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() throws Exception {
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        ZSetOperations<String, String> zSetOps = mock(ZSetOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOps);
        when(zSetOps.add(anyString(), anyString(), anyDouble())).thenReturn(true);
        when(zSetOps.zCard(anyString())).thenReturn(1L);
        when(redisTemplate.expire(anyString(), any())).thenReturn(true);

        if (!userRepository.existsByUsername("regular_user")) {
            User user = new User();
            user.setUsername("regular_user");
            user.setPassword(passwordEncoder.encode("userpass123"));
            user.setEmail("user@livestream.local");
            user.setRole(Constants.ROLE_USER);
            user.setStatus(Constants.USER_STATUS_ACTIVE);
            userRepository.save(user);
        }

        adminToken = loginAndGetToken("admin", "admin123");
        regularUserToken = loginAndGetToken("regular_user", "userpass123");
    }

    private String loginAndGetToken(String username, String password) throws Exception {
        String body = objectMapper.writeValueAsString(new com.company.livestream.auth.LoginRequest(username, password));
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        return root.path("data").path("accessToken").asText();
    }

    @Test
    void unauthorizedAndInvalidTokenAreRejected() throws Exception {
        mockMvc.perform(get("/api/streams"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/streams")
                        .header("Authorization", "Bearer invalid.jwt.token"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/streams")
                        .header("Authorization", "Bearer " + regularUserToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void createStreamDuplicateAndObsAuthFlow() throws Exception {
        StreamDtos.CreateStreamRequest createReq = new StreamDtos.CreateStreamRequest(
                "Keynote Broadcast",
                "Annual engineering keynote",
                null,
                "keynote-2026",
                null
        );

        MvcResult createResult = mockMvc.perform(post("/api/streams")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.stream.streamId").value("keynote-2026"))
                .andExpect(jsonPath("$.data.streamKey").isNotEmpty())
                .andExpect(jsonPath("$.data.obsStreamKey").isNotEmpty())
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(createResult.getResponse().getContentAsString());
        String rawKey = createdJson.path("data").path("streamKey").asText();

        // Duplicate streamId rejected
        mockMvc.perform(post("/api/streams")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isBadRequest());

        // Ordinary listing must NOT expose streamKey
        mockMvc.perform(get("/api/streams/keynote-2026")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.streamKey").doesNotExist())
                .andExpect(jsonPath("$.data.streamKeyHash").doesNotExist());

        // Valid OBS publish key accepted
        String validPublishAuth = """
                {"user":"publisher","password":"%s","ip":"172.18.0.5","action":"publish","path":"live/keynote-2026","protocol":"rtmp","id":"1","query":""}
                """.formatted(rawKey);
        mockMvc.perform(post("/api/internal/mediamtx/auth")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPublishAuth))
                .andExpect(status().isOk());

        // Invalid OBS publish key rejected
        String invalidPublishAuth = """
                {"user":"publisher","password":"wrong-secret","ip":"172.18.0.5","action":"publish","path":"live/keynote-2026","protocol":"rtmp","id":"2","query":""}
                """;
        mockMvc.perform(post("/api/internal/mediamtx/auth")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPublishAuth))
                .andExpect(status().isUnauthorized());

        // Public read allowed without credentials
        String publicReadAuth = """
                {"user":"","password":"","ip":"203.0.113.10","action":"read","path":"live/keynote-2026","protocol":"hls","id":"3","query":""}
                """;
        mockMvc.perform(post("/api/internal/mediamtx/auth")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(publicReadAuth))
                .andExpect(status().isOk());

        // Anonymous viewers use the website origin for video, including over HTTPS.
        mockMvc.perform(get("/api/public/streams/keynote-2026"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hlsUrl").value("/hls/live/keynote-2026/index.m3u8"))
                .andExpect(jsonPath("$.data.views.program.hlsUrl").value("/hls/live/keynote-2026/index.m3u8"))
                .andExpect(jsonPath("$.data.streamKey").doesNotExist());

        // Viewer heartbeat works
        mockMvc.perform(post("/api/public/streams/keynote-2026/heartbeat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\":\"viewer-abc-123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeViewers").value(1));

        // Cleanup
        mockMvc.perform(delete("/api/streams/keynote-2026")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        assertThat(rawKey).isNotBlank();
    }

    @Test
    void streamControlsRequireAdmin() throws Exception {
        for (String endpoint : new String[]{"health", "disconnect"}) {
            var anonymous = endpoint.equals("health") ? get("/api/streams/test/control/health")
                    : post("/api/streams/test/control/disconnect").contentType(MediaType.APPLICATION_JSON).content("{\"sourceId\":\"test\"}");
            mockMvc.perform(anonymous).andExpect(status().isUnauthorized());
            mockMvc.perform(anonymous.header("Authorization", "Bearer " + regularUserToken))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void schedulePersistsAsAnInstantAndCanBeUpdatedOrCleared() throws Exception {
        String path = "/api/streams/scheduled-test";
        mockMvc.perform(post("/api/streams").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Scheduled\",\"streamId\":\"scheduled-test\",\"scheduledStartAt\":\"2027-01-01T19:00:00+07:00\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.stream.scheduledStartAt").value("2027-01-01T12:00:00Z"));
        mockMvc.perform(get("/api/public/streams/scheduled-test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scheduledStartAt").value("2027-01-01T12:00:00Z"))
                .andExpect(jsonPath("$.data.status").value("OFFLINE"));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path)
                .header("Authorization", "Bearer " + adminToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Scheduled\",\"scheduledStartAt\":\"2027-01-02T12:00:00Z\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scheduledStartAt").value("2027-01-02T12:00:00Z"));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path)
                .header("Authorization", "Bearer " + adminToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Scheduled\",\"scheduledStartAt\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scheduledStartAt").isEmpty());
        mockMvc.perform(delete(path).header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
    }

    @Test
    void unknownStreamReturns404() throws Exception {
        mockMvc.perform(get("/api/public/streams/non-existent-stream"))
                .andExpect(status().isNotFound());
    }

    @Test
    void mobilePairingScopesCredentialsAndFollowsKeyRotation() throws Exception {
        String admin = "Bearer " + adminToken;
        String base = "/api/streams/mobile-stage";
        mockMvc.perform(post("/api/streams").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Mobile stage\",\"streamId\":\"mobile-stage\"}"))
                .andExpect(status().isCreated());
        var added = mockMvc.perform(post(base + "/cameras").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"label\":\"Side\"}"))
                .andExpect(status().isCreated()).andReturn();
        String angle = objectMapper.readTree(added.getResponse().getContentAsString()).at("/data/cameraId").asText();
        String pair = base + "/mobile-publisher/" + angle;
        mockMvc.perform(post(pair).header("Authorization", "Bearer " + regularUserToken))
                .andExpect(status().isForbidden());
        var response = mockMvc.perform(post(pair).header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        JsonNode setup = objectMapper.readTree(response.getResponse().getContentAsString()).get("data");
        String key = setup.get("streamKey").asText();
        String path = "mobile-stage/" + angle;
        assertThat(key).startsWith(path + "?user=mobile&pass=");
        String token = key.substring(key.indexOf("&pass=") + 6);
        String auth = """
                {"user":"mobile","password":"%s","action":"publish","path":"live/%s","protocol":"rtmp"}
                """.formatted(token, path);
        String hook = "/api/internal/mediamtx/auth";
        mockMvc.perform(post(hook).contentType(MediaType.APPLICATION_JSON).content(auth))
                .andExpect(status().isOk());
        mockMvc.perform(post(hook).contentType(MediaType.APPLICATION_JSON).content(auth.replace(path, "mobile-stage")))
                .andExpect(status().isUnauthorized());
        String whip = setup.get("whipPath").asText();
        String bearer = "Bearer " + setup.get("whipBearerToken").asText();
        mockMvc.perform(post(whip).header("Authorization", "Bearer " + token).contentType("application/sdp").content("bad"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(whip).header("Authorization", bearer).contentType("application/sdp").content("bad"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(base + "/cameras/" + angle + "/regenerate-key").header("Authorization", admin))
                .andExpect(status().isOk());
        mockMvc.perform(post(hook).contentType(MediaType.APPLICATION_JSON).content(auth))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(whip).header("Authorization", bearer).contentType("application/sdp").content("bad"))
                .andExpect(status().isUnauthorized());
    }
}
