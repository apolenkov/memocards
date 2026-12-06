package org.apolenkov.application.domain.port;

import java.time.LocalDateTime;
import java.util.Optional;
import org.apolenkov.application.model.PasswordResetToken;

/**
 * Domain port for password reset token management.
 *
 * <p>Defines contract for managing temporary tokens used
 * in secure password reset functionality.</p>
 */
public interface PasswordResetTokenRepository {

    /**
     * Saves password reset token.
     *
     * @param token token to save
     */
    void save(PasswordResetToken token);

    /**
     * Finds token by unique string value.
     *
     * @param token token string to search for
     * @return token if found, empty otherwise
     */
    Optional<PasswordResetToken> findByToken(String token);

    /**
     * Finds unused token for specific user.
     *
     * @param userId user identifier
     * @return unused token if found, empty otherwise
     */
    Optional<PasswordResetToken> findByUserIdAndNotUsed(long userId);

    /**
     * Marks specific token as used.
     *
     * @param id token identifier to mark as used
     */
    void markAsUsed(long id);

    /**
     * Marks a token as used only if it is still unused and not expired, in one atomic step.
     * Of several callers with the same token, only one gets true.
     *
     * @param id token identifier
     * @param now current time; the token must expire after it
     * @return true if this call used the token, false if it was already used or expired
     */
    boolean consume(long id, LocalDateTime now);
}
