package org.apolenkov.application.infrastructure.notification;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import org.apolenkov.application.config.constants.RouteConstants;
import org.apolenkov.application.domain.port.PasswordResetNotifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Development adapter that delivers the reset link through a private local outbox.
 *
 * <p>The project has no mail integration. In the {@code dev} profile and in the local demo ({@code demo})
 * the link is read from an owner-only file instead of a mailbox. The adapter is not active in any other profile.</p>
 */
@Component
@Profile({"dev", "demo"})
public class LogPasswordResetNotifier implements PasswordResetNotifier {

    private static final Logger LOGGER = LoggerFactory.getLogger(LogPasswordResetNotifier.class);

    private final Path outboxDirectory;

    /** Uses the local temporary directory for the private outbox. */
    @Autowired
    public LogPasswordResetNotifier() {
        this(Path.of(System.getProperty("java.io.tmpdir")));
    }

    LogPasswordResetNotifier(final Path outboxDirectoryValue) {
        this.outboxDirectory = outboxDirectoryValue;
    }

    /**
     * Writes the reset link to an owner-only file, and logs only its location.
     *
     * @param email email address of the account (not logged)
     * @param token one-time reset token in plain form
     */
    @Override
    public void sendResetLink(final String email, final String token) {
        Path outboxFile = null;
        try {
            outboxFile = Files.createTempFile(
                    outboxDirectory,
                    "memocards-reset-",
                    ".txt",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            Files.writeString(
                    outboxFile,
                    "/" + RouteConstants.RESET_PASSWORD_ROUTE + "/" + token,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    LinkOption.NOFOLLOW_LINKS);
            LOGGER.warn("LOCAL ONLY: password reset link is available in {}", outboxFile);
        } catch (final IOException | UnsupportedOperationException exception) {
            removeIncompleteFile(outboxFile);
            LOGGER.warn("Password reset link was not delivered: private local outbox is unavailable");
        }
    }

    private static void removeIncompleteFile(final Path outboxFile) {
        if (outboxFile != null) {
            try {
                Files.deleteIfExists(outboxFile);
            } catch (final IOException exception) {
                LOGGER.warn("Could not remove an incomplete private password reset outbox file");
            }
        }
    }
}
