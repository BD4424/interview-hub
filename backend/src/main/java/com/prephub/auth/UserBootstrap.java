package com.prephub.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;

/**
 * Creates the single user ONCE, from environment variables, when the app_users table is empty.
 * The password is BCrypt-hashed before it touches the database. After the first start you can remove the
 * variables; the user lives only in the database. There is deliberately no sign-up endpoint.
 */
@Component
public class UserBootstrap implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(UserBootstrap.class);

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final String username;
    private final String password;

    public UserBootstrap(JdbcTemplate jdbc, PasswordEncoder encoder,
                         @Value("${prephub.auth.bootstrap-username:}") String username,
                         @Value("${prephub.auth.bootstrap-password:}") String password) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.username = AuthService.normalise(username);
        this.password = password == null ? "" : password;
    }

    @Override
    public void run(ApplicationArguments args) {
        Integer users = jdbc.queryForObject("SELECT COUNT(*) FROM app_users", Integer.class);
        if (users != null && users > 0) {
            if (!password.isEmpty())
                log.info("A user already exists; PREPHUB_PASSWORD is ignored and can be removed from the environment.");
            return;
        }
        if (username.isEmpty() || password.isEmpty()) {
            log.warn("No login user exists yet. Set PREPHUB_USERNAME and PREPHUB_PASSWORD and restart once to create it.");
            return;
        }
        if (password.length() < 8) {
            log.warn("PREPHUB_PASSWORD must be at least 8 characters; user was not created.");
            return;
        }
        jdbc.update("INSERT INTO app_users (username, password_hash, created_at) VALUES (?, ?, ?)",
            username, encoder.encode(password), Timestamp.from(Instant.now()));
        log.info("Created login user '{}'. You can now remove PREPHUB_PASSWORD from the environment.", username);
    }
}
