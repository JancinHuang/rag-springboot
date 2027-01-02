package com.ragkb.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.ragkb.common.UserRole;
import com.ragkb.dto.DashboardOverviewResponse;
import com.ragkb.dto.DashboardOverviewResponse.DailyCount;
import com.ragkb.dto.DashboardOverviewResponse.DailyUserCount;
import com.ragkb.dto.DashboardOverviewResponse.RoleCount;
import com.ragkb.repository.DashboardRepository;
import com.ragkb.repository.DocumentRepository;

/**
 * Aggregates dashboard metrics from MySQL metadata, retrieval logs, feedback and user
 * aggregates. Only aggregate numbers are returned: no conversation titles, message content
 * or session ids (recentConversations was removed for the per-user privacy boundary).
 */
@Service
public class DashboardService {

    private static final int TREND_DAYS = 7;

    private final DashboardRepository dashboardRepository;

    public DashboardService(DashboardRepository dashboardRepository) {
        this.dashboardRepository = dashboardRepository;
    }

    public DashboardOverviewResponse overview() {
        DashboardOverviewResponse response = new DashboardOverviewResponse();
        response.setKnowledgeBases(dashboardRepository.countKnowledgeBases());
        response.setDocuments(dashboardRepository.countDocuments());
        response.setDocumentsReady(dashboardRepository.countDocumentsByStatus(DocumentRepository.STATUS_READY));
        response.setDocumentsFailed(dashboardRepository.countDocumentsByStatus(DocumentRepository.STATUS_FAILED));
        response.setDocumentsProcessing(dashboardRepository.countDocumentsProcessing());
        response.setConversations(dashboardRepository.countConversations());
        response.setMessages(dashboardRepository.countMessages());
        response.setAssistantMessages(dashboardRepository.countMessagesByRole("assistant"));
        response.setFeedbackUp(dashboardRepository.countFeedback("UP"));
        response.setFeedbackDown(dashboardRepository.countFeedback("DOWN"));
        response.setRetrievalLogs(dashboardRepository.countRetrievalLogs());
        response.setChatRetrievalLogs(dashboardRepository.countChatRetrievalLogs());

        double[] avg = dashboardRepository.averageTimings();
        if (avg != null) {
            response.setAvgRecallMs(round1(avg[0]));
            response.setAvgRerankMs(round1(avg[1]));
            response.setAvgTtftMs(round1(avg[2]));
            response.setAvgTotalMs(round1(avg[3]));
        }
        response.setP95TotalMs(dashboardRepository.p95TotalMs());
        response.setModeDistribution(dashboardRepository.countRetrievalByMode());

        LocalDate today = LocalDate.now();
        LocalDate from = today.minusDays(TREND_DAYS - 1L);
        response.setDailyTrend(buildTrend(from));

        // User-dimension aggregates (numbers only; no conversation content).
        response.setUsersTotal(dashboardRepository.countUsers());
        response.setActiveUsers7d(dashboardRepository.countActiveUsers(from));
        response.setRoleDistribution(buildRoleDistribution());
        response.setNewUsersTrend(buildNewUsersTrend(from));
        return response;
    }

    private List<DailyCount> buildTrend(LocalDate from) {
        Map<LocalDate, Long> messages = dashboardRepository.countMessagesByDay(from);
        Map<LocalDate, Long> retrievals = dashboardRepository.countRetrievalsByDay(from);
        List<DailyCount> trend = new ArrayList<>(TREND_DAYS);
        for (int i = 0; i < TREND_DAYS; i++) {
            LocalDate date = from.plusDays(i);
            trend.add(new DailyCount(date.toString(),
                    messages.getOrDefault(date, 0L), retrievals.getOrDefault(date, 0L)));
        }
        return trend;
    }

    private List<RoleCount> buildRoleDistribution() {
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put(UserRole.ADMIN.name(), 0L);
        counts.put(UserRole.USER.name(), 0L);
        for (RoleCount row : dashboardRepository.countUsersByRole()) {
            counts.put(row.getRole(), row.getCount());
        }
        List<RoleCount> result = new ArrayList<>(counts.size());
        for (Map.Entry<String, Long> entry : counts.entrySet()) {
            result.add(new RoleCount(entry.getKey(), entry.getValue()));
        }
        return result;
    }

    private List<DailyUserCount> buildNewUsersTrend(LocalDate from) {
        Map<LocalDate, Long> counts = dashboardRepository.countUsersByDay(from);
        List<DailyUserCount> trend = new ArrayList<>(TREND_DAYS);
        for (int i = 0; i < TREND_DAYS; i++) {
            LocalDate date = from.plusDays(i);
            trend.add(new DailyUserCount(date.toString(), counts.getOrDefault(date, 0L)));
        }
        return trend;
    }

    private double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
