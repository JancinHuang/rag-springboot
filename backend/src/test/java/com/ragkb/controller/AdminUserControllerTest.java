package com.ragkb.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.common.ConflictException;
import com.ragkb.common.GlobalExceptionHandler;
import com.ragkb.common.NotFoundException;
import com.ragkb.dto.AdminUserResponse;
import com.ragkb.dto.PageResponse;
import com.ragkb.security.AuthenticatedUser;
import com.ragkb.service.AdminUserService;

class AdminUserControllerTest {

    private AdminUserService adminUserService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        adminUserService = mock(AdminUserService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AdminUserController(adminUserService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(
                        new ObjectMapper().findAndRegisterModules()))
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private AdminUserResponse userResponse() {
        AdminUserResponse response = new AdminUserResponse();
        response.setId("u2");
        response.setUsername("bob");
        response.setRole("USER");
        response.setEnabled(true);
        response.setCreatedAt(LocalDateTime.of(2027, 1, 1, 12, 0));
        return response;
    }

    private void authenticateAs(String id, String username, String role) {
        AuthenticatedUser principal = new AuthenticatedUser(id, username, role);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
    }

    @Test
    void listReturnsPageEnvelopeWithoutPasswordFields() throws Exception {
        when(adminUserService.list(1, 20, "bo", "USER", true))
                .thenReturn(new PageResponse<>(1, 20, 1, List.of(userResponse())));

        mockMvc.perform(get("/api/v1/admin/users")
                        .param("page", "1")
                        .param("size", "20")
                        .param("keyword", "bo")
                        .param("role", "USER")
                        .param("enabled", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].username").value("bob"))
                .andExpect(jsonPath("$.data.items[0].enabled").value(true))
                .andExpect(jsonPath("$.data.items[0].passwordHash").doesNotExist());
    }

    @Test
    void createReturns201() throws Exception {
        when(adminUserService.create(any())).thenReturn(userResponse());

        mockMvc.perform(post("/api/v1/admin/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"bob\",\"password\":\"secret123\",\"role\":\"USER\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value("u2"))
                .andExpect(jsonPath("$.data.username").value("bob"));
    }

    @Test
    void createDuplicateReturns409() throws Exception {
        when(adminUserService.create(any())).thenThrow(new ConflictException("Username already exists: bob"));

        mockMvc.perform(post("/api/v1/admin/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"bob\",\"password\":\"secret123\",\"role\":\"USER\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
    }

    @Test
    void updatePassesAuthenticatedActorId() throws Exception {
        authenticateAs("actor-1", "root", "ADMIN");
        AdminUserResponse updated = userResponse();
        updated.setRole("ADMIN");
        updated.setEnabled(false);
        when(adminUserService.update(eq("actor-1"), eq("u2"), any())).thenReturn(updated);

        mockMvc.perform(put("/api/v1/admin/users/u2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\",\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("ADMIN"))
                .andExpect(jsonPath("$.data.enabled").value(false));
        verify(adminUserService).update(eq("actor-1"), eq("u2"), any());
    }

    @Test
    void updateConflictReturns409() throws Exception {
        authenticateAs("u1", "root", "ADMIN");
        when(adminUserService.update(eq("u1"), eq("u1"), any()))
                .thenThrow(new ConflictException("You cannot disable your own account"));

        mockMvc.perform(put("/api/v1/admin/users/u1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409))
                .andExpect(jsonPath("$.message").value("You cannot disable your own account"));
    }

    @Test
    void updateUnknownUserReturns404() throws Exception {
        authenticateAs("u1", "root", "ADMIN");
        when(adminUserService.update(eq("u1"), eq("missing"), any()))
                .thenThrow(new NotFoundException("User not found: missing"));

        mockMvc.perform(put("/api/v1/admin/users/missing")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    void resetPasswordReturns200WithNullData() throws Exception {
        mockMvc.perform(put("/api/v1/admin/users/u2/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"new-secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").isEmpty());
        verify(adminUserService).resetPassword(eq("u2"), any());
    }

    @Test
    void resetPasswordValidationErrorReturns400() throws Exception {
        org.mockito.Mockito.doThrow(new IllegalArgumentException("password must be at least 8 characters"))
                .when(adminUserService).resetPassword(eq("u2"), any());

        mockMvc.perform(put("/api/v1/admin/users/u2/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"short\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }
}
