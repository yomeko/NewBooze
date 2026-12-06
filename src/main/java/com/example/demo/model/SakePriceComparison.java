package com.example.demo.model;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/** 検索の表示・価格帯・価格順で共通に使う、720ml一本の掲載価格。 */
public final class SakePriceComparison {
    private SakePriceComparison() {}

    public static Integer yen(List<SakePage.Price> prices) {
        if (prices == null) return null;
        var amounts = prices.stream().filter(price -> price != null && price.yen() != null)
                .filter(price -> Normalizer.normalize(price.volume(), Normalizer.Form.NFKC)
                        .replaceAll("\\s+", "").toLowerCase(Locale.ROOT).equals("720ml"))
                .map(SakePage.Price::yen).distinct().toList();
        // 同じ容量で異なる価格が並ぶ場合も、比較価格を推測して選ばない。
        return amounts.size() == 1 ? amounts.getFirst() : null;
    }
}
