package com.example.demo.service;

import com.example.demo.entity.Sake;
import com.example.demo.entity.SakeTag;
import com.example.demo.entity.SakeTagId;
import com.example.demo.entity.SakeType;
import com.example.demo.entity.Tag;
import com.example.demo.repository.SakeRepository;
import com.example.demo.repository.SakeTagRepository;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * DB操作を代役（mock）に置き換え、注目銘柄の抽選と検索条件の受け渡しを確認するテスト。
 * whenで代役の返答を決め、verifyでサービスが想定したDB操作を呼んだか確認する。
 */
class SakeCatalogServiceTests {
    private final SakeRepository repository = mock(SakeRepository.class);
    private final SakeTagRepository tags = mock(SakeTagRepository.class);
    private final SakePageService pages = mock(SakePageService.class);
    private final SakeCatalogService service = new SakeCatalogService(repository, tags,
            ProductImagePublicationService.registeredUrls(), pages);

    // 銘柄が0件なら空の一覧を返し、不要な詳細取得をしないことを確認する。
    @Test
    void featuredHandlesEmptyCatalogWithoutLoadingDetails() {
        when(repository.findAllIds()).thenReturn(java.util.List.of());
        org.assertj.core.api.Assertions.assertThat(service.featured()).isEmpty();
        verify(repository, never()).findAllById(any());
    }

    // 登録されている銘柄から、重複せず最大4件を抽選することを確認する。
    @Test
    void featuredSelectsAtMostFourDistinctExistingIds() {
        var ids = java.util.List.of(2L, 7L, 19L, 28L, 45L, 90L, 102L);
        when(repository.findAllIds()).thenReturn(ids);
        when(repository.findAllById(any())).thenAnswer(invocation -> {
            java.util.List<Long> selected = invocation.getArgument(0);
            org.assertj.core.api.Assertions.assertThat(selected)
                    .hasSize(4).doesNotHaveDuplicates().isSubsetOf(ids);
            return java.util.List.of();
        });
        service.featured();
        verify(repository).findAllById(any());
    }

    // 銘柄が4件未満なら、登録済みの全銘柄が抽選対象に残ることを確認する。
    @Test
    void featuredIncludesAllIdsWhenFewerThanFourExist() {
        when(repository.findAllIds()).thenReturn(java.util.List.of(7L, 19L));
        when(repository.findAllById(any())).thenAnswer(invocation -> {
            java.util.List<Long> selected = invocation.getArgument(0);
            org.assertj.core.api.Assertions.assertThat(selected).containsExactlyInAnyOrder(7L, 19L);
            return java.util.List.of();
        });
        service.featured();
        verify(repository).findAllById(any());
    }

    // 入力の前後の空白を取り除き、銘柄名とほかの検索条件を一緒にDBへ渡すことを確認する。
    @Test
    void combinesTrimmedNameWithOtherFilters() {
        var pageable = Pageable.unpaged(Sort.by("id"));
        when(repository.search("果実", "獺祭", "純米", null, null, "甘口", pageable))
                .thenReturn(Page.empty(pageable));

        service.search(" 果実 ", " 獺祭 ", "純米", 1500, 2999, "甘口", "priceAsc", 1);

        verify(repository).search("果実", "獺祭", "純米", null, null, "甘口", pageable);
    }

    // 空白だけの銘柄名は、検索条件なしのnullとして扱うことを確認する。
    @Test
    void blankNameDoesNotRestrictExistingSearch() {
        var pageable = PageRequest.of(0, 6, Sort.by(Sort.Direction.ASC, "id"));
        when(repository.search(null, null, null, null, null, null, pageable))
                .thenReturn(Page.empty(pageable));

        service.search("", "   ", "", null, null, "", "recommended", 0);

        verify(repository).search(null, null, null, null, null, null, pageable);
    }

    @Test
    void hugePageNumberKeepsJpaOffsetInRangeAndEmptyResultsStartOnFirstPage() {
        var bounded = PageRequest.of(Integer.MAX_VALUE / 6, 6, Sort.by(Sort.Direction.ASC, "id"));
        when(repository.search(null, null, null, null, null, null, bounded)).thenReturn(Page.empty(bounded));

        var result = service.search("", "", "", null, null, "", "recommended", Integer.MAX_VALUE);

        org.assertj.core.api.Assertions.assertThat(result.pageNumber()).isZero();
        org.assertj.core.api.Assertions.assertThat(result.content()).isEmpty();
    }

    @Test
    void ranksOnlyEligibleCandidatesBeforePaginationAndPreservesExplicitPriceSort() {
        var candidates = LongStream.rangeClosed(1, 8).mapToObj(this::candidate).toList();
        var ids = candidates.stream().map(Sake::getId).toList();
        var flavor = new Tag(1L, "フルーティー", "香り");
        var profile = new SearchRecommendationService.Profile(Map.of("フルーティー", 5), Map.of(), Map.of());
        when(tags.findByIdSakeIdIn(ids))
                .thenReturn(List.of(new SakeTag(new SakeTagId(8L, 1L), candidates.getLast(), flavor, (byte) 3)));
        var all = Pageable.unpaged(Sort.by("id"));
        when(repository.search("新潟", "山", "純米", null, null, "甘口", all))
                .thenReturn(new PageImpl<>(candidates));
        when(pages.pricesForIds(ids)).thenReturn(ids.stream().collect(java.util.stream.Collectors.toMap(
                id -> id, id -> List.of(new com.example.demo.model.SakePage.Price("720ml", 1500 + id.intValue())))));

        var first = service.search("新潟", "山", "純米", 1500, 2999, "甘口", "recommended", 0, profile);
        assertThat(first.totalElements()).isEqualTo(8);
        assertThat(first.content()).extracting(com.example.demo.model.Sake::id).containsExactly(8L, 1L, 2L, 3L, 4L, 5L);
        assertThat(first.recommendationReasons()).containsOnlyKeys(8L);
        var last = service.search("新潟", "山", "純米", 1500, 2999, "甘口", "recommended", 99, profile);
        assertThat(last.pageNumber()).isEqualTo(1);
        assertThat(last.content()).extracting(com.example.demo.model.Sake::id).containsExactly(6L, 7L);
        assertThat(last.recommendationReasons()).isEmpty();

        var sorted = service.search("新潟", "山", "純米", 1500, 2999, "甘口", "priceAsc", 0, profile);
        assertThat(sorted.content()).extracting(com.example.demo.model.Sake::id).containsExactly(1L, 2L, 3L, 4L, 5L, 6L);
        assertThat(sorted.recommendationReasons()).isEmpty();
    }

    @Test void publishedPriceOverridesLegacyPriceBeforeSortingFilteringAndPagination() {
        var candidates = LongStream.rangeClosed(1, 8).mapToObj(this::candidate).toList();
        candidates.forEach(sake -> sake.setPrice(999));
        var all = Pageable.unpaged(Sort.by("id"));
        when(repository.search(null, null, null, null, null, null, all)).thenReturn(new PageImpl<>(candidates));
        var prices = new java.util.LinkedHashMap<Long, List<com.example.demo.model.SakePage.Price>>();
        prices.put(1L, List.of(new com.example.demo.model.SakePage.Price("720ml", 1771)));
        prices.put(2L, List.of(new com.example.demo.model.SakePage.Price("720ml", 1600)));
        prices.put(3L, List.of(new com.example.demo.model.SakePage.Price("1800ml", 1000)));
        prices.put(4L, List.of(new com.example.demo.model.SakePage.Price("", 900)));
        prices.put(5L, List.of(new com.example.demo.model.SakePage.Price("720ml", null)));
        prices.put(6L, List.of(new com.example.demo.model.SakePage.Price("720ml", 1600)));
        when(pages.pricesForIds(anyList())).thenReturn(prices);

        var asc = service.search("", "", "", null, null, "", "priceAsc", 0);
        assertThat(asc.content()).extracting(com.example.demo.model.Sake::id).containsExactly(2L, 6L, 1L, 3L, 4L, 5L);
        assertThat(asc.priceUnconfirmedCount()).isEqualTo(5);
        var last = service.search("", "", "", null, null, "", "priceDesc", Integer.MAX_VALUE);
        assertThat(last.pageNumber()).isEqualTo(1);
        assertThat(last.content()).extracting(com.example.demo.model.Sake::id).containsExactly(7L, 8L);
        var desc = service.search("", "", "", null, null, "", "priceDesc", 0);
        assertThat(desc.content()).extracting(com.example.demo.model.Sake::id).startsWith(1L, 2L, 6L);
        var range = service.search("", "", "", 1600, 1770, "", "priceAsc", 0);
        assertThat(range.totalElements()).isEqualTo(2);
        assertThat(range.content()).extracting(com.example.demo.model.Sake::id).containsExactly(2L, 6L);
        var empty = service.search("", "", "", null, 1599, "", "priceAsc", 999);
        assertThat(empty.content()).isEmpty();
        assertThat(empty.pageNumber()).isZero();
    }

    private Sake candidate(long id) {
        var sake = new Sake();
        sake.setId(id);
        sake.setName("試験銘柄" + id);
        sake.setSakeType(new SakeType(1L, "純米"));
        return sake;
    }
}
