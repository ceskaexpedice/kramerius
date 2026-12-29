package cz.incad.kramerius.auth.thirdparty.impl;

import java.util.concurrent.CompletableFuture;

class SyncEntry {

    private final SyncKey syncKey;
    private final CompletableFuture<SyncedUser> future;

    SyncEntry(SyncKey syncKey) {
        this.syncKey = syncKey;
        this.future = new CompletableFuture<>();
    }

    public SyncKey getSyncKey() {
        return syncKey;
    }

    public CompletableFuture<SyncedUser> getFuture() {
        return future;
    }
}