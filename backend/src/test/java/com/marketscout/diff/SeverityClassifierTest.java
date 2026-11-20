package com.marketscout.diff;

import com.marketscout.extract.PlanTier;
import com.marketscout.extract.PricingModel;
import com.marketscout.extract.PricingSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SeverityClassifierTest {

    private SeverityClassifier classifier;

    @BeforeEach
    void setUp() {
        classifier = new SeverityClassifier();
    }

    @Test
    @DisplayName("Monthly price change >= 10% is HIGH severity")
    void monthlyPriceChangeTenPercentIsHigh() {
        PricingDiff diffHigh = new PricingDiff(
            List.of(new PriceChange("pro", "Pro", PriceField.MONTHLY, new BigDecimal("49.00"), new BigDecimal("39.00"),
                new BigDecimal("-10.00"), new BigDecimal("-20.41"))),
            List.of(), List.of(), List.of(), List.of(), List.of(), null
        );
        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of());
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of());

        assertEquals(Severity.HIGH, classifier.classify(s1, s2, diffHigh));

        // Exactly 10.00%
        PricingDiff diffTen = new PricingDiff(
            List.of(new PriceChange("pro", "Pro", PriceField.MONTHLY, new BigDecimal("100.00"), new BigDecimal("110.00"),
                new BigDecimal("10.00"), new BigDecimal("10.00"))),
            List.of(), List.of(), List.of(), List.of(), List.of(), null
        );
        assertEquals(Severity.HIGH, classifier.classify(s1, s2, diffTen));
    }

    @Test
    @DisplayName("Monthly price change < 10% is MEDIUM severity")
    void monthlyPriceChangeUnderTenPercentIsMedium() {
        PricingDiff diffMed = new PricingDiff(
            List.of(new PriceChange("pro", "Pro", PriceField.MONTHLY, new BigDecimal("100.00"), new BigDecimal("105.00"),
                new BigDecimal("5.00"), new BigDecimal("5.00"))),
            List.of(), List.of(), List.of(), List.of(), List.of(), null
        );
        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of());
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of());

        assertEquals(Severity.MEDIUM, classifier.classify(s1, s2, diffMed));
    }

    @Test
    @DisplayName("Tier added or removed is HIGH severity")
    void tierAddedOrRemovedIsHigh() {
        PricingDiff diffAdded = new PricingDiff(
            List.of(), List.of(new TierRef("enterprise", "Enterprise")), List.of(), List.of(), List.of(), List.of(), null
        );
        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of());
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of());
        assertEquals(Severity.HIGH, classifier.classify(s1, s2, diffAdded));

        PricingDiff diffRemoved = new PricingDiff(
            List.of(), List.of(), List.of(new TierRef("starter", "Starter")), List.of(), List.of(), List.of(), null
        );
        assertEquals(Severity.HIGH, classifier.classify(s1, s2, diffRemoved));
    }

    @Test
    @DisplayName("Currency change is HIGH severity")
    void currencyChangeIsHigh() {
        PricingDiff diffCurrency = new PricingDiff(
            List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), new CurrencyChange("USD", "EUR")
        );
        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of());
        PricingSnapshot s2 = new PricingSnapshot("EUR", null, List.of());
        assertEquals(Severity.HIGH, classifier.classify(s1, s2, diffCurrency));
    }

    @Test
    @DisplayName("Pricing model change (e.g. paid to FREE or CUSTOM) is HIGH severity")
    void pricingModelChangeIsHigh() {
        PricingDiff diffModel = new PricingDiff(
            List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null,
            List.of(new PricingModelChange("pro", "Pro", PricingModel.FLAT, PricingModel.FREE))
        );
        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of());
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of());
        assertEquals(Severity.HIGH, classifier.classify(s1, s2, diffModel));
    }

    @Test
    @DisplayName("Tier renamed is MEDIUM severity")
    void tierRenamedIsMedium() {
        PricingDiff diffRename = new PricingDiff(
            List.of(), List.of(), List.of(), List.of(new TierRename("pro", "Pro", "pro-plus", "Pro Plus")),
            List.of(), List.of(), null
        );
        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of());
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of());
        assertEquals(Severity.MEDIUM, classifier.classify(s1, s2, diffRename));
    }

    @Test
    @DisplayName("Feature removed is MEDIUM severity")
    void featureRemovedIsMedium() {
        PricingDiff diffFeatRemoved = new PricingDiff(
            List.of(), List.of(), List.of(), List.of(), List.of(),
            List.of(new FeatureChange("pro", "Pro", "Phone support")), null
        );
        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of());
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of());
        assertEquals(Severity.MEDIUM, classifier.classify(s1, s2, diffFeatRemoved));
    }

    @Test
    @DisplayName("Features added only is LOW severity")
    void featuresAddedOnlyIsLow() {
        PricingDiff diffFeatAdded = new PricingDiff(
            List.of(), List.of(), List.of(), List.of(),
            List.of(new FeatureChange("pro", "Pro", "AI Assistant")), List.of(), null
        );
        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of());
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of());
        assertEquals(Severity.LOW, classifier.classify(s1, s2, diffFeatAdded));
    }

    @Test
    @DisplayName("Billing note changed is LOW severity")
    void billingNoteChangedIsLow() {
        PricingDiff diffEmpty = new PricingDiff(
            List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null
        );
        PricingSnapshot s1 = new PricingSnapshot("USD", "Billed monthly", List.of());
        PricingSnapshot s2 = new PricingSnapshot("USD", "Billed annually", List.of());
        assertEquals(Severity.LOW, classifier.classify(s1, s2, diffEmpty));
    }
}
