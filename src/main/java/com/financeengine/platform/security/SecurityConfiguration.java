package com.financeengine.platform.security;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.util.StringUtils;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    private static final String PASSWORD_VARIABLE = "APP_PASSWORD";

    /** Stops startup before anything else is created, so a missing password is reported by its name. */
    @Bean
    static BeanFactoryPostProcessor appPasswordCheck(Environment environment) {
        return beanFactory -> {
            if (!StringUtils.hasText(environment.getProperty(PASSWORD_VARIABLE))) {
                throw new IllegalStateException("APP_PASSWORD is blank or missing. "
                        + "Set it in .env in the project root or as an environment variable.");
            }
        };
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** Also stops Spring Boot creating its own user with a password printed to the log. */
    @Bean
    UserDetailsService owner(Environment environment, PasswordEncoder encoder) {
        String hash = encoder.encode(environment.getRequiredProperty(PASSWORD_VARIABLE));
        return new InMemoryUserDetailsManager(User.withUsername("owner").password(hash).roles("OWNER").build());
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http) {
        return http
                .authorizeHttpRequests(requests -> requests
                        // Otherwise the error page of a refused request turns its 403 or 404 into 401.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/liveness",
                                "/actuator/health/readiness").permitAll()
                        .anyRequest().authenticated())
                .httpBasic(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // A browser resends Basic credentials by itself. spa() keeps the token in a readable cookie.
                // Without a session every request counts as a new login, and a login replaces the token:
                // a GET in flight would then get a POST refused.
                .csrf(csrf -> csrf.spa()
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy()))
                // The site loads nothing from another host and has no inline script (ADR 0018).
                .headers(headers -> headers
                        .contentSecurityPolicy(policy -> policy.policyDirectives("default-src 'self'")))
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .build();
    }
}
