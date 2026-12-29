package cz.incad.kramerius.auth.thirdparty.impl;

import java.security.Principal;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpSession;

import cz.incad.kramerius.auth.thirdparty.ThirdPartyUser;
import cz.incad.kramerius.auth.thirdparty.ThirdPartyUsersSupport;
import cz.incad.kramerius.security.User;
import cz.incad.kramerius.security.UserManager;
import cz.incad.kramerius.security.utils.UserUtils;
import cz.incad.kramerius.security.auth.AttributeRoleRulesService;
import com.google.inject.Inject;

import java.util.concurrent.atomic.AtomicLong;

public abstract class AbstractThirdPartyUsersSupport<T extends ThirdPartyUser> implements ThirdPartyUsersSupport {

    private static final long SYNC_TTL_MILLIS = TimeUnit.MINUTES.toMillis(10);
    private static final long CLEANUP_INTERVAL_MILLIS = TimeUnit.MINUTES.toMillis(1);

    private final ConcurrentHashMap<String, SyncEntry> syncedUsers = new ConcurrentHashMap<>();
    private final AtomicLong lastCleanup = new AtomicLong(0);

    @Inject
    protected UserManager usersManager;
    @Inject
    protected AttributeRoleRulesService attributeRoleRulesService;
    //protected LoggedUsersSingleton loggedUsersSingleton;

    public HttpServletRequest updateRequest(final HttpServletRequest req) {
        final Object userName = req.getSession().getAttribute(UserUtils.USER_NAME_PARAM);
        final Object password = req.getSession().getAttribute(UserUtils.PSWD_PARAM);
        if (userName != null && password != null) {
            return new HttpServletRequestWrapper(req) {

                @Override
                public String getRemoteUser() {
                    return userName.toString();
                }

                @Override
                public Principal getUserPrincipal() {
                    Principal userPrincipal = super.getUserPrincipal();
                    if (userPrincipal == null) {
                        userPrincipal = new Principal() {

                            @Override
                            public String getName() {
                                return userName.toString();
                            }
                        };
                    }
                    return userPrincipal;
                }

                @Override
                public String getHeader(String name) {
                    HttpSession session = req.getSession();
                    Object value = session.getAttribute(name);
                    if (value != null) {
                        return value.toString();
                    } else {
                        return super.getHeader(name);
                    }
                }
            };
        } else return req;
    }

    @Override
    public void disconnectUser(String userName) {
        SyncEntry entry = this.syncedUsers.get(userName);
        if (entry != null && entry.getFuture().isDone()) {
            this.syncedUsers.remove(userName, entry);
        }
    }

    @Override
    public String getUserPassword(String userName) {
        SyncEntry entry = this.syncedUsers.get(userName);
        if (entry == null || !entry.getFuture().isDone()
                || entry.getFuture().isCompletedExceptionally()
                || entry.getFuture().isCancelled()) {
            return null;
        }
        SyncedUser syncedUser = entry.getFuture().getNow(null);
        return syncedUser != null ? syncedUser.getPassword() : null;
    }

    public UserManager getUserManager() {
        return this.usersManager;
    }

    public void setUserManager(UserManager uMan) {
        this.usersManager = uMan;
    }

    public void setAttributeRoleRulesService(AttributeRoleRulesService service) {
        this.attributeRoleRulesService = service;
    }

    protected abstract String updateExistingUser(String userName, T wrapper) throws Exception;


    protected abstract boolean checkIfUserExists(String userName) throws Exception;


    protected abstract String createNewUser(String user, T w) throws Exception;


    protected abstract T createUserWrapper(HttpServletRequest req, String userName) throws Exception;


    public String storeUserPropertiesToSession(HttpServletRequest req, String userName) throws Exception {
        String password;
        T wrapper = createUserWrapper(req, userName);
        if (attributeRoleRulesService != null) {
            Map<String, String> attributes = new HashMap<>();
            for (String key : wrapper.getPropertyKeys()) attributes.put(key, wrapper.getProperty(key));
            attributes.put("loginName", wrapper.getCalculatedName());
            String username = firstNonEmpty(attributes.get("username"), attributes.get("preferred_username"),
                    attributes.get("preffered_user_name"), attributes.get("remote_user"), wrapper.getCalculatedName());
            attributes.put("username", username);
            String email = firstNonEmpty(attributes.get("email"), attributes.get("mail"));
            if (email != null) attributes.put("email", email);
            try {
                attributeRoleRulesService.apply(attributes, wrapper.getRoles());
                attributes.forEach(wrapper::setProperty);
            } catch (Exception e) {
                throw new IllegalStateException("Could not apply configured authentication attribute rules", e);
            }
        }

        SyncedUser syncedUser = getOrSynchronize(userName, wrapper);
        password = syncedUser.getPassword();

        req.getSession().setAttribute(UserUtils.USER_NAME_PARAM, userName);
        req.getSession().setAttribute(UserUtils.PSWD_PARAM, password);

        req.getSession().setAttribute(UserUtils.FIRST_NAME_KEY, wrapper.getProperty(UserUtils.FIRST_NAME_KEY));
        req.getSession().setAttribute(UserUtils.LAST_NAME_KEY, wrapper.getProperty(UserUtils.LAST_NAME_KEY));

        wrapper.getPropertyKeys().stream().filter(it -> !it.equals(UserUtils.FIRST_NAME_KEY) && !it.equals(UserUtils.LAST_NAME_KEY)).forEach(it -> {
            String property = wrapper.getProperty(it);
            req.getSession().setAttribute(UserUtils.THIRD_PARTY_SESSION_PARAMS + it, wrapper.getProperty(it));
        });

        User user = wrapper.toUser(this.usersManager);
        req.getSession().setAttribute(UserUtils.LOGGED_USER_PARAM, user);

//        String key = loggedUsersSingleton.registerLoggedUser(user, req);
//        req.getSession().setAttribute(UserUtils.LOGGED_USER_KEY_PARAM, key);

        req.getSession().setAttribute(UserUtils.THIRD_PARTY_USER, Boolean.TRUE.toString());

        // TODO: move it; change before release
        HttpSession session = req.getSession();
        Enumeration attributeNames = session.getAttributeNames();
        while (attributeNames.hasMoreElements()) {
            String attributeName = (String) attributeNames.nextElement();
            if (attributeName.startsWith(UserUtils.THIRD_PARTY_SESSION_PARAMS)) {
                String rawKey = attributeName.substring(UserUtils.THIRD_PARTY_SESSION_PARAMS.length());
                String value = session.getAttribute(attributeName).toString();
                user.addSessionAttribute(rawKey, value);
            }
        }

        return password;
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) return value;
        }
        return null;
    }

    private SyncedUser getOrSynchronize(String userName, T wrapper) throws Exception {
        cleanupExpiredSyncedUsers();
        SyncKey syncKey = new SyncKey(wrapper.getProperty("sub"), wrapper.getRoles());
        while (true) {
            SyncEntry candidate = new SyncEntry(syncKey);
            SyncEntry entry = syncedUsers.compute(userName, (key, current) -> {
                if (current == null) {
                    return candidate;
                }
                // Stejný uživatel právě prochází synchronizací.
                if (!current.getFuture().isDone()) {
                    return current;
                }
                // Stejná identita a role, výsledek je stále platný.
                if (current.getSyncKey().equals(syncKey) && isFresh(current)) {
                    return current;
                }
                // Starý nebo neplatný výsledek nahradíme novým.
                return candidate;
            });
            if (entry == candidate) {
                // Toto vlákno vyhrálo a provede synchronizaci.
                try {
                    String password;
                    if (checkIfUserExists(userName)) {
                        password = updateExistingUser(userName, wrapper);
                    } else {
                        password = createNewUser(userName, wrapper);
                    }
                    SyncedUser result = new SyncedUser(password, syncKey);
                    candidate.getFuture().complete(result);
                    return result;
                } catch (Exception e) {
                    syncedUsers.remove(userName, candidate);
                    candidate.getFuture().completeExceptionally(e);
                    throw e;
                } catch (Error e) {
                    syncedUsers.remove(userName, candidate);
                    candidate.getFuture().completeExceptionally(e);
                    throw e;
                }
            }
            if (entry.getSyncKey().equals(syncKey)) {
                // Stejná synchronizace už probíhá nebo je hotová.
                return await(entry.getFuture());
            }
            // Probíhá synchronizace s jinými rolemi nebo jiným sub.
            // Počkáme na ni a potom znovu vyhodnotíme aktuální stav.
            try {
                await(entry.getFuture());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw e;
            } catch (Exception e) {
                // Předchozí synchronizace jiného klíče selhala.
                // Pokračujeme a pokusíme se synchronizovat aktuální klíč.
            }
        }
    }

    private boolean isFresh(SyncEntry entry) {
        CompletableFuture<SyncedUser> future = entry.getFuture();
        if (!future.isDone() || future.isCompletedExceptionally() || future.isCancelled()) {
            return false;
        }
        SyncedUser result = future.getNow(null);
        return result != null && System.currentTimeMillis() - result.getSyncedAt() < SYNC_TTL_MILLIS;
    }

    private SyncedUser await(CompletableFuture<SyncedUser> future) throws Exception {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw e;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            if (cause instanceof Error) {
                throw (Error) cause;
            }
            throw new RuntimeException(cause);
        }
    }

    private void cleanupExpiredSyncedUsers() {
        long now = System.currentTimeMillis();
        long last = lastCleanup.get();
        // Úklid spouštíme maximálně jednou za minutu.
        if (now - last < CLEANUP_INTERVAL_MILLIS || !lastCleanup.compareAndSet(last, now)) {
            return;
        }
        for (Map.Entry<String, SyncEntry> mapEntry : syncedUsers.entrySet()) {
            String userName = mapEntry.getKey();
            SyncEntry entry = mapEntry.getValue();
            CompletableFuture<SyncedUser> future = entry.getFuture();
            // Probíhající synchronizaci nikdy neodstraňujeme.
            if (!future.isDone()) {
                continue;
            }
            // Odstraníme případné neúspěšně dokončené Future.
            if (future.isCompletedExceptionally() || future.isCancelled()) {
                syncedUsers.remove(userName, entry);
                continue;
            }
            SyncedUser result = future.getNow(null);
            if (result == null || now - result.getSyncedAt() >= SYNC_TTL_MILLIS) {
                syncedUsers.remove(userName, entry);
            }
        }
    }

}
