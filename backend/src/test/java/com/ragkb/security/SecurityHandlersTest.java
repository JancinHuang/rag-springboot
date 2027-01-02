package com.ragkb.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

class SecurityHandlersTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SecurityResponseWriter writer = new SecurityResponseWriter(objectMapper);
    private final RestAuthenticationEntryPoint entryPoint = new RestAuthenticationEntryPoint(writer);
    private final RestAccessDeniedHandler deniedHandler = new RestAccessDeniedHandler(writer);

    @Test
    void entryPointWithoutTokenWrites401EnvelopeAndBearerChallenge() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/conversations");
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(request, response, null);

        assertEquals(401, response.getStatus());
        assertEquals("Bearer", response.getHeader(HttpHeaders.WWW_AUTHENTICATE));
        assertTrue(response.getContentType().startsWith("application/json"));
        JsonNode body = objectMapper.readTree(response.getContentAsString());
        assertEquals(401, body.get("code").asInt());
        assertEquals("Authentication is required", body.get("message").asText());
        assertTrue(body.get("data").isNull());
    }

    @Test
    void entryPointWithInvalidTokenUsesInvalidTokenChallenge() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/conversations");
        request.setAttribute(JwtAuthenticationFilter.INVALID_TOKEN_ATTRIBUTE, Boolean.TRUE);
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(request, response, null);

        assertEquals(401, response.getStatus());
        assertEquals("Bearer error=\"invalid_token\"", response.getHeader(HttpHeaders.WWW_AUTHENTICATE));
        JsonNode body = objectMapper.readTree(response.getContentAsString());
        assertEquals(401, body.get("code").asInt());
        assertEquals("The access token is invalid or expired", body.get("message").asText());
        assertNull(body.get("data").textValue());
    }

    @Test
    void accessDeniedHandlerWrites403Envelope() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/admin/users");
        MockHttpServletResponse response = new MockHttpServletResponse();

        deniedHandler.handle(request, response, new AccessDeniedException("denied"));

        assertEquals(403, response.getStatus());
        assertNull(response.getHeader(HttpHeaders.WWW_AUTHENTICATE));
        JsonNode body = objectMapper.readTree(response.getContentAsString());
        assertEquals(403, body.get("code").asInt());
        assertEquals("You do not have permission to access this resource", body.get("message").asText());
        assertTrue(body.get("data").isNull());
    }
}
