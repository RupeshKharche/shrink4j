package io.github.rupeshkharche.shrink4j;

/**
 * Thrown when encoded bytes are malformed, truncated, or inconsistent with the codec format.
 *
 * <p>This unchecked exception signals invalid encoded input. Invalid caller arguments, such as a
 * {@code null} array, use {@link IllegalArgumentException} instead.
 */
public final class CorruptDataException extends RuntimeException {

    /**
     * Creates an exception with the given detail message.
     *
     * @param message detail message; may be {@code null}
     */
    public CorruptDataException(String message) {
        super(message);
    }
}
