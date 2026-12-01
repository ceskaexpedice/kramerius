package cz.incad.kramerius.keycloak;

import org.keycloak.representations.idm.UserRepresentation;

public final class KeycloakInactiveUser {
    private final UserRepresentation user;
    private final Long lastLogin;

    public KeycloakInactiveUser(UserRepresentation user, Long lastLogin) {
        this.user = user;
        this.lastLogin = lastLogin;
    }

    public UserRepresentation getUser() {
        return user;
    }

    public Long getLastLogin() {
        return lastLogin;
    }
}
