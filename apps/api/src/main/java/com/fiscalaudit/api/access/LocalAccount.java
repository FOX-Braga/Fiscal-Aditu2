package com.fiscalaudit.api.access;

import java.util.List;

import org.springframework.security.core.userdetails.User;

final class LocalAccount extends User {
    private final String loginName;

    LocalAccount(AccessStore.Credential credential) {
        super(credential.userId().toString(), credential.passwordHash(), List.of());
        this.loginName = credential.username();
    }

    String loginName() {
        return loginName;
    }
}
