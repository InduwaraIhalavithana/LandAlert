package lk.warnings.account;

import lk.warnings.account.Users.User;
import lk.warnings.admin.AdminLog;
import lk.warnings.admin.AdminLog.Action;
import lk.warnings.web.Refused;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The one admin: the account whose address is ADMIN_EMAIL. Nobody can sign up with that address, reset it or delete it. Before the
 * server takes its first request, this makes the account, or gives it the password from the settings if that has changed.
 */
@Component
class AdminAccount implements SmartInitializingSingleton {
    private static final Logger LOG = LoggerFactory.getLogger(AdminAccount.class);

    private final Users users;
    private final AdminLog log;
    private final PasswordEncoder encoder;
    private final TransactionTemplate transaction;
    private final ApplicationEventPublisher events;
    private final String email;
    private final String password;

    AdminAccount(Users users, AdminLog log, PasswordEncoder encoder, TransactionTemplate transaction, ApplicationEventPublisher events,
                 @Value("${app.admin-email}") String email, @Value("${app.admin-password}") String password) {
        this.users = users;
        this.log = log;
        this.encoder = encoder;
        this.transaction = transaction;
        this.events = events;
        this.email = AccountService.clean(email);
        this.password = password;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (!email.matches(AccountController.EMAIL)) throw new IllegalStateException("ADMIN_EMAIL must be an email address.");
        try {
            Passwords.check(password, email);
        } catch (Refused e) {
            throw new IllegalStateException("ADMIN_PASSWORD needs at least 10 characters, at most 72 bytes, and must not be easy to guess.");
        }
        if (users.byEmail(email).isEmpty() && make()) return;
        User admin = users.byEmail(email).orElseThrow();
        if (encoder.matches(password, admin.passwordHash())) return;
        String hash = encoder.encode(password);
        transaction.executeWithoutResult(t -> {
            users.setPassword(admin.id(), hash);
            users.endSessions(admin.id());
            events.publishEvent(new PasswordChanged(admin.id()));
            log.add(admin.id(), Action.PASSWORD_SET);
        });
        LOG.info("The admin, account {}, has a new password from the settings", admin.id());
    }

    private boolean make() {
        String hash = encoder.encode(password);
        try {
            transaction.executeWithoutResult(t -> {
                users.add(email, hash);
                log.add(users.byEmail(email).orElseThrow().id(), Action.ACCOUNT_MADE);
            });
        } catch (DuplicateKeyException e) {   // another copy of the API made it a moment ago
            return false;
        }
        LOG.info("The admin account was made");
        return true;
    }
}
