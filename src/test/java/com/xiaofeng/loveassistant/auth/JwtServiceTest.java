package com.xiaofeng.loveassistant.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        AuthProperties props = new AuthProperties();
        props.setJwtSecret("this-is-a-test-jwt-secret-with-minimum-32-chars!!");
        props.setTokenTtlSeconds(600);
        jwtService = new JwtService(props, new ObjectMapper());
    }

    @Test
    void shouldCreateTokenWithUserIdAndUsername() {
        String token = jwtService.createToken(1L, "huzixin");
        assertNotNull(token);
        String[] parts = token.split("\\.");
        assertEquals(3, parts.length);
    }

    @Test
    void shouldParseValidToken() {
        String token = jwtService.createToken(42L, "alice");
        AuthUser user = jwtService.parseToken(token);
        assertNotNull(user);
        assertEquals(42L, user.userId());
        assertEquals("alice", user.username());
    }

    @Test
    void shouldRejectTamperedToken() {
        String token = jwtService.createToken(1L, "testuser");
        String[] parts = token.split("\\.");
        String tampered = parts[0] + "." + parts[1] + ".tampered-signature";
        AuthUser user = jwtService.parseToken(tampered);
        assertNull(user);
    }

    @Test
    void shouldRejectExpiredToken() throws InterruptedException {
        AuthProperties fastExpireProps = new AuthProperties();
        fastExpireProps.setJwtSecret("this-is-a-test-jwt-secret-with-minimum-32-chars!!");
        fastExpireProps.setTokenTtlSeconds(1);
        JwtService fastJwt = new JwtService(fastExpireProps, new ObjectMapper());

        String token = fastJwt.createToken(1L, "testuser");
        Thread.sleep(1500);
        AuthUser user = fastJwt.parseToken(token);
        assertNull(user);
    }

    @Test
    void shouldRejectShortSecret() {
        AuthProperties badProps = new AuthProperties();
        badProps.setJwtSecret("short");
        JwtService badJwt = new JwtService(badProps, new ObjectMapper());

        assertThrows(IllegalStateException.class, () -> badJwt.createToken(1L, "user"));
    }
}
