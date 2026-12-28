package com.blockendcall;

import io.jsonwebtoken.io.Decoders;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
@EnableCaching
public class BlockEndCallApplication {

    public static void main(String[] args) {
        SpringApplication.run(BlockEndCallApplication.class, args);
    }

    @Bean
    ApplicationRunner assertSecretsConfigured(@Value("${security.jwt.secret}") String jwtSecret) {
        return args -> {
            final byte[] keyBytes;
            try {
                keyBytes = Decoders.BASE64.decode(jwtSecret);
            } catch (RuntimeException ex) {
                throw new IllegalStateException("JWT_SECRET must be a valid Base64-encoded key", ex);
            }
            if (keyBytes.length < 32) {
                throw new IllegalStateException("JWT_SECRET must decode to at least 32 bytes");
            }
        };
    }
}
