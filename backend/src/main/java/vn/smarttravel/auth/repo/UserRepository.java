package vn.smarttravel.auth.repo;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class UserRepository {

    public record UserRow(long id, String email, String passwordHash, String displayName, String role, boolean locked) {}

    private static final String COLS = "id, email, password_hash, display_name, role, locked";

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UserRow> findByEmail(String email) {
        return jdbc.sql("SELECT " + COLS + " FROM app_user WHERE email = :email")
            .param("email", email).query(UserRow.class).optional();
    }

    public Optional<UserRow> findById(long id) {
        return jdbc.sql("SELECT " + COLS + " FROM app_user WHERE id = :id")
            .param("id", id).query(UserRow.class).optional();
    }

    /** Ném DuplicateKeyException nếu email đã tồn tại. */
    public UserRow insert(String email, String passwordHash, String displayName, String role) {
        return jdbc.sql("""
                INSERT INTO app_user (email, password_hash, display_name, role)
                VALUES (:email, :hash, :name, :role) RETURNING\s""" + COLS)
            .param("email", email).param("hash", passwordHash).param("name", displayName).param("role", role)
            .query(UserRow.class).single();
    }

    /** Insert only if the email is new; used when several Google sign-ins race to create the same account. */
    public Optional<UserRow> insertIfAbsent(String email, String passwordHash, String displayName, String role) {
        return jdbc.sql("""
                INSERT INTO app_user (email, password_hash, display_name, role)
                VALUES (:email, :hash, :name, :role)
                ON CONFLICT (email) DO NOTHING RETURNING\s""" + COLS)
            .param("email", email).param("hash", passwordHash).param("name", displayName).param("role", role)
            .query(UserRow.class).optional();
    }
}
