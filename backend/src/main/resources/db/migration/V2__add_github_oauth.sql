ALTER TABLE users
    ALTER COLUMN password_hash DROP NOT NULL,
    ADD COLUMN github_id BIGINT UNIQUE,
    ADD COLUMN github_username VARCHAR(100),
    ADD COLUMN github_access_token TEXT;