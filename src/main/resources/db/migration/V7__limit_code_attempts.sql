-- Counts guesses at emailed verification and password-reset codes per account.
-- A six-digit code can be guessed if nothing limits the number of tries.
ALTER TABLE users ADD COLUMN code_attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN code_attempts_since TIMESTAMP(6);
