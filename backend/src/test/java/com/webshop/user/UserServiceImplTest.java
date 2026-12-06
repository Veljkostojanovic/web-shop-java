package com.webshop.user;

import com.webshop.common.exceptions.BadRequestException;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.common.exceptions.ResourceNotFoundException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.sql.SQLException;
import java.util.Optional;

import static com.webshop.support.TestData.aUser;
import static com.webshop.support.TestData.withId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private UserServiceImpl service;

    private static DataIntegrityViolationException violationOf(String constraint) {
        SQLException sqlError = new SQLException("duplicate key value violates unique constraint");
        return new DataIntegrityViolationException("could not execute statement",
                new ConstraintViolationException("could not execute statement", sqlError, constraint));
    }

    @Nested
    class CreateUser {

        @Test
        void normalizesTheIdentity_andAlwaysCreatesARegularUser() {
            when(userRepository.existsByEmail("ana@test.local")).thenReturn(false);
            when(userRepository.existsByUsername("ana")).thenReturn(false);
            when(userRepository.saveAndFlush(any(User.class)))
                    .thenAnswer(invocation -> withId(invocation.getArgument(0, User.class), 1L));

            UserResponse created = service.createUser(" Ana@Test.LOCAL ", "  ANA ", "hash");

            ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
            verify(userRepository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getRole()).isEqualTo(UserRole.USER);
            assertThat(saved.getValue().getPasswordHash()).isEqualTo("hash");
            assertThat(created.id()).isEqualTo(1L);
            assertThat(created.email()).isEqualTo("ana@test.local");
            assertThat(created.username()).isEqualTo("ana");
        }

        @Test
        void takenEmail_isAConflict_andNothingIsSaved() {
            when(userRepository.existsByEmail("ana@test.local")).thenReturn(true);

            assertThatThrownBy(() -> service.createUser("ana@test.local", "ana", "hash"))
                    .isInstanceOf(ResourceConflictException.class)
                    .hasMessage("Email is already registered");
            verify(userRepository, never()).saveAndFlush(any());
        }

        @Test
        void takenUsername_isAConflict_andNothingIsSaved() {
            when(userRepository.existsByEmail("ana@test.local")).thenReturn(false);
            when(userRepository.existsByUsername("ana")).thenReturn(true);

            assertThatThrownBy(() -> service.createUser("ana@test.local", "ana", "hash"))
                    .isInstanceOf(ResourceConflictException.class)
                    .hasMessage("Username is already taken");
            verify(userRepository, never()).saveAndFlush(any());
        }

        @Test
        void lostRaceOnEmail_isTranslatedIntoTheSameConflict() {
            when(userRepository.existsByEmail("ana@test.local")).thenReturn(false);
            when(userRepository.existsByUsername("ana")).thenReturn(false);
            when(userRepository.saveAndFlush(any(User.class))).thenThrow(violationOf("uk_users_email"));

            assertThatThrownBy(() -> service.createUser("ana@test.local", "ana", "hash"))
                    .isInstanceOf(ResourceConflictException.class)
                    .hasMessage("Email is already registered");
        }

        @Test
        void lostRaceOnUsername_isTranslatedIntoTheSameConflict() {
            when(userRepository.existsByEmail("ana@test.local")).thenReturn(false);
            when(userRepository.existsByUsername("ana")).thenReturn(false);
            when(userRepository.saveAndFlush(any(User.class))).thenThrow(violationOf("uk_users_username"));

            assertThatThrownBy(() -> service.createUser("ana@test.local", "ana", "hash"))
                    .isInstanceOf(ResourceConflictException.class)
                    .hasMessage("Username is already taken");
        }

        @Test
        void anyOtherConstraintViolation_isNotHidden() {
            DataIntegrityViolationException unexpected = violationOf("ck_users_role");
            when(userRepository.existsByEmail("ana@test.local")).thenReturn(false);
            when(userRepository.existsByUsername("ana")).thenReturn(false);
            when(userRepository.saveAndFlush(any(User.class))).thenThrow(unexpected);

            assertThatThrownBy(() -> service.createUser("ana@test.local", "ana", "hash"))
                    .isSameAs(unexpected);
        }
    }

    @Nested
    class Lookups {

        @Test
        void currentUser_thatNoLongerExists_isNotFound() {
            when(userRepository.findById(7L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getCurrentUser(7L))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void findByEmail_normalizesTheInput() {
            when(userRepository.findByEmail("ana@test.local"))
                    .thenReturn(Optional.of(withId(aUser().named("ana").build(), 3L)));

            assertThat(service.findUserByEmail("  ANA@test.local ").id()).isEqualTo(3L);
        }

        @Test
        void findByUsername_normalizesTheInput() {
            when(userRepository.findByUsername("ana"))
                    .thenReturn(Optional.of(withId(aUser().named("ana").build(), 3L)));

            assertThat(service.findUserByUsername(" Ana ").username()).isEqualTo("ana");
        }

        @Test
        void unknownEmail_isNotFound() {
            when(userRepository.findByEmail("ghost@test.local")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.findUserByEmail("ghost@test.local"))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested
    class Listing {

        @Test
        void sortingByAFieldOutsideTheAllowList_isRejected() {
            Pageable sneaky = PageRequest.of(0, 20, Sort.by("passwordHash"));

            assertThatThrownBy(() -> service.getAllUsers(sneaky))
                    .isInstanceOf(BadRequestException.class);
            verify(userRepository, never()).findAll(any(Pageable.class));
        }

        @Test
        void withoutSort_sortsById_soPagesAreStable() {
            when(userRepository.findAll(any(Pageable.class))).thenReturn(Page.empty());

            service.getAllUsers(PageRequest.of(0, 20));

            ArgumentCaptor<Pageable> used = ArgumentCaptor.forClass(Pageable.class);
            verify(userRepository).findAll(used.capture());
            Sort.Order byId = used.getValue().getSort().getOrderFor("id");
            assertThat(byId).isNotNull();
            assertThat(byId.getDirection()).isEqualTo(Sort.Direction.ASC);
        }
    }

    @Nested
    class EnablingAndDisabling {

        @Test
        void adminCannotDisableTheirOwnAccount() {
            assertThatThrownBy(() -> service.disableUser(1L, 1L))
                    .isInstanceOf(BadRequestException.class);
            verifyNoInteractions(userRepository);
        }

        @Test
        void disablingAnotherUser_marksThemDisabled() {
            User user = withId(aUser().build(), 5L);
            when(userRepository.findById(5L)).thenReturn(Optional.of(user));

            service.disableUser(5L, 1L);

            assertThat(user.isActive()).isFalse();
        }

        @Test
        void enabling_reactivatesTheUser() {
            User user = withId(aUser().build(), 5L);
            user.disable();
            when(userRepository.findById(5L)).thenReturn(Optional.of(user));

            service.enableUser(5L);

            assertThat(user.isActive()).isTrue();
        }

        @Test
        void disablingAnUnknownUser_isNotFound() {
            when(userRepository.findById(5L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.disableUser(5L, 1L))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }
}
