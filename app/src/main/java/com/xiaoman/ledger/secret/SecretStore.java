package com.xiaoman.ledger.secret;

/**
 * Storage boundary for the user's model API key.
 *
 * <p>The plaintext returned by {@link #getApiKey()} lives only in memory for
 * the duration of a single request. Implementations must never print it,
 * write it to ordinary preferences or include it in a response.</p>
 */
public interface SecretStore {
    /** Returns the plaintext key, or an empty string when none is available. */
    String getApiKey();

    /** Reports whether a usable key exists without exposing its value. */
    boolean hasApiKey();

    /** Encrypts and persists the key; a null or empty input clears it. */
    void saveApiKey(String apiKey);

    /** Removes the key from secure storage; afterwards no network call is made. */
    void clearApiKey();

    /** Returns a local-only mask such as {@code ****1234}, never the plaintext. */
    String getLocalMask();
}
