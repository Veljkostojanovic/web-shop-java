package com.webshop.JWT;

import com.webshop.user.User;
import io.jsonwebtoken.MalformedJwtException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import static com.webshop.support.TestData.aUser;
import static com.webshop.support.TestData.withId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JwtAuthFilterTest {

    @Mock
    private JwtService jwtService;

    @Mock
    private UserDetailsService userDetailsService;

    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private final MockFilterChain chain = new MockFilterChain();

    private JwtAuthFilter filter() {
        return new JwtAuthFilter(jwtService, userDetailsService);
    }

    private static UserPrincipal principal(boolean active) {
        User user = withId(aUser().named("ana").build(), 7L);
        if (!active) {
            user.disable();
        }
        return new UserPrincipal(user);
    }

    private static Authentication currentAuthentication() {
        return SecurityContextHolder.getContext().getAuthentication();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void withoutAuthorizationHeader_theRequestContinuesAnonymously() throws Exception {
        filter().doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(currentAuthentication()).isNull();
        verifyNoInteractions(jwtService, userDetailsService);
    }

    @Test
    void nonBearerHeader_isIgnored() throws Exception {
        request.addHeader(HttpHeaders.AUTHORIZATION, "Basic YW5hOnBhc3N3b3Jk");

        filter().doFilter(request, response, chain);

        assertThat(currentAuthentication()).isNull();
        verifyNoInteractions(jwtService, userDetailsService);
    }

    @Test
    void validToken_authenticatesTheUser_withTheirRole() throws Exception {
        UserPrincipal ana = principal(true);
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer good-token");
        when(jwtService.extractUsername("good-token")).thenReturn("ana");
        when(userDetailsService.loadUserByUsername("ana")).thenReturn(ana);

        filter().doFilter(request, response, chain);

        Authentication authentication = currentAuthentication();
        assertThat(authentication).isNotNull();
        assertThat(authentication.isAuthenticated()).isTrue();
        assertThat(authentication.getPrincipal()).isSameAs(ana);
        assertThat(authentication.getCredentials()).isNull();
        assertThat(authentication.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_USER");
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void validTokenOfADisabledUser_doesNotAuthenticate() throws Exception {
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer good-token");
        when(jwtService.extractUsername("good-token")).thenReturn("ana");
        when(userDetailsService.loadUserByUsername("ana")).thenReturn(principal(false));

        filter().doFilter(request, response, chain);

        assertThat(currentAuthentication()).isNull();
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void invalidToken_leavesTheRequestAnonymous_insteadOfFailingIt() throws Exception {
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer broken");
        when(jwtService.extractUsername("broken")).thenThrow(new MalformedJwtException("bad token"));

        filter().doFilter(request, response, chain);

        assertThat(currentAuthentication()).isNull();
        assertThat(chain.getRequest()).isNotNull();
        verifyNoInteractions(userDetailsService);
    }

    @Test
    void tokenOfADeletedUser_leavesTheRequestAnonymous() throws Exception {
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer good-token");
        when(jwtService.extractUsername("good-token")).thenReturn("ghost");
        when(userDetailsService.loadUserByUsername("ghost")).thenThrow(new UsernameNotFoundException("User not found"));

        filter().doFilter(request, response, chain);

        assertThat(currentAuthentication()).isNull();
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void anAlreadyAuthenticatedRequest_isLeftAlone() throws Exception {
        Authentication existing = new TestingAuthenticationToken("someone", null, "ROLE_ADMIN");
        SecurityContextHolder.getContext().setAuthentication(existing);
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer good-token");

        filter().doFilter(request, response, chain);

        assertThat(currentAuthentication()).isSameAs(existing);
        verifyNoInteractions(jwtService, userDetailsService);
    }
}
