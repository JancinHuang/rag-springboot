package com.ragkb.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.ragkb.dto.DashboardOverviewResponse;
import com.ragkb.dto.DashboardOverviewResponse.DailyCount;
import com.ragkb.repository.DashboardRepository;
import com.ragkb.repository.DocumentRepository;

/**
 * Aggregates dashboard metrics from MySQL metadata, retrieval logs and feedback.
 */
@Service
public class DashboardService {

    private static final int TREND_DAYS = 7;
    private static final int RECENT_CONVERSATIONS = 5;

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
        response.setDailyTrend(buildTrend());
        response.setRecentConversations(dashboardRepository.findRecentConversations(RECENT_CONVERSATIONS));
        return response;
    }

    private List<DailyCount> buildTrend() {
        LocalDate today = LocalDate.now();
        LocalDate from = today.minusDays(TREND_DAYS - 1L);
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

    private double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
