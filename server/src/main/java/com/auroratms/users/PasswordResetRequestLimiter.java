package com.auroratms.users;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/** Applies shared source and account rate limits to public password-reset requests. */
@Service
public class PasswordResetRequestLimiter {

    private final IMap<String, Integer> sourceRequests;
    private final IMap<String, Integer> accountRequests;
    private final Duration sourceWindow;
    private final int maxSourceRequests;
    private final Duration accountWindow;
    private final int maxAccountRequests;
    private final String digestSecret;

    public PasswordResetRequestLimiter(HazelcastInstance hazelcastInstance,
                                       @Value("${okta.client.token}") String digestSecret,
                                       @Value("${password-reset.source-limit-window:PT5M}") Duration sourceWindow,
                                       @Value("${password-reset.source-limit-max-requests:20}") int maxSourceRequests,
                                       @Value("${password-reset.account-limit-window:PT15M}") Duration accountWindow,
                                       @Value("${password-reset.account-limit-max-requests:5}") int maxAccountRequests) {
        this.sourceRequests = hazelcastInstance.getMap("password-reset-source-rate-limit");
        this.accountRequests = hazelcastInstance.getMap("password-reset-account-rate-limit");
        this.sourceWindow = sourceWindow;
        this.maxSourceRequests = maxSourceRequests;
        this.accountWindow = accountWindow;
        this.maxAccountRequests = maxAccountRequests;
        this.digestSecret = digestSecret;
    }

    /** Returns false once either the caller source or normalized account key exceeds its window. */
    public boolean allowRequest(String sourceAddress, String email) {
        String normalizedEmail = email == null ? "" : email.trim().toLowerCase(java.util.Locale.ROOT);
        return consume(sourceRequests, "source:" + digest(sourceAddress == null ? "unknown" : sourceAddress),
                sourceWindow, maxSourceRequests)
                && consume(accountRequests, "account:" + digest(normalizedEmail), accountWindow, maxAccountRequests);
    }

    private boolean consume(IMap<String, Integer> map, String key, Duration window, int maximum) {
        map.lock(key);
        try {
            Integer count = map.get(key);
            if (count != null && count >= maximum) {
                return false;
            }
            long ttlMillis = Math.max(window.toMillis(), 1L);
            map.put(key, count == null ? 1 : count + 1, ttlMillis, TimeUnit.MILLISECONDS);
            return true;
        } finally {
            map.unlock(key);
        }
    }

    private String digest(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(digestSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return java.util.HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", e);
        }
    }
}
