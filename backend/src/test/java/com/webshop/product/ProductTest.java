package com.webshop.product;

import com.webshop.category.Category;
import com.webshop.common.exceptions.DomainValidationException;
import com.webshop.common.exceptions.InsufficientStockException;
import com.webshop.common.exceptions.ResourceConflictException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static com.webshop.support.TestData.aProduct;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductTest {

    @Nested
    class Creation {

        @Test
        void newProduct_isActive_withNormalizedNameAndDescription() {
            Product product = aProduct()
                    .named("  Trail   Runner ")
                    .withDescription("  Light and  fast  ")
                    .build();

            assertThat(product.isActive()).isTrue();
            assertThat(product.getName()).isEqualTo("Trail Runner");
            assertThat(product.getDescription()).isEqualTo("Light and  fast");
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\n"})
        void blankDescription_isStoredAsNull(String description) {
            Product product = aProduct().withDescription(description).build();

            assertThat(product.getDescription()).isNull();
        }

        @Test
        void price_isStoredWithExactlyTwoDecimals() {
            Product product = aProduct().withPrice("99.9").build();

            assertThat(product.getPrice()).isEqualByComparingTo("99.90");
            assertThat(product.getPrice().scale()).isEqualTo(2);
        }

        @Test
        void zeroStock_isAllowed() {
            assertThat(aProduct().withStock(0).build().getStock()).isZero();
        }

        @Test
        void negativeStock_isRejected() {
            assertThatThrownBy(() -> aProduct().withStock(-1).build())
                    .isInstanceOf(DomainValidationException.class)
                    .hasMessageContaining("negative");
        }

        @Test
        void missingStock_isRejected() {
            Category shoes = new Category("Shoes");

            assertThatThrownBy(() -> new Product("Shoe", null, new BigDecimal("10.00"), null, shoes))
                    .isInstanceOf(DomainValidationException.class)
                    .hasMessageContaining("Stock is required");
        }

        @Test
        void missingCategory_isRejected() {
            assertThatThrownBy(() -> new Product("Shoe", null, new BigDecimal("10.00"), 1, null))
                    .isInstanceOf(DomainValidationException.class)
                    .hasMessageContaining("Category");
        }

        @Test
        void archivedCategory_isRejected() {
            Category archived = new Category("Shoes");
            archived.archive();

            assertThatThrownBy(() -> aProduct().in(archived).build())
                    .isInstanceOf(ResourceConflictException.class)
                    .hasMessageContaining("archived");
        }

        @Test
        void nameOfMaxLength_isAccepted() {
            String name = "a".repeat(Product.MAX_NAME_LENGTH);

            assertThat(aProduct().named(name).build().getName()).hasSize(Product.MAX_NAME_LENGTH);
        }

        @Test
        void nameOneOverMaxLength_isRejected() {
            String name = "a".repeat(Product.MAX_NAME_LENGTH + 1);

            assertThatThrownBy(() -> aProduct().named(name).build())
                    .isInstanceOf(DomainValidationException.class);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        void blankName_isRejected(String name) {
            assertThatThrownBy(() -> aProduct().named(name).build())
                    .isInstanceOf(DomainValidationException.class)
                    .hasMessageContaining("blank");
        }

        @Test
        void descriptionOfMaxLength_isAccepted_andOneMoreIsRejected() {
            String longest = "d".repeat(Product.MAX_DESCRIPTION_LENGTH);
            String tooLong = "d".repeat(Product.MAX_DESCRIPTION_LENGTH + 1);

            assertThat(aProduct().withDescription(longest).build().getDescription()).hasSize(2000);
            assertThatThrownBy(() -> aProduct().withDescription(tooLong).build())
                    .isInstanceOf(DomainValidationException.class);
        }
    }

    @Nested
    class ChangePrice {

        @ParameterizedTest(name = "price {0} is rejected")
        @ValueSource(strings = {"0", "0.00", "-0.01", "9.999", "10.001"})
        void invalidPrices_areRejected(String price) {
            Product product = aProduct().build();

            assertThatThrownBy(() -> product.changePrice(new BigDecimal(price)))
                    .isInstanceOf(DomainValidationException.class);
        }

        @Test
        void missingPrice_isRejected() {
            Product product = aProduct().build();

            assertThatThrownBy(() -> product.changePrice(null))
                    .isInstanceOf(DomainValidationException.class);
        }

        @Test
        void trailingZeros_areAccepted() {
            Product product = aProduct().build();

            product.changePrice(new BigDecimal("10.500"));

            assertThat(product.getPrice()).isEqualByComparingTo("10.50");
        }

        @Test
        void largestSupportedPrice_isAccepted() {
            Product product = aProduct().build();

            product.changePrice(new BigDecimal("99999999999999999.99"));

            assertThat(product.getPrice().precision()).isEqualTo(Product.PRICE_PRECISION);
        }

        @Test
        void oneDigitMoreThanTheColumnHolds_isRejected() {
            Product product = aProduct().build();

            assertThatThrownBy(() -> product.changePrice(new BigDecimal("999999999999999999.99")))
                    .isInstanceOf(DomainValidationException.class)
                    .hasMessageContaining("range");
        }

        @Test
        void failedChange_keepsTheOldPrice() {
            Product product = aProduct().withPrice("20.00").build();

            assertThatThrownBy(() -> product.changePrice(new BigDecimal("9.999")))
                    .isInstanceOf(DomainValidationException.class);
            assertThat(product.getPrice()).isEqualByComparingTo("20.00");
        }
    }

    @Nested
    class DecreaseStock {

        @Test
        void reducesTheStock() {
            Product product = aProduct().withStock(5).build();

            product.decreaseStock(3);

            assertThat(product.getStock()).isEqualTo(2);
        }

        @Test
        void exactlyTheWholeStock_leavesZero() {
            Product product = aProduct().withStock(5).build();

            product.decreaseStock(5);

            assertThat(product.getStock()).isZero();
        }

        @Test
        void moreThanAvailable_throwsWithDetails_andKeepsTheStock() {
            Product product = aProduct().withStock(2).build();

            assertThatThrownBy(() -> product.decreaseStock(3))
                    .isInstanceOfSatisfying(InsufficientStockException.class, error -> {
                        assertThat(error.getRequested()).isEqualTo(3);
                        assertThat(error.getAvailable()).isEqualTo(2);
                    });
            assertThat(product.getStock()).isEqualTo(2);
        }

        @ParameterizedTest
        @ValueSource(ints = {0, -1})
        void nonPositiveQuantity_isRejected(int quantity) {
            Product product = aProduct().withStock(5).build();

            assertThatThrownBy(() -> product.decreaseStock(quantity))
                    .isInstanceOf(DomainValidationException.class);
            assertThat(product.getStock()).isEqualTo(5);
        }

        @Test
        void archivedProduct_cannotBeSold() {
            Product product = aProduct().withStock(5).build();
            product.archive();

            assertThatThrownBy(() -> product.decreaseStock(1))
                    .isInstanceOf(ResourceConflictException.class);
            assertThat(product.getStock()).isEqualTo(5);
        }
    }

    @Nested
    class IncreaseStock {

        @Test
        void addsToTheStock() {
            Product product = aProduct().withStock(5).build();

            product.increaseStock(3);

            assertThat(product.getStock()).isEqualTo(8);
        }

        @Test
        void worksOnArchivedProducts_becauseReturnedItemsComeBackAnyway() {
            Product product = aProduct().withStock(5).build();
            product.archive();

            product.increaseStock(2);

            assertThat(product.getStock()).isEqualTo(7);
        }

        @Test
        void overflow_isRejected_andKeepsTheStock() {
            Product product = aProduct().withStock(Integer.MAX_VALUE - 1).build();

            assertThatThrownBy(() -> product.increaseStock(2))
                    .isInstanceOf(DomainValidationException.class);
            assertThat(product.getStock()).isEqualTo(Integer.MAX_VALUE - 1);
        }

        @Test
        void nonPositiveQuantity_isRejected() {
            Product product = aProduct().build();

            assertThatThrownBy(() -> product.increaseStock(0))
                    .isInstanceOf(DomainValidationException.class);
        }
    }

    @Nested
    class AdjustStock {

        @ParameterizedTest(name = "{0} {1} = {2}")
        @CsvSource({
                "10,   5, 15",
                "10,  -3,  7",
                "10, -10,  0"
        })
        void appliesTheDelta(int stock, int delta, int expected) {
            Product product = aProduct().withStock(stock).build();

            product.adjustStock(delta);

            assertThat(product.getStock()).isEqualTo(expected);
        }

        @Test
        void zeroDelta_isRejected() {
            Product product = aProduct().build();

            assertThatThrownBy(() -> product.adjustStock(0))
                    .isInstanceOf(DomainValidationException.class);
        }

        @Test
        void belowZero_isRejected_andKeepsTheStock() {
            Product product = aProduct().withStock(10).build();

            assertThatThrownBy(() -> product.adjustStock(-11))
                    .isInstanceOf(DomainValidationException.class)
                    .hasMessageContaining("below zero");
            assertThat(product.getStock()).isEqualTo(10);
        }

        @Test
        void overflow_isRejected() {
            Product product = aProduct().withStock(Integer.MAX_VALUE).build();

            assertThatThrownBy(() -> product.adjustStock(1))
                    .isInstanceOf(DomainValidationException.class);
        }
    }

    @Nested
    class Lifecycle {

        @Test
        void archive_makesTheProductInactive() {
            Product product = aProduct().build();

            product.archive();

            assertThat(product.isActive()).isFalse();
            assertThat(product.getStatus()).isEqualTo(ProductStatus.ARCHIVED);
        }

        @Test
        void activate_withAnActiveCategory_makesItActiveAgain() {
            Product product = aProduct().build();
            product.archive();

            product.activate();

            assertThat(product.isActive()).isTrue();
        }

        @Test
        void activate_whileTheCategoryIsArchived_isRejected() {
            Product product = aProduct().build();
            product.archive();
            product.getCategory().archive();

            assertThatThrownBy(product::activate)
                    .isInstanceOf(ResourceConflictException.class);
            assertThat(product.isActive()).isFalse();
        }

        @Test
        void changeCategory_toAnotherActiveCategory() {
            Product product = aProduct().build();
            Category bags = new Category("Bags");

            product.changeCategory(bags);

            assertThat(product.getCategory()).isSameAs(bags);
        }

        @Test
        void changeCategory_toAnArchivedOne_isRejected_andKeepsTheOldCategory() {
            Product product = aProduct().build();
            Category original = product.getCategory();
            Category archived = new Category("Old Stock");
            archived.archive();

            assertThatThrownBy(() -> product.changeCategory(archived))
                    .isInstanceOf(ResourceConflictException.class);
            assertThat(product.getCategory()).isSameAs(original);
        }
    }
}
