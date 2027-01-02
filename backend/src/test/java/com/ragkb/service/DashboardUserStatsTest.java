package com.ragkb.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.dto.DashboardOverviewResponse;
import com.ragkb.dto.DashboardOverviewResponse.DailyUserCount;
import com.ragkb.dto.DashboardOverviewResponse.RoleCount;
import com.ragkb.repository.DashboardRepository;

class DashboardUserStatsTest {

    @Test
    void overviewIncludesUserAggregatesZeroFilledAndNoRecentConversations() throws Exception {
        DashboardRepository repository = mock(DashboardRepository.class);
        DashboardService service = new DashboardService(repository);
        LocalDate today = LocalDate.now();
        LocalDate from = today.minusDays(6);
        when(repository.countUsers()).thenReturn(12L);
        when(repository.countActiveUsers(any(LocalDate.class))).thenReturn(5L);
        when(repository.countUsersByRole()).thenReturn(List.of(new RoleCount("USER", 11L)));
        when(repository.countUsersByDay(any(LocalDate.class)))
                .thenReturn(Map.of(from.plusDays(1), 2L));

        DashboardOverviewResponse overview = service.overview();

        assertEquals(12L, overview.getUsersTotal());
        assertEquals(5L, overview.getActiveUsers7d());
        ArgumentCaptor<LocalDate> fromCaptor = ArgumentCaptor.forClass(LocalDate.class);
        verify(repository).countActiveUsers(fromCaptor.capture());
        assertEquals(from, fromCaptor.getValue());

        assertEquals(2, overview.getRoleDistribution().size());
        assertEquals("ADMIN", overview.getRoleDistribution().get(0).getRole());
        assertEquals(0L, overview.getRoleDistribution().get(0).getCount());
        assertEquals("USER", overview.getRoleDistribution().get(1).getRole());
        assertEquals(11L, overview.getRoleDistribution().get(1).getCount());

        assertEquals(7, overview.getNewUsersTrend().size());
        assertEquals(from.toString(), overview.getNewUsersTrend().get(0).getDate());
        assertEquals(0L, overview.getNewUsersTrend().get(0).getCount());
        assertEquals(2L, overview.getNewUsersTrend().get(1).getCount());
        DailyUserCount last = overview.getNewUsersTrend().get(6);
        assertEquals(today.toString(), last.getDate());
        assertEquals(0L, last.getCount());
        assertEquals(7, overview.getDailyTrend().size());

        String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(overview);
        assertFalse(json.contains("recentConversations"));
        assertFalse(json.contains("sessionId"));
        assertTrue(json.contains("\"usersTotal\":12"));
        assertTrue(json.contains("\"activeUsers7d\":5"));
    }
}
