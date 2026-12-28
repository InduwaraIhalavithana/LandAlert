package lk.warnings.web;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** A request we understood and turned down. The website picks its own text, in the visitor's language, from the reason. */
public class Refused extends ErrorResponseException {
    private static final long serialVersionUID = 1;

    public enum Reason { WRONG_CODE, WRONG_PASSWORD, WEAK_PASSWORD, TOO_MANY, MAIL_DOWN, SIGNED_OUT, BAD_TOKEN, NOT_ADMIN, ADMIN_STAYS,
        BAD_NAME, NAME_TAKEN, NO_PLACE, OUTSIDE, PLACES_FULL,
        TOO_FAR, SAME_NEARBY, NO_REPORT, REPORT_STAYS, OWN_REPORT, REPORT_CLEARED, BLOCKED, REPORT_HIDDEN, NOT_BLOCKED,
        BAD_DEVICE, NO_ALERT }

    private final HttpHeaders headers = new HttpHeaders();

    public Refused(HttpStatus status, Reason reason, String detail) {
        super(status, ProblemDetail.forStatusAndDetail(status, detail), null);
        getBody().setProperty("reason", reason);
    }

    public static Refused signedOut() {
        return new Refused(HttpStatus.UNAUTHORIZED, Reason.SIGNED_OUT, "Sign in first.");
    }

    public static Refused tooMany(long secondsLeft) {
        Refused e = new Refused(HttpStatus.TOO_MANY_REQUESTS, Reason.TOO_MANY, "Too many tries. Wait a while, then try again.");
        e.headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, secondsLeft)));
        return e;
    }

    @Override
    public HttpHeaders getHeaders() {
        return headers;
    }
}
