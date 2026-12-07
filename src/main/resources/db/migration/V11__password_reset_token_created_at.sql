-- V11: remember when a password reset token was issued
-- The cooldown between two reset requests used to be computed from expires_at minus the
-- token lifetime, which breaks as soon as the lifetime changes. The issue time is now stored.

ALTER TABLE password_reset_tokens ADD COLUMN IF NOT EXISTS created_at TIMESTAMP;

-- Tokens written before this migration lived exactly 24 hours, so their issue time is known.
UPDATE password_reset_tokens SET created_at = expires_at - INTERVAL '24 hours' WHERE created_at IS NULL;

ALTER TABLE password_reset_tokens ALTER COLUMN created_at SET DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE password_reset_tokens ALTER COLUMN created_at SET NOT NULL;
