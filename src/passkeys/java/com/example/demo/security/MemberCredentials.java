package com.example.demo.security;

import com.example.demo.entity.User;
import com.example.demo.repository.UserRepository;
import com.yubico.webauthn.*;
import com.yubico.webauthn.data.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** WebAuthnの内部ユーザー名は不変な数値ID。端末に保存するハンドルには独立した乱数を使う。 */
@Service
public class MemberCredentials implements CredentialRepository {
    private final JdbcTemplate jdbc;
    private final UserRepository users;

    public MemberCredentials(JdbcTemplate jdbc, UserRepository users) {
        this.jdbc = jdbc;
        this.users = users;
    }

    @Override public Set<PublicKeyCredentialDescriptor> getCredentialIdsForUsername(String name) {
        return Set.copyOf(jdbc.query("SELECT credential_id FROM user_passkeys WHERE user_id=?",
                (rs, i) -> PublicKeyCredentialDescriptor.builder().id(new ByteArray(rs.getBytes(1))).build(),
                Long.valueOf(name)));
    }

    @Override public Optional<ByteArray> getUserHandleForUsername(String name) {
        return jdbc.query("SELECT user_handle FROM user_passkeys WHERE user_id=?",
                (rs, i) -> new ByteArray(rs.getBytes(1)), Long.valueOf(name)).stream().findFirst();
    }

    @Override public Optional<String> getUsernameForUserHandle(ByteArray handle) {
        return jdbc.query("SELECT user_id FROM user_passkeys WHERE user_handle=?",
                (rs, i) -> Long.toString(rs.getLong(1)), handle.getBytes()).stream().findFirst();
    }

    @Override public Optional<RegisteredCredential> lookup(ByteArray id, ByteArray handle) {
        return lookupAll(id).stream().filter(item -> item.getUserHandle().equals(handle)).findFirst();
    }

    @Override public Set<RegisteredCredential> lookupAll(ByteArray id) {
        return Set.copyOf(jdbc.query("SELECT user_handle,public_key,sign_count FROM user_passkeys WHERE credential_id=?",
                (rs, i) -> RegisteredCredential.builder().credentialId(id).userHandle(new ByteArray(rs.getBytes(1)))
                        .publicKeyCose(new ByteArray(rs.getBytes(2))).signatureCount(rs.getLong(3)).build(), id.getBytes()));
    }

    // メール、パスワードの変更・再設定後は以前のパスキーで入れない。
    static byte[] version(CustomUserDetails user) {
        try {
            return MessageDigest.getInstance("SHA-256").digest((user.getPassword() + "|" + user.getUsername())
                    .getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private CustomUserDetails current(Long id) {
        User user = users.findForProfileUpdateById(id).orElseThrow();
        if (user.isAdmin() || !user.isEmailVerified() || user.isTemporaryPassword()) throw new IllegalStateException();
        return new CustomUserDetails(user);
    }

    @Transactional
    public void replace(CustomUserDetails user, ByteArray handle, RegistrationResult key) {
        if (!MessageDigest.isEqual(version(current(user.getUserId())), version(user))) throw new IllegalStateException();
        remove(user);
        jdbc.update("INSERT INTO user_passkeys(user_id,user_handle,credential_id,public_key,sign_count,account_version) VALUES(?,?,?,?,?,?)",
                user.getUserId(), handle.getBytes(), key.getKeyId().getId().getBytes(),
                key.getPublicKeyCose().getBytes(), key.getSignatureCount(), version(user));
    }

    @Transactional
    public void remove(CustomUserDetails user) {
        if (!MessageDigest.isEqual(version(current(user.getUserId())), version(user))) throw new IllegalStateException();
        jdbc.update("DELETE FROM user_passkeys WHERE user_id=?", user.getUserId());
    }

    @Transactional
    public CustomUserDetails confirm(AssertionResult result) {
        var user = current(Long.valueOf(result.getUsername()));
        byte[] id = result.getCredential().getCredentialId().getBytes();
        var counts = jdbc.query("SELECT sign_count FROM user_passkeys WHERE user_id=? AND credential_id=? "
                        + "AND user_handle=? AND account_version=? FOR UPDATE",
                (rs, i) -> rs.getLong(1), user.getUserId(), id,
                result.getCredential().getUserHandle().getBytes(), version(user));
        long count = result.getSignatureCount();
        if (counts.size() != 1 || (count <= counts.getFirst() && counts.getFirst() != 0)) throw new IllegalStateException();
        jdbc.update("UPDATE user_passkeys SET sign_count=? WHERE credential_id=?", count, id);
        return user;
    }
}
