package com.commercehub.auth.repository;

import java.util.Optional;
import java.util.UUID;

import com.commercehub.auth.entity.Account;
import com.commercehub.auth.entity.AccountRole;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {

    private final JdbcClient jdbc;

    public AccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean insert(Account account) {
        return jdbc.sql("""
                INSERT INTO accounts (id, email, password_hash, role)
                VALUES (:id, :email, :hash, :role)
                ON CONFLICT (email) DO NOTHING
                """)
                .param("id", account.id())
                .param("email", account.email())
                .param("hash", account.passwordHash())
                .param("role", account.role().name())
                .update() == 1;
    }

    public Optional<Account> findByEmail(String email) {
        return jdbc.sql("SELECT id, email, password_hash, role FROM accounts WHERE email = :email")
                .param("email", email)
                .query((row, index) -> new Account(row.getObject("id", UUID.class), row.getString("email"),
                        row.getString("password_hash"), AccountRole.valueOf(row.getString("role"))))
                .optional();
    }

    public Optional<String> notificationEmail(UUID id) {
        return jdbc.sql("SELECT email FROM accounts WHERE id=?").param(id).query(String.class).optional();
    }

    public Optional<AccountRole> findRole(UUID id) {
        return jdbc.sql("SELECT role FROM accounts WHERE id = :id")
                .param("id", id)
                .query((row, index) -> AccountRole.valueOf(row.getString("role")))
                .optional();
    }
}
