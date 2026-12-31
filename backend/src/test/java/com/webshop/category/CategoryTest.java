package com.webshop.category;

import com.webshop.common.exceptions.DomainValidationException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CategoryTest {

    @Nested
    class Creation {

        @Test
        void newCategory_isActive() {
            Category category = new Category("Shoes");

            assertThat(category.isActive()).isTrue();
            assertThat(category.getStatus()).isEqualTo(CategoryStatus.ACTIVE);
            assertThat(category.getName()).isEqualTo("Shoes");
        }

        @Test
        void name_isTrimmedAndWhitespaceCollapsed() {
            Category category = new Category("    Running\t\t\t\t   \n\n\n Shoes   ");

            assertThat(category.getName()).isEqualTo("Running Shoes");
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"      ", "\t\n"})
        void blankName_isRejected(String name) {
            assertThatThrownBy(() -> new Category(name))
                    .isInstanceOf(DomainValidationException.class)
                    .hasMessage("Category name cannot be blank");
        }

        @Test
        void nameOfMaxLength_isAccepted() {
            String name = "a".repeat(Category.MAX_NAME_LENGTH);

            Category category = new Category(name);

            assertThat(category.getName()).hasSize(Category.MAX_NAME_LENGTH);
        }

        @Test
        void nameOneOverMaxLength_isRejected() {
            String name = "a".repeat(Category.MAX_NAME_LENGTH + 1);

            assertThatThrownBy(() -> new Category(name))
                    .isInstanceOf(DomainValidationException.class)
                    .hasMessage("Category name cannot exceed " + Category.MAX_NAME_LENGTH + " characters");
        }

        @Test
        void length_isCheckedAfterNormalization() {
            String name = "        " + "a".repeat(Category.MAX_NAME_LENGTH) + "       \t\t\t";

            Category category = new Category(name);

            assertThat(category.getName()).hasSize(Category.MAX_NAME_LENGTH);
        }
    }

    @Nested
    class Rename {

        @Test
        void rename_normalizeString() {
            Category category = new Category("Shoes");

            category.rename(" \t\t\t   Running Shoes \t\t\n");

            assertThat(category.getName()).isEqualTo("Running Shoes");
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"\t\t\t\n\n", "       ", "\n\n"})
        void invalidRenameBlankStrings_isRejectedAndKeepsOldName(String name) {
            Category category = new Category("Shoes");

            assertThatThrownBy(() -> category.rename(name))
                    .isInstanceOf(DomainValidationException.class);
            assertThat(category.getName()).isEqualTo("Shoes");
        }

        @Test
        void invalidRenameExceedsMaxLength_isRejectedAndKeepsOldName() {
            Category category = new Category("Shoes");
            String newName = "a".repeat(Category.MAX_NAME_LENGTH + 1);

            assertThatThrownBy(() -> category.rename(newName))
                    .isInstanceOf(DomainValidationException.class);

            assertThat(category.getName()).isEqualTo("Shoes");
        }
    }

    @Nested
    class Status {

        @Test
        void archive_makesTheCategoryInactive() {
            Category category = new Category("Shoes");

            category.archive();

            assertThat(category.isActive()).isFalse();
            assertThat(category.getStatus()).isEqualTo(CategoryStatus.ARCHIVED);
        }

        @Test
        void activate_makesTheCategoryActive() {
            Category category = new Category("Shoes");

            category.archive();

            category.activate();

            assertThat(category.isActive()).isTrue();
            assertThat(category.getStatus()).isEqualTo(CategoryStatus.ACTIVE);
        }

        @Test
        void archive_twice_staysArchivedWithoutError() {
            Category category = new Category("Shoes");

            category.archive();
            category.archive();

            assertThat(category.isActive()).isFalse();
            assertThat(category.getStatus()).isEqualTo(CategoryStatus.ARCHIVED);
        }

        @Test
        void activate_twice_staysActivatedWithoutError() {
            Category category = new Category("Shoes");

            category.activate();
            category.activate();

            assertThat(category.isActive()).isTrue();
            assertThat(category.getStatus()).isEqualTo(CategoryStatus.ACTIVE);
        }
    }
}