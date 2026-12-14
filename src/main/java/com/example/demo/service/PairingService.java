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
    public void register(AdminPairingForm form) {
        String url = SakePage.url(form.getReferenceUrl());
        jdbc.update("""
                INSERT INTO pairing_items (category, name, description, reference_url)
                VALUES (?, ?, ?, ?)
                """, form.getCategory(), form.getName().strip(), form.getDescription().strip(),
                url.isEmpty() ? null : url);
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
