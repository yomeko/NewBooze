package com.example.demo.service;

import com.example.demo.dto.AdminPairingForm;
import com.example.demo.model.SakePage;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 銘柄の詳細情報に含まれる料理例とは別に、管理者が追加した紹介を扱う。 */
@Service
public class PairingService {
    private final JdbcTemplate jdbc;

    public PairingService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Item(String category, String name, String description, String referenceUrl) {}

    @Transactional
    public long register(AdminPairingForm form) {
        String url = SakePage.url(form.getReferenceUrl());
        var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO pairing_items (category, name, description, reference_url)
                    VALUES (?, ?, ?, ?)
                    """, java.sql.Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, form.getCategory());
            statement.setString(2, form.getName().strip());
            statement.setString(3, form.getDescription().strip());
            statement.setString(4, url.isEmpty() ? null : url);
            return statement;
        }, keys);
        Number id = keys.getKey();
        if (id == null) throw new org.springframework.dao.DataRetrievalFailureException("登録IDを取得できません");
        return id.longValue();
    }

    @Transactional(readOnly = true)
    public List<Item> items() {
        return jdbc.query("""
                SELECT category, name, description, reference_url FROM pairing_items ORDER BY id DESC
                """, (rs, row) -> new Item(rs.getString("category"), rs.getString("name"),
                rs.getString("description"), safeLink(rs.getString("reference_url"))));
    }

    // 外部で変更された不正なURLがあっても、紹介文と他の項目は表示する。
    private static String safeLink(String url) {
        try {
            return SakePage.url(url);
        } catch (IllegalArgumentException ex) {
            return "";
        }
    }
}
