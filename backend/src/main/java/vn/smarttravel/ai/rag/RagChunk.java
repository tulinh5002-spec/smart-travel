package vn.smarttravel.ai.rag;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Một chunk cần có trong `rag_chunk`. `sourceKey` duy nhất: `PLACE:{id}:{1|2}`, `REVIEWS:{id}`,
 * `GUIDE:{file}#{n}`. `placeId` null với GUIDE.
 */
public record RagChunk(String sourceType, String sourceKey, Long placeId, String content) {

    public String contentHash() {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
