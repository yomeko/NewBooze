package com.example.demo.model;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class SakePriceComparisonTests {
    @Test void comparesOnlyAnExplicitUnambiguous720mlPrice() {
        assertThat(SakePriceComparison.yen(List.of(new SakePage.Price(" ７２０ mL ", 1771),
                new SakePage.Price("1800ml", 3000)))).isEqualTo(1771);
        assertThat(SakePriceComparison.yen(List.of(new SakePage.Price("", 1000),
                new SakePage.Price("四合瓶", 1700), new SakePage.Price("720ml", null)))).isNull();
        assertThat(SakePriceComparison.yen(null)).isNull();
        assertThat(SakePriceComparison.yen(List.of(new SakePage.Price("720ml", 1700),
                new SakePage.Price("720ml", 1800)))).isNull();
    }
}
