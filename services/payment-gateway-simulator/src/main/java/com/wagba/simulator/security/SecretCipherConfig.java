package com.wagba.simulator.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SecretCipherConfig {

    @Bean
    public SecretCipher secretCipher(@Value("${wagba.simulator.encryption-key}") String key) {
        return new SecretCipher(key);
    }
}