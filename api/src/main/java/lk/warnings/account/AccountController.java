package lk.warnings.account;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lk.warnings.account.Codes.Purpose;
import lk.warnings.account.Users.User;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
class AccountController {
    static final String EMAIL = "[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}@[A-Za-z0-9-]{1,63}(\\.[A-Za-z0-9-]{1,63})+";

    record CodeRequest(@NotNull @Size(max = 254) @Pattern(regexp = EMAIL) String email, @NotNull @Pattern(regexp = "en|si|ta") String language) {}

    record NewPassword(@NotNull @Size(max = 254) @Pattern(regexp = EMAIL) String email, @NotNull @Pattern(regexp = "[0-9]{6}") String code,
                       @NotNull @Size(max = 200) String password) {}

    record SignIn(@NotNull @Size(max = 254) @Pattern(regexp = EMAIL) String email, @NotNull @Size(max = 200) String password) {}

    record Deletion(@NotNull @Size(max = 200) String password) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Session(@Schema(description = "Missing when nobody is signed in", requiredMode = Schema.RequiredMode.NOT_REQUIRED) String email,
                   @Schema(description = "The admin's pages ask this. The server checks it again on every request") boolean admin) {}

    private final AccountService accounts;

    AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    /** Open to guests: the website asks this first, which also gives the browser its XSRF-TOKEN cookie. */
    @GetMapping("/session")
    Session session(HttpServletRequest request) {
        return SignedIn.user(request).map(this::session).orElse(new Session(null, false));
    }

    @PostMapping("/session")
    Session signIn(@Valid @RequestBody SignIn body, HttpServletRequest request, HttpServletResponse response) {
        User user = accounts.signIn(body.email(), body.password(), request.getRemoteAddr());
        SignedIn.begin(user, request, response);
        accounts.signedIn(user, request);
        return session(user);
    }

    @DeleteMapping("/session")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void signOut(HttpServletRequest request, HttpServletResponse response) {
        SignedIn.user(request).ifPresent(user -> accounts.signingOut(user, request, response));
        SignedIn.end(request, response);
    }

    @PostMapping("/account/code")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void signUpCode(@Valid @RequestBody CodeRequest body, HttpServletRequest request) {
        accounts.sendCode(Purpose.SIGN_UP, body.email(), body.language(), request.getRemoteAddr());
    }

    @PostMapping("/account")
    @ResponseStatus(HttpStatus.CREATED)
    Session signUp(@Valid @RequestBody NewPassword body, HttpServletRequest request, HttpServletResponse response) {
        User user = accounts.signUp(body.email(), body.code(), body.password(), request.getRemoteAddr());
        SignedIn.begin(user, request, response);
        accounts.signedIn(user, request);
        return session(user);
    }

    @PostMapping("/password/code")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void resetCode(@Valid @RequestBody CodeRequest body, HttpServletRequest request) {
        accounts.sendCode(Purpose.RESET, body.email(), body.language(), request.getRemoteAddr());
    }

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resetPassword(@Valid @RequestBody NewPassword body, HttpServletRequest request, HttpServletResponse response) {
        accounts.resetPassword(body.email(), body.code(), body.password(), request.getRemoteAddr());
        SignedIn.end(request, response);
    }

    /** A POST because it carries the password, and some proxies drop the body of a DELETE. */
    @PostMapping("/me/delete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@Valid @RequestBody Deletion body, HttpServletRequest request, HttpServletResponse response) {
        accounts.delete(SignedIn.userId(request), body.password());
        SignedIn.end(request, response);
    }

    private Session session(User user) {
        return new Session(user.email(), accounts.isAdmin(user));
    }
}
