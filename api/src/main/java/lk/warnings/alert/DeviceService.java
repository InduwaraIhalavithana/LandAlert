package lk.warnings.alert;

import lk.warnings.account.PasswordChanged;
import lk.warnings.account.SignedInHere;
import lk.warnings.account.SignedOutHere;
import lk.warnings.alert.DeviceRepository.Saved;
import lk.warnings.limit.Limits;
import lk.warnings.web.Refused;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.Optional;

/** Turning alerts on and off in a browser. The user's id always comes from the session, never from the request. */
@Service
class DeviceService {
    static final int MAX_DEVICES = 10, CHANGES_AN_HOUR = 30;

    private final DeviceRepository devices;
    private final DeviceCookie cookie;
    private final PushServices services;
    private final PushKey key;
    private final Limits limits;
    private final TransactionTemplate transaction;

    DeviceService(DeviceRepository devices, DeviceCookie cookie, PushServices services, PushKey key, Limits limits, TransactionTemplate transaction) {
        this.devices = devices;
        this.cookie = cookie;
        this.services = services;
        this.key = key;
        this.limits = limits;
        this.transaction = transaction;
    }

    /** Empty when this browser gets no alerts for this person. One that was turned on with an older key of ours gets none either. */
    Optional<Saved> find(long user, Optional<String> token) {
        return token.flatMap(t -> devices.find(user, DeviceCookie.hash(t))).filter(d -> d.pushKey().equals(key.open()));
    }

    /** Never log or answer the address to anyone else: who knows it can try to send to that browser. */
    void turnOn(long user, String endpoint, String browserKey, String secret, String language, String token) {
        if (!services.knows(endpoint) || !isKey(browserKey))
            throw new Refused(HttpStatus.BAD_REQUEST, Refused.Reason.BAD_DEVICE, "This browser's push service is not supported.");
        limits.take("device", String.valueOf(user), CHANGES_AN_HOUR, Duration.ofHours(1));
        String hash = DeviceCookie.hash(token);
        transaction.executeWithoutResult(t -> {
            if (!devices.lock(user)) throw Refused.signedOut();
            devices.takeFromOthers(user, endpoint, hash);
            devices.save(user, endpoint, browserKey, secret, key.open(), hash, language);
            devices.keepNewest(user, MAX_DEVICES);
        });
    }

    void turnOff(long user, Optional<String> token) {
        token.ifPresent(t -> devices.delete(user, DeviceCookie.hash(t)));
    }

    @EventListener
    public void signedOut(SignedOutHere event) {
        turnOff(event.id(), DeviceCookie.of(event.request()));
        cookie.takeBack(event.response());
    }

    /** The session of whoever used this browser before ran out, and now it is another person's. */
    @EventListener
    public void signedIn(SignedInHere event) {
        DeviceCookie.of(event.request()).ifPresent(t -> devices.deleteOfOthers(event.id(), DeviceCookie.hash(t)));
    }

    /** Someone else may have been in the account and turned alerts on for themselves. */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void newPassword(PasswordChanged event) {
        devices.deleteAll(event.id());
    }

    private static boolean isKey(String browserKey) {
        try {
            P256.key(P256.bytes(browserKey));
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
