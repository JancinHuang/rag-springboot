package com.ragkb.security;

/**
 * Authenticated principal built only from a verified JWT's claims. Controllers receive it
 * with {@code @AuthenticationPrincipal AuthenticatedUser user} and pass {@code user.id()}
 * to services; async paths must receive the identity as a method argument because
 * SecurityContextHolder is not propagated to executor threads.
 */
public record AuthenticatedUser(String id, String username, String role) {

    public boolean isAdmin() {
        return "ADMIN".equals(role);
    }
}
