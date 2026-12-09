package com.fiscalaudit.api.access;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;

final class AccessStore {
    private final JdbcClient db;
    private final UUID administrator;

    AccessStore(JdbcClient db, UUID administrator) {
        this.db = db;
        this.administrator = administrator;
        db.sql("INSERT INTO fiscal_access.app_user (id, name) VALUES (?, 'Administrador') ON CONFLICT DO NOTHING")
                .param(administrator).update();
    }

    boolean isAdministrator(UUID id) {
        return administrator.equals(id);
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

    boolean addCompany(String cnpj, String name) {
        return db.sql("INSERT INTO fiscal_access.company (id, cnpj, name) VALUES (?, ?, ?) ON CONFLICT (cnpj) DO NOTHING")
                .params(UUID.randomUUID(), cnpj, name).update() == 1;
    }

    boolean deleteUser(UUID id) {
        return db.sql("DELETE FROM fiscal_access.app_user WHERE id = ? AND id <> ?")
                .params(id, administrator).update() == 1;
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
    record Company(UUID id, String cnpj, String name) {}
    record Grant(UUID userId, UUID companyId) {}
}
