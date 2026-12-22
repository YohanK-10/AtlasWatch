-- Counts recent failed logins and emailed codes. Each row is one counter, such as
-- "failed logins to account 7 from one address". Old rows are deleted every hour.
CREATE TABLE attempt_counter (
    counter_key TEXT NOT NULL,
    attempts INTEGER NOT NULL,
    since TIMESTAMP(6) NOT NULL,
    CONSTRAINT pk_attempt_counter PRIMARY KEY (counter_key)
);

-- Email lookups ignore capital letters.
CREATE INDEX idx_users_email_lower ON users (lower(email));
