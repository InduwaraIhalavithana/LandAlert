package lk.warnings.account;

import lk.warnings.web.Refused;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration
class SecurityConfig {
    /**
     * Everything under /api/v1/me needs an account. Other addresses stay open, so that a wrong one still gives 404 or 405;
     * AccessTest fails when an open one is not on its list.
     */
    @Bean
    SecurityFilterChain security(HttpSecurity http, AccountService accounts, @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors)
            throws Exception {
        return http
            .authorizeHttpRequests(a -> a.requestMatchers("/api/v1/me", "/api/v1/me/**").authenticated().anyRequest().permitAll())
            // The XSRF-TOKEN cookie and X-XSRF-TOKEN header, which Angular handles by itself.
            .csrf(CsrfConfigurer::spa)
            .addFilterBefore(new SignedIn(accounts), AnonymousAuthenticationFilter.class)
            .exceptionHandling(e -> e
                .authenticationEntryPoint((request, response, why) -> errors.resolveException(request, response, null, AccountService.signedOut()))
                .accessDeniedHandler((request, response, why) -> errors.resolveException(request, response, null,
                    new Refused(HttpStatus.FORBIDDEN, Refused.Reason.BAD_TOKEN, "Reload the page and try again."))))
            // nginx sends the other security headers. Answers must not stay in a shared browser's cache.
            .headers(h -> h.defaultsDisabled().cacheControl(Customizer.withDefaults()))
            .requestCache(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .build();
    }

    /** bcrypt. The name of the method is stored with each hash, so it can be changed later. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }
}
