package com.architect.guardrail.orchestrator.security;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GitHubWebhookSignatureVerifierTest {

    private final GitHubWebhookSignatureVerifier verifier =
            new GitHubWebhookSignatureVerifier();

    @Test
    void acceptsValidHmacSha256Signature() throws Exception {
        String secret = "test-secret-key";
        byte[] body = "{\"action\":\"opened\"}".getBytes(StandardCharsets.UTF_8);

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(
                secret.getBytes(StandardCharsets.UTF_8),
                "HmacSHA256"
        ));
        String signature = "sha256="
                + HexFormat.of().formatHex(mac.doFinal(body));

        assertTrue(verifier.isValid(secret, body, signature));
    }

    @Test
    void rejectsTamperedPayloadOrWrongSignature() {
        assertFalse(verifier.isValid(
                "test-secret-key",
                "{\"action\":\"opened\"}".getBytes(StandardCharsets.UTF_8),
                "sha256=deadbeef"
        ));
    }
}
