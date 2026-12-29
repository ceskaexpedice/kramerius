package cz.incad.kramerius.auth.thirdparty.impl;

class SyncedUser {

    private final String password;
    private final SyncKey syncKey;
    private final long syncedAt;

    SyncedUser(String password, SyncKey syncKey) {
        this.password = password;
        this.syncKey = syncKey;
        this.syncedAt = System.currentTimeMillis();
    }

    public String getPassword() {
        return password;
    }

    public long getSyncedAt() {
        return syncedAt;
    }

    public SyncKey getSyncKey() {
        return syncKey;
    }
}