package com.marketscout.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
public class SecurityBeansConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    public DummyHashProvider dummyHashProvider(PasswordEncoder passwordEncoder) {
        String dummyHash = passwordEncoder.encode("marketscout-dummy-constant-for-timing-defense-2026");
        return new DummyHashProvider(dummyHash);
    }

    public record DummyHashProvider(String dummyHash) {}
}
