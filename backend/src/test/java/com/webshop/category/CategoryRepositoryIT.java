package com.webshop.category;

import com.webshop.common.persistence.ConstraintViolations;
import com.webshop.config.JpaAuditingConfig;
import com.webshop.support.TestcontainersConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfig.class, JpaAuditingConfig.class})
class CategoryRepositoryIT {

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void existsByNameIgnoreCase_matchesAnyCase() {
        categoryRepository.saveAndFlush(new Category("Shoes"));

        assertThat(categoryRepository.existsByNameIgnoreCase("sHoEs")).isTrue();
        assertThat(categoryRepository.existsByNameIgnoreCase("Bags")).isFalse();
    }

    @Test
    void existsByNameIgnoreCaseAndIdNot_ignoresTheCategoryItself() {
        Category shoes = categoryRepository.saveAndFlush(new Category("Shoes"));
        Category bags = categoryRepository.saveAndFlush(new Category("Bags"));

        assertThat(categoryRepository.existsByNameIgnoreCaseAndIdNot("SHOES", shoes.getId())).isFalse();
        assertThat(categoryRepository.existsByNameIgnoreCaseAndIdNot("SHOES", bags.getId())).isTrue();
    }

    @Test
    void uniqueIndex_rejectsTheSameNameInAnotherCase_andTheServiceRecognisesIt() {
        categoryRepository.saveAndFlush(new Category("Shoes"));

        assertThatThrownBy(() -> categoryRepository.saveAndFlush(new Category("shoes")))
                .isInstanceOfSatisfying(DataIntegrityViolationException.class, error ->
                        assertThat(ConstraintViolations.isViolationOf(error, "uk_categories_name")).isTrue());
    }

    @Test
    void checkConstraint_rejectsAnUnknownStatus() {
        String insertWithBadStatus = "INSERT INTO categories (name, status, created_at, updated_at) "
                + "VALUES ('Hats', 'DELETED', now(), now())";

        assertThatThrownBy(() -> jdbc.update(insertWithBadStatus))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void findByIdAndStatus_findsOnlyTheRequestedStatus() {
        Category shoes = categoryRepository.saveAndFlush(new Category("Shoes"));
        shoes.archive();
        categoryRepository.flush();

        assertThat(categoryRepository.findByIdAndStatus(shoes.getId(), CategoryStatus.ACTIVE)).isEmpty();
        assertThat(categoryRepository.findByIdAndStatus(shoes.getId(), CategoryStatus.ARCHIVED)).isPresent();
    }

    @Test
    void findAllByStatus_pagesOnlyThatStatus() {
        categoryRepository.saveAndFlush(new Category("Bags"));
        categoryRepository.saveAndFlush(new Category("Hats"));
        categoryRepository.saveAndFlush(new Category("Shoes"));
        Category archived = categoryRepository.saveAndFlush(new Category("Winter Boots"));
        archived.archive();
        categoryRepository.flush();

        Page<Category> firstPage = categoryRepository.findAllByStatus(
                CategoryStatus.ACTIVE, PageRequest.of(0, 2, Sort.by("name")));

        assertThat(firstPage.getTotalElements()).isEqualTo(3);
        assertThat(firstPage.getContent()).extracting(Category::getName).containsExactly("Bags", "Hats");
    }

    @Test
    void auditing_fillsTimestamps_andVersionStartsAtZero() {
        Category saved = categoryRepository.saveAndFlush(new Category("Shoes"));

        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(saved.getVersion()).isZero();
    }
}
