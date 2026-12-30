package com.repairmatch.repairmatch_backend.identity;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;

/** Adversarial proofs for the Didit webhook verifier; failures point to the flawed branches. */
class DiditSignatureSecurityTest {

    private static final String SECRET = "whsec_security";
    private static final Instant NOW = Instant.parse("2026-11-15T12:00:00Z");
    private static final String BODY =
            "{\"webhook_type\":\"status.updated\",\"session_id\":\"s1\",\"status\":\"Approved\"}";

    private final DiditSignatureVerifier verifier =
            new DiditSignatureVerifier(JsonMapper.builder().build());

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static String signature() {
        return DiditSignatureVerifier.hmacHex(bytes(BODY), SECRET);
    }

    @Test
    void staleSignatureCannotBeReplayedThroughThePreviousHeader() {
        String stale = String.valueOf(NOW.getEpochSecond() - 3600);
        DiditSignatureVerifier.Signatures headers =
                new DiditSignatureVerifier.Signatures(stale, null, null, null, signature());

        assertFalse(verifier.verify(bytes(BODY), headers, SECRET, NOW));
    }

    @Test
    void extremeTimestampCannotWrapTheFreshnessWindow() {
        String extreme = String.valueOf(Long.MIN_VALUE + NOW.getEpochSecond());
        DiditSignatureVerifier.Signatures headers =
                new DiditSignatureVerifier.Signatures(extreme, null, null, signature(), null);

        assertFalse(verifier.verify(bytes(BODY), headers, SECRET, NOW));
    }
}
