package com.example.demo.service;

import com.example.demo.dto.SakePageDto;
import com.example.demo.model.Sake;
import com.example.demo.model.SakePriceComparison;
import com.example.demo.repository.SakeRepository;
import com.example.demo.repository.SakeTagRepository;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 検索・詳細・ホーム・診断で使う日本酒の情報を、データベースから取り出す。
 * DB保存用のentity.Sakeを、表示と点数計算に使いやすいmodel.Sakeへ変換する。
 * {@code @Transactional}(readOnly = true)は、この処理でデータを変更せず読み取ることを示す。
 */
@Service
public class SakeCatalogService {
    private static final int PAGE_SIZE = 6;
    private static final int RANKING_PAGE_SIZE = 10;
    private static final int FEATURED_SIZE = 4;
    private static final Sort CATALOG_ORDER = Sort.by(Sort.Direction.ASC, "id");

    private final SakeRepository sakeRepository;
    private final SakeTagRepository sakeTagRepository;
    private final ProductImagePublicationService productImages;
    private final SakePageService pages;

    public SakeCatalogService(SakeRepository sakeRepository,
                              SakeTagRepository sakeTagRepository) {
        this(sakeRepository, sakeTagRepository, ProductImagePublicationService.registeredUrls());
    }

    public SakeCatalogService(SakeRepository sakeRepository,
                              SakeTagRepository sakeTagRepository,
                              ProductImagePublicationService productImages) {
        this(sakeRepository, sakeTagRepository, productImages, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public SakeCatalogService(SakeRepository sakeRepository,
                              SakeTagRepository sakeTagRepository,
                              ProductImagePublicationService productImages, SakePageService pages) {
        this.sakeRepository = sakeRepository;
        this.sakeTagRepository = sakeTagRepository;
        this.productImages = productImages;
        this.pages = pages;
    }

    /**
     * 余分な空白を除き、入力された条件に合う銘柄を6件ずつ取得する。
     * 指定ページが範囲を超えた場合は最後のページを使い、件数とページ情報も返す。
     */
    @Transactional(readOnly = true)
    public SakePageDto search(String keyword, String name, String type, Integer minPrice, Integer maxPrice,
                              String taste, String sortOrder, int requestedPage) {
        return search(keyword, name, type, minPrice, maxPrice, taste, sortOrder, requestedPage, null);
    }

    @Transactional(readOnly = true)
    public SakePageDto search(String keyword, String name, String type, Integer minPrice, Integer maxPrice,
                              String taste, String sortOrder, int requestedPage,
                              SearchRecommendationService.Profile profile) {
        String normalizedKeyword = emptyToNull(keyword);
        String normalizedName = emptyToNull(name);
        String normalizedType = emptyToNull(type);
        String normalizedTaste = emptyToNull(taste);
        // 半角・全角の#を除き、DBに保存されているタグ名に合わせる。
        if (normalizedKeyword != null && (normalizedKeyword.startsWith("#") || normalizedKeyword.startsWith("＃"))) {
            normalizedKeyword = emptyToNull(normalizedKeyword.substring(1));
            // 味わいが未指定ならタグ条件へ移し、商品説明などの部分一致検索を避ける。
            // 味わいが指定済みの場合はその条件を維持し、キーワードとの両方で絞り込む。
            if (normalizedTaste == null) {
                normalizedTaste = normalizedKeyword;
                normalizedKeyword = null;
            }
        }
        if (minPrice != null || maxPrice != null || "priceAsc".equals(sortOrder) || "priceDesc".equals(sortOrder)) {
            return searchByPublishedPrice(normalizedKeyword, normalizedName, normalizedType,
                    minPrice, maxPrice, normalizedTaste, sortOrder, requestedPage, profile);
        }
        if ((sortOrder == null || sortOrder.equals("recommended")) && profile != null && profile.hasSignals()) {
            var eligible = sakeRepository.search(normalizedKeyword, normalizedName, normalizedType,
                    minPrice, maxPrice, normalizedTaste, Pageable.unpaged(CATALOG_ORDER)).getContent();
            return rankEligible(eligible, profile, requestedPage);
        }
        // JPAの検索開始位置はintのため、URLのページ番号をそのまま件数倍すると上限を超える。
        int pageNumber = Math.clamp(requestedPage, 0, Integer.MAX_VALUE / PAGE_SIZE);
        Page<com.example.demo.entity.Sake> page = findPage(
                normalizedKeyword, normalizedName, normalizedType, minPrice, maxPrice,
                normalizedTaste, sortOrder, pageNumber);
        int totalPages = page.getTotalPages();
        if (totalPages == 0) {
            pageNumber = 0;
        } else if (pageNumber >= totalPages) {
            pageNumber = totalPages - 1;
            page = findPage(normalizedKeyword, normalizedName, normalizedType, minPrice, maxPrice,
                    normalizedTaste, sortOrder, pageNumber);
        }
        return new SakePageDto(mapAll(page.getContent()), pageNumber,
                Math.max(1, page.getTotalPages()), page.getTotalElements());
    }

    private SakePageDto searchByPublishedPrice(String keyword, String name, String type,
            Integer minPrice, Integer maxPrice, String taste, String sortOrder, int requestedPage,
            SearchRecommendationService.Profile profile) {
        boolean priceSort = "priceAsc".equals(sortOrder) || "priceDesc".equals(sortOrder);
        var eligible = sakeRepository.search(keyword, name, type, null, null, taste,
                Pageable.unpaged(priceSort ? CATALOG_ORDER : searchSort(sortOrder))).getContent();
        var priceLists = pages == null ? Map.<Long, List<com.example.demo.model.SakePage.Price>>of()
                : pages.pricesForIds(eligible.stream().map(com.example.demo.entity.Sake::getId).toList());
        var prices = new LinkedHashMap<Long, Integer>();
        eligible.forEach(sake -> prices.put(sake.getId(), SakePriceComparison.yen(priceLists.get(sake.getId()))));
        long unconfirmed = prices.values().stream().filter(java.util.Objects::isNull).count();
        boolean priceFilter = minPrice != null || maxPrice != null;
        var filtered = new ArrayList<>(eligible.stream().filter(sake -> {
            Integer price = prices.get(sake.getId());
            return !priceFilter || price != null && (minPrice == null || price >= minPrice)
                    && (maxPrice == null || price <= maxPrice);
        }).toList());
        if (priceSort) {
            Comparator<Integer> order = "priceDesc".equals(sortOrder) ? Comparator.reverseOrder() : Comparator.naturalOrder();
            filtered.sort(Comparator.comparing((com.example.demo.entity.Sake sake) -> prices.get(sake.getId()),
                    Comparator.nullsLast(order)).thenComparingLong(com.example.demo.entity.Sake::getId));
        }
        if ((sortOrder == null || "recommended".equals(sortOrder)) && profile != null && profile.hasSignals()) {
            var ranked = rankEligible(filtered, profile, requestedPage);
            return new SakePageDto(ranked.content(), ranked.pageNumber(), ranked.totalPages(), ranked.totalElements(),
                    ranked.recommendationReasons(), unconfirmed);
        }
        int totalPages = Math.max(1, Math.ceilDiv(filtered.size(), PAGE_SIZE));
        int page = Math.clamp(requestedPage, 0, totalPages - 1);
        int start = page * PAGE_SIZE;
        return new SakePageDto(mapAll(filtered.subList(start, start + Math.min(PAGE_SIZE, filtered.size() - start))),
                page, totalPages, filtered.size(), Map.of(), unconfirmed);
    }

    private SakePageDto rankEligible(List<com.example.demo.entity.Sake> eligible,
                                     SearchRecommendationService.Profile profile, int requestedPage) {
        if (eligible.isEmpty()) return new SakePageDto(List.of(), 0, 1, 0);
        var tags = tagsBySakeId(eligible.stream().map(com.example.demo.entity.Sake::getId).toList());
        var ranked = eligible.stream()
                .map(sake -> new RankedSake(sake, profile.match(tags.getOrDefault(sake.getId(), Map.of()))))
                .sorted(Comparator.comparingDouble((RankedSake item) -> item.match().score()).reversed()
                        .thenComparingLong(item -> item.sake().getId()))
                .toList();
        int totalPages = Math.ceilDiv(ranked.size(), PAGE_SIZE);
        int page = Math.clamp(requestedPage, 0, totalPages - 1);
        int start = page * PAGE_SIZE;
        var content = new ArrayList<Sake>();
        var reasons = new LinkedHashMap<Long, String>();
        for (var item : ranked.subList(start, start + Math.min(PAGE_SIZE, ranked.size() - start))) {
            long id = item.sake().getId();
            content.add(toView(item.sake(), tags.getOrDefault(id, Map.of())));
            if (!item.match().reason().isEmpty()) reasons.put(id, item.match().reason());
        }
        return new SakePageDto(content, page, totalPages, ranked.size(), reasons);
    }

    private record RankedSake(com.example.demo.entity.Sake sake, SearchRecommendationService.Match match) {}

    /**
     * 検索条件と並び順をDBへ渡し、指定されたページ分だけ取得する。
     */
    private Page<com.example.demo.entity.Sake> findPage(String keyword, String name, String type,
                                                         Integer minPrice, Integer maxPrice,
                                                         String taste, String sortOrder,
                                                         int pageNumber) {
        return sakeRepository.search(keyword, name, type, minPrice, maxPrice, taste,
                PageRequest.of(pageNumber, PAGE_SIZE, searchSort(sortOrder)));
    }

    /** 公開レビューの平均が高い順。同点は件数が多い順、さらに同点なら銘柄ID順に固定する。 */
    @Transactional(readOnly = true)
    public Page<Sake> ranking(int requestedPage) {
        // DBへのオフセットが整数の上限を超えないようにし、範囲外なら最後のページを表示する。
        int pageNumber = Math.clamp(requestedPage, 0, Integer.MAX_VALUE / RANKING_PAGE_SIZE);
        Sort sort = searchSort("ratingDesc");
        var page = sakeRepository.findByHasPublicReviews(1, PageRequest.of(pageNumber, RANKING_PAGE_SIZE, sort));
        if (pageNumber >= Math.max(1, page.getTotalPages())) {
            pageNumber = Math.max(0, page.getTotalPages() - 1);
            page = sakeRepository.findByHasPublicReviews(1, PageRequest.of(pageNumber, RANKING_PAGE_SIZE, sort));
        }
        return new PageImpl<>(mapAll(page.getContent()), page.getPageable(), page.getTotalElements());
    }

    /**
     * 画面の並び順を、あらかじめ決めたDBの並び替え条件に変換する。
     * 知らない値はID順に戻し、同点の銘柄もIDで並べてページ間の順番を安定させる。
     */
    private Sort searchSort(String sortOrder) {
        return switch (sortOrder == null ? "recommended" : sortOrder) {
            case "ratingDesc" -> Sort.by(Sort.Order.desc("hasPublicReviews"), Sort.Order.desc("averageRating"), Sort.Order.desc("reviewCount"), Sort.Order.asc("id"));
            case "ratingAsc" -> Sort.by(Sort.Order.desc("hasPublicReviews"), Sort.Order.asc("averageRating"), Sort.Order.desc("reviewCount"), Sort.Order.asc("id"));
            case "reviewCount" -> Sort.by(Sort.Order.desc("reviewCount"), Sort.Order.desc("averageRating"), Sort.Order.asc("id"));
            case "priceAsc" -> Sort.by(Sort.Order.asc("price"), Sort.Order.asc("id"));
            case "priceDesc" -> Sort.by(Sort.Order.desc("price"), Sort.Order.asc("id"));
            case "newest" -> Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
            default -> CATALOG_ORDER;
        };
    }

    /**
     * 1銘柄の基本情報と特徴の点数を取得する。なければ空のOptionalを返す。
     * Optionalは「値があるか、ないか」を表す入れ物。
     */
    @Transactional(readOnly = true)
    public Optional<Sake> findById(long id) {
        return sakeRepository.findById(id).map(entity -> {
            Map<Long, Map<String, Integer>> tags = tagsBySakeId(List.of(entity.getId()));
            return toView(entity, tags.getOrDefault(entity.getId(), Map.of()));
        });
    }

    /**
     * 銘柄IDをランダムに並べて最大4件を選び、その銘柄だけ詳しい情報を取得する。
     */
    @Transactional(readOnly = true)
    public List<Sake> featured() {
        // IDだけを抽選し、選ばれた最大4件の詳細を取得する。
        List<Long> ids = new ArrayList<>(sakeRepository.findAllIds());
        Collections.shuffle(ids);
        List<Long> selected = ids.stream().limit(FEATURED_SIZE).toList();
        if (selected.isEmpty()) return List.of();
        var entities = new ArrayList<>(sakeRepository.findAllById(selected));
        entities.sort(java.util.Comparator.comparingInt(entity -> selected.indexOf(entity.getId())));
        return mapAll(entities);
    }

    /**
     * 診断の比較対象として、すべての銘柄をID順で取得する。
     */
    @Transactional(readOnly = true)
    public List<Sake> all() {
        return mapAll(sakeRepository.findAll(CATALOG_ORDER));
    }

    /**
     * 検索フォームの選択肢に使う、登録銘柄の酒種名を重複なしで取得する。
     */
    @Transactional(readOnly = true)
    public List<String> types() {
        return sakeRepository.findDistinctTypeNames();
    }

    @Transactional(readOnly = true)
    public List<String> tastes() {
        return sakeTagRepository.findDistinctPositiveTagNames();
    }

    /**
     * 登録銘柄の産地名を、空欄と重複を除いて取得する。
     */
    @Transactional(readOnly = true)
    public List<String> regions() {
        return sakeRepository.findDistinctRegions();
    }

    /**
     * DB保存用の銘柄一覧を、特徴の点数を含む画面用の一覧へ変換する。
     * 特徴は複数銘柄分をまとめて読み、銘柄ごとのDBへの問い合わせを減らす。
     */
    private List<Sake> mapAll(List<com.example.demo.entity.Sake> entities) {
        if (entities.isEmpty()) return List.of();
        Map<Long, Map<String, Integer>> tags = tagsBySakeId(
                entities.stream().map(com.example.demo.entity.Sake::getId).toList());
        return entities.stream()
                .map(entity -> toView(entity, tags.getOrDefault(entity.getId(), Map.of())))
                .toList();
    }

    /**
     * 「銘柄ID →（特徴名 → 点数）」という二段の対応表を作る。
     * これにより、各銘柄へその銘柄の特徴だけを結び付けられる。
     */
    private Map<Long, Map<String, Integer>> tagsBySakeId(List<Long> sakeIds) {
        return sakeTagRepository.findByIdSakeIdIn(sakeIds).stream()
                .collect(Collectors.groupingBy(
                        tag -> tag.getId().getSakeId(),
                        LinkedHashMap::new,
                        Collectors.toMap(tag -> tag.getTag().getName(),
                                tag -> tag.getScore().intValue(),
                                (left, right) -> left, LinkedHashMap::new)));
    }

    /**
     * DBの銘柄を、HTMLと診断の計算で使える読み取り用データへ移す。
     * 酒蔵が未登録なら空文字、度数や価格が未登録なら0にそろえる。
     */
    private Sake toView(com.example.demo.entity.Sake entity, Map<String, Integer> tags) {
        String breweryName = entity.getBrewery() == null ? "" : entity.getBrewery().getName();
        String breweryPrefecture = entity.getBrewery() == null
                || entity.getBrewery().getPrefecture() == null
                ? "" : entity.getBrewery().getPrefecture();
        String imageUrl = productImages.displayUrl(entity.getId(), entity.getName(), entity.getImageUrl());
        if (imageUrl == null) {
            imageUrl = researchedImage(entity.getId(), entity.getName(), entity.getRegion(), breweryName);
        }
        return new Sake(entity.getId(), entity.getName(), breweryName, breweryPrefecture,
                entity.getSakeType().getName(),
                entity.getRegion(), entity.getAbv() == null ? 0 : entity.getAbv().doubleValue(),
                entity.getPrice() == null ? 0 : entity.getPrice(), entity.getDescription(),
                imageUrl,
                Map.copyOf(tags), entity.getAverageRating(), entity.getReviewCount() == null ? 0 : entity.getReviewCount());
    }

    public String alternateImage(Sake sake) {
        String url = researchedImage(sake.id(), sake.name(), sake.region(), sake.breweryName());
        return url != null && !url.equals(sake.imageUrl()) ? url : null;
    }

    private String researchedImage(long id, String name, String region, String brewery) {
        var media = CatalogMedia.find(name, region, brewery);
        return media == null ? null : productImages.displayUrl(id, name, media.imageUrl());
    }

    /**
     * nullや空白だけの入力をnullに統一する。検索ではnullを「条件なし」として扱う。
     */
    private static String emptyToNull(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }
}
