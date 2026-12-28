-- V10: login. One row per user; the password is stored only as a BCrypt hash (never in plain text, never in code).
CREATE TABLE app_users (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  username       VARCHAR(60) NOT NULL,
  password_hash  VARCHAR(100) NOT NULL,
  created_at     DATETIME(6) NOT NULL,
  last_login_at  DATETIME(6),
  CONSTRAINT uk_app_users_username UNIQUE (username)
);
