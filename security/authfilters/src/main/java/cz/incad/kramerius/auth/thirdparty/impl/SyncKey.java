package cz.incad.kramerius.auth.thirdparty.impl;

import java.util.*;

class SyncKey {

    private final String sub;
    private final Set<String> roles;

    SyncKey(String sub, Collection<String> roles) {
        this.sub = sub;
        this.roles = Collections.unmodifiableSet(new TreeSet<>(roles));
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof SyncKey)) return false;

        SyncKey other = (SyncKey) obj;
        return Objects.equals(sub, other.sub) && Objects.equals(roles, other.roles);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sub, roles);
    }
}