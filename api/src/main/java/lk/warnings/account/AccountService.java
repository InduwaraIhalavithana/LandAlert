package lk.warnings.account;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lk.warnings.account.Codes.Purpose;
import lk.warnings.account.Users.User;
import lk.warnings.admin.AdminLog;
import lk.warnings.admin.AdminLog.Action;
import lk.warnings.limit.Limits;
import lk.warnings.mail.Mailer;
import lk.warnings.web.Refused;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

/**
 * Sign-up, sign-in, password reset and account deletion. No answer tells whether an address has an account.
 * The limits per email address are the real control: visitors behind one router or Docker can share a network address.
 */
@Service
class AccountService {
    private static final Logger LOG = LoggerFactory.getLogger(AccountService.class);
    private static final Duration QUARTER = Duration.ofMinutes(15), HOUR = Duration.ofHours(1);
    static final int PASSWORD_TRIES = 10, MAILS = 5, PER_ADDRESS = 100;

    private final Users users;
    private final Codes codes;
    private final Limits limits;
    private final Mailer mailer;
    private final AdminLog adminLog;
    private final PasswordEncoder encoder;
    private final TransactionTemplate transaction;
    private final ApplicationEventPublisher events;
    private final String adminEmail;
    private final String nobody;

    AccountService(Users users, Codes codes, Limits limits, Mailer mailer, AdminLog adminLog, PasswordEncoder encoder,
                   TransactionTemplate transaction, ApplicationEventPublisher events, @Value("${app.admin-email}") String adminEmail) {
        this.users = users;
        this.codes = codes;
        this.limits = limits;
        this.mailer = mailer;
        this.adminLog = adminLog;
        this.encoder = encoder;
        this.transaction = transaction;
        this.events = events;
        this.adminEmail = clean(adminEmail);
        this.nobody = encoder.encode("nobody");
    }

    /** Mails a code, or for a sign-up with a known address a note that the account exists. The admin's address gets neither. */
    void sendCode(Purpose purpose, String rawEmail, String language, String address) {
        String email = clean(rawEmail);
        limits.take("mail-from", address, PER_ADDRESS, HOUR);
        mailer.mustBeUp();
        limits.take("mail-to", email, MAILS, HOUR);
        mailer.later(() -> {
            if (email.equals(adminEmail)) return;
            boolean known = users.byEmail(email).isPresent();
            if (purpose == Purpose.SIGN_UP && known) send(MailText.ALREADY, email, language, "");
            else if (purpose == Purpose.SIGN_UP) send(MailText.SIGN_UP, email, language, codes.issue(email, purpose));
            else if (known) send(MailText.RESET, email, language, codes.issue(email, purpose));
        });
    }

    private void send(MailText mail, String email, String language, String code) {
        MailText.Text text = mail.in(language);
        mailer.send(email, text.subject(), text.with(code));
    }

    User signUp(String rawEmail, String code, String password, String address) {
        String email = clean(rawEmail);
        limits.take("code-from", address, PER_ADDRESS, QUARTER);
        Passwords.check(password, email);
        String hash = encoder.encode(password);
        boolean made;
        try {
            made = Boolean.TRUE.equals(transaction.execute(t -> {
                if (!codes.use(email, Purpose.SIGN_UP, code)) return false;
                users.add(email, hash);
                return true;
            }));
        } catch (DuplicateKeyException e) {   // signed up a moment ago with an earlier code
            made = false;
        }
        if (!made) throw wrongCode();
        User user = users.byEmail(email).orElseThrow(AccountService::wrongCode);
        LOG.info("Account {} was made", user.id());
        return user;
    }

    User signIn(String rawEmail, String password, String address) {
        String email = clean(rawEmail);
        limits.take("password-from", address, PER_ADDRESS, QUARTER);
        limits.take("password", email, PASSWORD_TRIES, QUARTER);
        Optional<User> user = users.byEmail(email);
        // Always compare something, so an unknown address takes as long as a known one.
        if (!encoder.matches(password, user.map(User::passwordHash).orElse(nobody)) || user.isEmpty()) {
            LOG.warn("Sign-in refused, account {}", user.map(u -> String.valueOf(u.id())).orElse("unknown"));
            throw new Refused(HttpStatus.UNAUTHORIZED, Refused.Reason.WRONG_PASSWORD, "The email or password is wrong.");
        }
        limits.clear("password", email);
        note(user.get(), Action.SIGNED_IN);
        LOG.info("Account {} signed in", user.get().id());
        return user.get();
    }

    /** Tells the other features which person this browser is now. */
    void signedIn(User user, HttpServletRequest request) {
        events.publishEvent(new SignedInHere(user.id(), request));
    }

    void signingOut(User user, HttpServletRequest request, HttpServletResponse response) {
        note(user, Action.SIGNED_OUT);
        events.publishEvent(new SignedOutHere(user.id(), request, response));
    }

    /** Never kept in the session, so it is right on every request, also after ADMIN_EMAIL has changed. */
    boolean isAdmin(User user) {
        return user.email().equals(adminEmail);
    }

    private void note(User user, Action action) {
        if (isAdmin(user)) transaction.executeWithoutResult(t -> adminLog.add(user.id(), action));
    }

    /** Also ends every session of the account, on every device. */
    void resetPassword(String rawEmail, String code, String password, String address) {
        String email = clean(rawEmail);
        limits.take("code-from", address, PER_ADDRESS, QUARTER);
        Passwords.check(password, email);
        String hash = encoder.encode(password);
        Optional<User> user = transaction.execute(t -> {
            if (!codes.use(email, Purpose.RESET, code)) return Optional.<User>empty();
            Optional<User> found = users.byEmail(email);
            found.ifPresent(u -> {
                users.setPassword(u.id(), hash);
                users.endSessions(u.id());
                events.publishEvent(new PasswordChanged(u.id()));
            });
            return found;
        });
        if (user.isEmpty()) throw wrongCode();
        limits.clear("password", email);
        LOG.info("Account {} has a new password", user.get().id());
    }

    /** Asks for the password again: a phone left unlocked must not be enough to delete an account. */
    void delete(long id, String password) {
        User user = users.byId(id).orElseThrow(Refused::signedOut);
        if (isAdmin(user)) throw new Refused(HttpStatus.FORBIDDEN, Refused.Reason.ADMIN_STAYS, "The admin account cannot be deleted.");
        limits.take("password", user.email(), PASSWORD_TRIES, QUARTER);
        if (!encoder.matches(password, user.passwordHash())) {
            LOG.warn("Deleting account {} refused: wrong password", id);
            throw new Refused(HttpStatus.BAD_REQUEST, Refused.Reason.WRONG_PASSWORD, "The password is wrong.");
        }
        transaction.executeWithoutResult(t -> {
            codes.deleteAll(user.email());
            users.endSessions(id);
            events.publishEvent(new AccountDeleted(id));
            users.delete(id);
        });
        limits.clear("password", user.email());
        LOG.info("Account {} was deleted", id);
    }

    /** The signed-in person, unless the account is gone or its password was changed after this session began. */
    Optional<User> current(long id, int passwordVersion) {
        return users.byId(id).filter(u -> u.passwordVersion() == passwordVersion);
    }

    private static Refused wrongCode() {
        return new Refused(HttpStatus.BAD_REQUEST, Refused.Reason.WRONG_CODE, "The code is wrong or too old. Ask for a new one.");
    }

    static String clean(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
