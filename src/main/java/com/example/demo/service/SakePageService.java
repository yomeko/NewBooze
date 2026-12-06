package com.example.demo.service;

import com.example.demo.model.Sake;
import com.example.demo.model.SakePage;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * 日本酒の紹介文、飲み方、料理、購入リンクを取得する。
 * 管理画面で保存したDBの情報を優先し、既存銘柄はJSONの紹介情報を使う。
 * 登録した詳細情報は基本情報と同じトランザクションでDBへ保存する。
 */
@Service
public class SakePageService {
    private final Map<Long, SakePage> pages;
    private final ObjectMapper mapper;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public SakePageService(ObjectMapper mapper, Resource source) throws IOException {
        this(mapper, source, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public SakePageService(ObjectMapper mapper,
            @Value("${app.sake-pages:classpath:data/sake-pages.json}") Resource source, org.springframework.jdbc.core.JdbcTemplate jdbc) throws IOException {
        this.mapper = mapper;
        this.jdbc = jdbc;
        Map<Long, SakePage> loaded = new LinkedHashMap<>();
        // JSONを読み終えたら入力を自動で閉じる。同じ銘柄IDが2件あれば起動時にエラーを出す。
        try (var input = source.getInputStream()) {
            for (SakePage page : mapper.readValue(input, SakePage[].class)) {
                if (loaded.putIfAbsent(page.id(), page) != null)
                    throw new IllegalArgumentException("日本酒IDが重複しています: " + page.id());
            }
        }
        pages = Map.copyOf(loaded);
    }

    /**
     * 銘柄IDに対応する紹介情報を返す。紹介情報や表示名が未登録ならDBの情報で補う。
     */
    public SakePage pageFor(Sake sake) {
        if (jdbc != null) {
            var saved = jdbc.query("SELECT detail_json FROM sake_page_details WHERE sake_id = ?",
                    (row, index) -> mapper.readValue(row.getString(1), SakePage.class), sake.id());
            if (!saved.isEmpty()) return saved.getFirst();
        }
        return fallbackPage(sake);
    }

    /** 一覧の容量・掲載価格は、表示対象の紹介情報だけを一括取得して作る。 */
    public Map<Long, List<SakePage.Price>> cardPrices(List<Sake> catalog) {
        return pricesForIds(catalog.stream().map(Sake::id).toList());
    }

    /** 価格での絞り込み・並び替えより前に、候補の容量別価格を一括取得する。 */
    public Map<Long, List<SakePage.Price>> pricesForIds(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<Long, SakePage> saved = new LinkedHashMap<>();
        if (jdbc != null) {
            new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(jdbc).query(
                    "SELECT sake_id, detail_json FROM sake_page_details WHERE sake_id IN (:ids)",
                    Map.of("ids", ids),
                    (org.springframework.jdbc.core.RowCallbackHandler) row -> saved.put(row.getLong("sake_id"),
                            mapper.readValue(row.getString("detail_json"), SakePage.class)));
        }
        Map<Long, List<SakePage.Price>> prices = new LinkedHashMap<>();
        for (long id : ids) {
            SakePage page = saved.containsKey(id) ? saved.get(id) : pages.get(id);
            prices.put(id, page == null ? List.of() : page.prices());
        }
        return Map.copyOf(prices);
    }

    /** 特集では全登録銘柄を扱うため、管理画面で保存した紹介情報を一括取得する。 */
    public List<SakePage> pagesForCatalog(List<Sake> catalog) {
        if (catalog.isEmpty()) return List.of();
        Map<Long, SakePage> saved = new LinkedHashMap<>();
        if (jdbc != null) {
            jdbc.query("SELECT sake_id, detail_json FROM sake_page_details", row -> {
                saved.put(row.getLong("sake_id"), mapper.readValue(row.getString("detail_json"), SakePage.class));
            });
        }
        return catalog.stream().map(sake -> {
            SakePage page = saved.get(sake.id());
            return page == null ? fallbackPage(sake) : page;
        }).toList();
    }

    private SakePage fallbackPage(Sake sake) {
        // DBに保存した紹介がなければ初期データを使い、どちらにもなければ銘柄名・酒蔵だけを返す。
        SakePage page = pages.getOrDefault(sake.id(), new SakePage(sake.id(), sake.name(), "",
                sake.breweryName(), null, null, null, null, null, null, null, null, null));
        if (!page.name().isEmpty()) return page;
        return new SakePage(page.id(), sake.name(), page.introduction(), page.brewery(),
                page.taste(), page.aroma(), page.prices(), page.drinking(), page.food(),
                page.recommendedFor(), page.officialUrl(), page.similarIds(), page.purchaseLinks());
    }
    /** 登録フォームの紹介情報を、基本情報と同じDBに保存する。 */
    public void save(SakePage page) {
        jdbc.update("INSERT INTO sake_page_details (sake_id, detail_json) VALUES (?, ?)",
                page.id(), mapper.writeValueAsString(page));
    }
}
