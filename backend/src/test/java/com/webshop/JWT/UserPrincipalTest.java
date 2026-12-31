package com.webshop.JWT;

import com.webshop.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;

import static com.webshop.support.TestData.aUser;
import static com.webshop.support.TestData.withId;
import static org.assertj.core.api.Assertions.assertThat;

class UserPrincipalTest {

    @Test
    void copiesIdentity_andPrefixesTheRoleForSpringSecurity() {
        User admin = withId(aUser().named("boss").withPasswordHash("bcrypt-hash").admin().build(), 1L);

        UserPrincipal principal = new UserPrincipal(admin);

        assertThat(principal.getId()).isEqualTo(1L);
        assertThat(principal.getUsername()).isEqualTo("boss");
        assertThat(principal.getPassword()).isEqualTo("bcrypt-hash");
        assertThat(principal.isEnabled()).isTrue();
        assertThat(principal.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_ADMIN");
    }

    @Test
    void disabledUser_isNotEnabled() {
        User user = withId(aUser().build(), 2L);
        user.disable();

        assertThat(new UserPrincipal(user).isEnabled()).isFalse();
    }
}
