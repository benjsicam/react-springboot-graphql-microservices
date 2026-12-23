package io.github.benjsicam.blog.gateway.auth;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HexFormat;

import io.github.benjsicam.blog.gateway.graphql.ApiException;
import io.github.benjsicam.blog.gateway.graphql.ErrorMessages;
import io.github.benjsicam.blog.gateway.graphql.InputLimits;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder.BCryptVersion;
import org.springframework.stereotype.Component;

/** Hashes and checks passwords with bcrypt, as the other implementations of the blog do ($2b$, cost 10). */
@Component
public class Passwords {

    private static final int MIN_LENGTH = 8;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(BCryptVersion.$2B, 10);

    /**
     * A hash of a random password, to compare a password against when there is no account, so that the comparison
     * takes as long as for a real one.
     */
    private final String dummyHash;

    public Passwords() {
        byte[] password = new byte[16];
        new SecureRandom().nextBytes(password);
        this.dummyHash = encoder.encode(HexFormat.of().formatHex(password));
    }

    /** The hash of a new password, which must be 8 characters to 72 bytes long. */
    public String hash(String password) {
        if (password == null || password.codePointCount(0, password.length()) < MIN_LENGTH) {
            throw ApiException.userInput(ErrorMessages.PASSWORD_TOO_SHORT);
        }
        // bcrypt reads 72 bytes at most: a longer password is refused, rather than cut short silently
        if (password.getBytes(StandardCharsets.UTF_8).length > InputLimits.MAX_PASSWORD_BYTES) {
            throw ApiException.userInput(ErrorMessages.PASSWORD_TOO_LONG);
        }
        return encoder.encode(password);
    }

    /** Whether a password is the one of a hash; with no hash (no account), after as much work as with one. */
    public boolean matches(String password, String hash) {
        boolean hasAccount = hash != null && !hash.isEmpty();
        String expected = hasAccount ? hash : dummyHash;
        // No password of more than 72 bytes was ever accepted, but the check takes as long as any other
        if (password == null || password.getBytes(StandardCharsets.UTF_8).length > InputLimits.MAX_PASSWORD_BYTES) {
            encoder.matches("", expected);
            return false;
        }
        boolean matches = encoder.matches(password, expected);
        return hasAccount && matches;
    }
}
