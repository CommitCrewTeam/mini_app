package com.miniecommerce.common.keys;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Deterministic SHA-256 key generator.
 *
 * <p>Callers pass a callback that produces the key content instead of hard-coding how a row is
 * serialized, so the same generator can be reused for different shapes. The returned key is a
 * lowercase hex string; the same content always yields the same key.
 */
public final class KeyGenerator {

    private static final String ALGORITHM = "SHA-256";

    private KeyGenerator() {
    }

    /**
     * Generates a key from content produced by the callback.
     */
    public static String generate(Supplier<String> content) {
        return digest(content.get());
    }

    /**
     * Generates a key from a source value and the callback that extracts its content.
     */
    public static <T> String generate(T source, Function<T, String> content) {
        return digest(content.apply(source));
    }

    private static String digest(String content) {
        try {
            byte[] bytes = MessageDigest.getInstance(ALGORITHM)
                    .digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(ALGORITHM + " is not available", error);
        }
    }
}
