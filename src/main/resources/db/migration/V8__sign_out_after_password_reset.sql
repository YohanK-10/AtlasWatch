-- Access tokens issued before this moment are refused. Empty for accounts that never reset.
ALTER TABLE users ADD COLUMN password_changed_at TIMESTAMP(6) WITH TIME ZONE;

-- A password reset revokes every refresh token of one account.
CREATE INDEX idx_refresh_token_user ON refresh_token (user_id);
