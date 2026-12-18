package com.company.livestream.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;

/** Device credentials are restricted to one feed and protocol. Rotating its OBS key revokes them. */
@Service
public class MobilePublishCredentials {
    private final SecretKeySpec key;

    public MobilePublishCredentials(@Value("${app.jwt.secret}") String secret) {
        key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public String issue(String protocol, String path, String keyHash) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            String scope = "mobile-publish-v1\n" + protocol + "\n" + path + "\n" + keyHash;
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(scope.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Cannot issue mobile credential", ex);
        }
    }

    public boolean matches(String token, String protocol, String path, String keyHash) {
        return token != null && keyHash != null && MessageDigest.isEqual(
                issue(protocol, path, keyHash).getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
    }
}
