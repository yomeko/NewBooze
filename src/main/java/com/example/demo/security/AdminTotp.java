package com.example.demo.security;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Base64;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** 管理者ごとに別鍵を使う。RFC 6238（SHA-1、30秒、6桁）。鍵と使用済み時刻はGit管理外。 */
public class AdminTotp {
    private final Path directory;
    private final Clock clock;

    public AdminTotp(Path directory, Clock clock) {
        this.directory = directory;
        this.clock = clock;
    }

    public synchronized boolean verify(Long id, String code) {
        if (id == null || code == null || !code.matches("[0-9]{6}")) return false;
        Path keyFile = directory.resolve(id + ".key");
        try {
            if (!Files.isRegularFile(keyFile, LinkOption.NOFOLLOW_LINKS)) return false;
            byte[] key = Base64.getDecoder().decode(Files.readString(keyFile).strip());
            if (key.length != 20) return false;
            long now = clock.instant().getEpochSecond() / 30;
            long matched = -1;
            for (long step = now - 1; step <= now + 1; step++) {
                if (MessageDigest.isEqual(generate(key, step).getBytes(StandardCharsets.US_ASCII),
                        code.getBytes(StandardCharsets.US_ASCII))) matched = step;
            }
            if (matched < 0) return false;
            // ロックは置換しない専用ファイルに取り、成功した時刻だけを原子的に保存する。
            try (var file = FileChannel.open(directory.resolve(id + ".lock"), StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS); var lock = file.lock()) {
                Path last = directory.resolve(id + ".step");
                if (Files.exists(last) && Long.parseLong(Files.readString(last).strip()) >= matched) return false;
                Path next = Files.createTempFile(directory, "step-", ".tmp");
                try {
                    Files.writeString(next, Long.toString(matched));
                    Files.move(next, last, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } finally {
                    Files.deleteIfExists(next);
                }
                return true;
            }
        } catch (GeneralSecurityException | IOException | IllegalArgumentException | java.nio.channels.OverlappingFileLockException ex) {
            return false;
        }
    }

    static String generate(byte[] key, long step) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(key, "HmacSHA1"));
        byte[] result = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
        int offset = result[result.length - 1] & 15;
        int value = ByteBuffer.wrap(result, offset, 4).getInt() & Integer.MAX_VALUE;
        return String.format(Locale.ROOT, "%06d", value % 1_000_000);
    }
}
