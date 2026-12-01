package cz.incad.kramerius.keycloak;

import org.junit.Test;
import org.keycloak.representations.idm.RealmEventsConfigRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import java.util.Collections;
import java.util.Set;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class KeycloakAdminServiceImplTest {
    private static final long DAY = 86_400_000L;
    private static final long NOW = 1_800_000_000_000L;
    private static final long CUTOFF = NOW - 365 * DAY;

    @Test
    public void usedCreatedBeforeCutoffWithoutLoginIsInInactive() {
        assertTrue(KeycloakAdminServiceImpl.isInactiveCandidate(user("a", CUTOFF - DAY), Set.of(), CUTOFF));
    }

    @Test
    public void userWithLoginSinceCutoffIsActive() {
        assertFalse(KeycloakAdminServiceImpl.isInactiveCandidate(user("a", CUTOFF - DAY), Set.of("a"), CUTOFF));
    }

    @Test
    public void userCreatedAfterCutoffIsNotInactive() {
        assertFalse(KeycloakAdminServiceImpl.isInactiveCandidate(user("a", CUTOFF + DAY), Set.of(), CUTOFF));
    }

    @Test
    public void serviceAccountIsNeverInactive() {
        UserRepresentation sa = user("sa", CUTOFF - DAY);
        sa.setUsername("service-account-krameriuscoreadmin");
        assertFalse(KeycloakAdminServiceImpl.isInactiveCandidate(sa, Set.of(), CUTOFF));
    }

    @Test(expected = IllegalStateException.class)
    public void refusesWhenEventsAreDisabled() {
        RealmEventsConfigRepresentation realm = new RealmEventsConfigRepresentation();
        realm.setEventsEnabled(false);
        KeycloakAdminServiceImpl.checkLoginEventsCover(realm, CUTOFF, NOW);
    }

    @Test(expected = IllegalStateException.class)
    public void refusesCutoffOlderThanEventExpiration() {
        RealmEventsConfigRepresentation realm = new RealmEventsConfigRepresentation();
        realm.setEventsEnabled(true);
        realm.setEventsExpiration(90L * 86_400L); // 90 days in seconds
        KeycloakAdminServiceImpl.checkLoginEventsCover(realm, CUTOFF, NOW);
    }

    @Test
    public void acceptsCutoffWithinEventExpiration() {
        RealmEventsConfigRepresentation realm = new RealmEventsConfigRepresentation();
        realm.setEventsEnabled(true);
        realm.setEnabledEventTypes(Collections.singletonList("LOGIN"));
        realm.setEventsExpiration(400L * 86_400L);
        KeycloakAdminServiceImpl.checkLoginEventsCover(realm, CUTOFF, NOW);
    }

    private static UserRepresentation user(String id, long created) {
        UserRepresentation u = new UserRepresentation();
        u.setId(id);
        u.setUsername("user-" + id);
        u.setCreatedTimestamp(created);
        return u;
    }
}
