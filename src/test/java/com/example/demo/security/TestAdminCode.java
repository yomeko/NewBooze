package com.example.demo.security;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;

public final class TestAdminCode {
    private TestAdminCode() {}

    public static String enroll(Path directory, Long id) throws Exception {
        byte[] key = new byte[20];
        new SecureRandom().nextBytes(key);
        Files.write(directory.resolve(id + ".key"), Base64.getEncoder().encode(key));
        return AdminTotp.generate(key, Instant.now().getEpochSecond() / 30);
    }
}
