package com.docshare.guard;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class DocShareGuardApplication {
    public static void main(String[] args) {
        for (String key : new String[]{"APP_DB_URL", "APP_DB_USER", "APP_DB_PASSWORD"}) {
            String value = System.getenv(key);
            if (value == null || value.isBlank()) {
                throw new IllegalStateException(key + " is required");
            }
        }
        SpringApplication.run(DocShareGuardApplication.class, args);
    }
}
