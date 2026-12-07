-- V10: an email address is one account whatever its letter case
-- Before this migration the unique constraint on users.email compared the exact text, so
-- Alice@example.com and alice@example.com could be two accounts, and a lookup by one spelling
-- missed the other.

-- Stop if two accounts differ only in letter case: merging accounts is not a decision for a migration.
-- Find them with: SELECT lower(email), count(*) FROM users GROUP BY 1 HAVING count(*) > 1;
-- then merge or rename them and run the migration again.
DO $$
DECLARE
    duplicate_groups INTEGER;
BEGIN
    SELECT count(*) INTO duplicate_groups
    FROM (SELECT lower(email) FROM users GROUP BY lower(email) HAVING count(*) > 1) AS grouped;
    IF duplicate_groups > 0 THEN
        RAISE EXCEPTION 'V10: % email address(es) exist in more than one letter case; merge or rename those accounts, then run the migration again', duplicate_groups;
    END IF;
END
$$;

-- The application now writes addresses in lower case; bring the stored ones in line.
UPDATE users SET email = lower(email) WHERE email <> lower(email);

-- The database refuses a second spelling of an address, whoever writes it.
CREATE UNIQUE INDEX IF NOT EXISTS users_email_lower_key ON users (lower(email));
