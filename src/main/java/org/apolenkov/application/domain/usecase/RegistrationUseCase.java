package org.apolenkov.application.domain.usecase;

/**
 * Core business operations for user registration, independent of persistence technology.
 */
@FunctionalInterface
public interface RegistrationUseCase {

    /**
     * Registers a new user with the specified credentials.
     *
     * @param email user's email address
     * @param name user's display name, 2 to 120 characters without the invisible ones around it
     * @param rawPassword plain text password to be hashed
     * @throws IllegalArgumentException if any parameter is invalid
     */
    void register(String email, String name, String rawPassword);
}
