package com.fiscalaudit.api.access;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import javax.sql.DataSource;

import org.springframework.jdbc.core.simple.JdbcClient;

final class AccessStore {
    private final JdbcClient db;
    private final DataSource dataSource;
    private final Set<UUID> administrators;

    AccessStore(DataSource dataSource, Set<UUID> administrators) {
        this(JdbcClient.create(dataSource), dataSource, administrators);
    }

    AccessStore(JdbcClient db, Set<UUID> administrators) {
        this(db, null, administrators);
    }

    private AccessStore(JdbcClient db, DataSource dataSource, Set<UUID> administrators) {
        this.db = db;
        this.dataSource = dataSource;
        this.administrators = Set.copyOf(administrators);
        for (UUID administrator : this.administrators) {
            db.sql("INSERT INTO fiscal_access.app_user (id, name) VALUES (?, 'Administrador') ON CONFLICT DO NOTHING")
                    .param(administrator).update();
        }
    }

    /** Mesmo banco de acesso, para transações explícitas (fila do ADN, ADR-016); nulo quando criado só com JdbcClient. */
    DataSource dataSource() {
        return dataSource;
    }

    /** Mesma conexão do banco de acesso, para as tabelas da automação. */
    JdbcClient jdbc() {
        return db;
    }

    boolean isAdministrator(UUID id) {
        return administrators.contains(id);
    }

    boolean hasUser(UUID id) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM fiscal_access.app_user WHERE id = ?)")
                .param(id).query(Boolean.class).single();
    }

    List<User> users() {
        return db.sql("SELECT id, name FROM fiscal_access.app_user ORDER BY name, id")
                .query((row, number) -> {
                    UUID id = row.getObject("id", UUID.class);
                    return new User(id, row.getString("name"), isAdministrator(id));
                }).list();
    }

    List<Company> companies(UUID actor) {
        if (isAdministrator(actor)) {
            return db.sql("SELECT id, cnpj, name FROM fiscal_access.company ORDER BY name, id")
                    .query(Company.class).list();
        }
        return db.sql("""
                SELECT c.id, c.cnpj, c.name FROM fiscal_access.company c
                JOIN fiscal_access.company_access a ON a.company_id = c.id
                WHERE a.user_id = ? ORDER BY c.name, c.id
                """).param(actor).query(Company.class).list();
    }

    List<Grant> grants() {
        return db.sql("SELECT user_id, company_id FROM fiscal_access.company_access")
                .query(Grant.class).list();
    }

    boolean addUser(UUID id, String name) {
        return db.sql("INSERT INTO fiscal_access.app_user (id, name) VALUES (?, ?) ON CONFLICT DO NOTHING")
                .params(id, name).update() == 1;
    }

    void addCredential(String name, String username, String passwordHash) {
        db.sql("""
                WITH created_user AS (
                    INSERT INTO fiscal_access.app_user (id, name) VALUES (?, ?) RETURNING id
                )
                INSERT INTO fiscal_access.local_credential (user_id, username, password_hash)
                SELECT id, ?, ? FROM created_user
                """).params(UUID.randomUUID(), name, username, passwordHash).update();
    }

    Optional<Credential> credential(String username) {
        return db.sql("SELECT user_id, username, password_hash FROM fiscal_access.local_credential WHERE username = ?")
                .param(username).query(Credential.class).optional();
    }

    boolean addCompany(String cnpj, String name) {
        return db.sql("INSERT INTO fiscal_access.company (id, cnpj, name) VALUES (?, ?, ?) ON CONFLICT (cnpj) DO NOTHING")
                .params(UUID.randomUUID(), cnpj, name).update() == 1;
    }

    boolean deleteUser(UUID id) {
        return !isAdministrator(id) && db.sql("DELETE FROM fiscal_access.app_user WHERE id = ?")
                .param(id).update() == 1;
    }

    void grant(UUID user, UUID company) {
        db.sql("INSERT INTO fiscal_access.company_access (user_id, company_id) VALUES (?, ?) ON CONFLICT DO NOTHING")
                .params(user, company).update();
    }

    void revoke(UUID user, UUID company) {
        db.sql("DELETE FROM fiscal_access.company_access WHERE user_id = ? AND company_id = ?")
                .params(user, company).update();
    }

    record User(UUID id, String name, boolean administrator) {}
    record Credential(UUID userId, String username, String passwordHash) {}
    record Company(UUID id, String cnpj, String name) {}
    record Grant(UUID userId, UUID companyId) {}
}
