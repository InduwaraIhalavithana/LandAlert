package lk.warnings.account;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lk.warnings.account.Users.User;
import lk.warnings.web.Refused;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Who is signed in. A session holds the account's id and password version, never the email address. On every request the account
 * is looked up again, so a session that slipped in while the account was being deleted or its password reset is worth nothing.
 */
public class SignedIn extends OncePerRequestFilter {
    private static final String USER = SignedIn.class.getName(), ADMIN = USER + ".admin";
    private static final HttpSessionSecurityContextRepository SESSION = new HttpSessionSecurityContextRepository();

    private final AccountService accounts;

    SignedIn(AccountService accounts) {
        this.accounts = accounts;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication who = SecurityContextHolder.getContext().getAuthentication();
        if (who != null) {
            Optional<User> user = accounts.current(Long.parseLong(who.getName()), (Integer) who.getDetails());
            if (user.isPresent()) {
                request.setAttribute(USER, user.get());
                request.setAttribute(ADMIN, accounts.isAdmin(user.get()));
            } else end(request, response);
        }
        chain.doFilter(request, response);
    }

    static Optional<User> user(HttpServletRequest request) {
        return Optional.ofNullable((User) request.getAttribute(USER));
    }

    /** For the other features: whose data this request may touch. */
    public static long userId(HttpServletRequest request) {
        return user(request).orElseThrow(Refused::signedOut).id();
    }

    static boolean isAdmin(HttpServletRequest request) {
        return Boolean.TRUE.equals(request.getAttribute(ADMIN));
    }

    /** Always starts a new session, so an id planted in the browser beforehand is of no use. */
    static void begin(User user, HttpServletRequest request, HttpServletResponse response) {
        end(request, response);
        var who = UsernamePasswordAuthenticationToken.authenticated(String.valueOf(user.id()), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
        who.setDetails(user.passwordVersion());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(who);
        SecurityContextHolder.setContext(context);
        SESSION.saveContext(context, request, response);
    }

    static void end(HttpServletRequest request, HttpServletResponse response) {
        new SecurityContextLogoutHandler().logout(request, response, null);
        request.removeAttribute(USER);
        request.removeAttribute(ADMIN);
    }
}
