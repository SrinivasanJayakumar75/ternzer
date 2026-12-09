package dev.dp.platform.billing;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Polar signs deliveries using Standard Webhooks: HMAC-SHA256 over
 * {@code <webhook-id>.<webhook-timestamp>.<raw-body>}, sent in
 * {@code webhook-signature} as space-separated {@code v1,<base64>} values.
 *
 * <p>Polar has issued both {@code whsec_...} secrets (base64 payload) and older
 * {@code polar_whs_...} secrets signed with the literal secret bytes. We try the
 * reasonable key derivations so both generations verify.</p>
 */
public final class PolarWebhookVerifier {

    private static final long MAX_SKEW_SECONDS = 300;

    private PolarWebhookVerifier() {
    }

    public static boolean verify(byte[] body, String webhookId, String timestamp,
                                 String signatureHeader, String secret) {
        if (body == null || isBlank(webhookId) || isBlank(timestamp) || isBlank(signatureHeader)
                || isBlank(secret)) {
            return false;
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            return false;
        }
        if (Math.abs(Instant.now().getEpochSecond() - ts) > MAX_SKEW_SECONDS) return false;

        String signed = webhookId + "." + timestamp + "." + new String(body, StandardCharsets.UTF_8);
        List<String> offered = new ArrayList<>();
        for (String part : signatureHeader.trim().split("\\s+")) {
            if (part.startsWith("v1,")) offered.add(part.substring(3));
        }
        if (offered.isEmpty()) return false;

        for (byte[] key : candidateKeys(secret)) {
            String expected = sign(key, signed);
            for (String candidate : offered) {
                if (MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                        candidate.getBytes(StandardCharsets.US_ASCII))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Exposed for tests and local webhook simulators. */
    public static String sign(byte[] key, String content) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(content.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }

    private static List<byte[]> candidateKeys(String secret) {
        Set<ByteBufferKey> unique = new LinkedHashSet<>();
        unique.add(new ByteBufferKey(secret.getBytes(StandardCharsets.UTF_8)));
        for (String prefix : List.of("whsec_", "polar_whs_")) {
            if (secret.startsWith(prefix)) {
                addBase64(unique, secret.substring(prefix.length()));
            }
        }
        addBase64(unique, secret);
        List<byte[]> keys = new ArrayList<>();
        for (ByteBufferKey k : unique) keys.add(k.bytes);
        return keys;
    }

    private static void addBase64(Set<ByteBufferKey> keys, String value) {
        try {
            keys.add(new ByteBufferKey(Base64.getDecoder().decode(value)));
        } catch (IllegalArgumentException ignored) {
            // Not a base64 payload; the literal candidate still remains.
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** Byte-array wrapper with byte-wise equality so the candidate set de-duplicates. */
    private record ByteBufferKey(byte[] bytes) {
        @Override
        public boolean equals(Object other) {
            return other instanceof ByteBufferKey b && MessageDigest.isEqual(bytes, b.bytes);
        }

        @Override
        public int hashCode() {
            return java.util.Arrays.hashCode(bytes);
        }
    }
}
