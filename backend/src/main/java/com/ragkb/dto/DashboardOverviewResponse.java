package com.ragkb.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * Aggregated metrics for the admin dashboard overview (GET /api/v1/dashboard/overview).
 * Contains aggregate counts only: no conversation titles, message content or session ids
 * (recentConversations was removed for the per-user privacy boundary).
 */
public class DashboardOverviewResponse {

    private long knowledgeBases;
    private long documents;
    private long documentsReady;
    private long documentsProcessing;
    private long documentsFailed;
    private long conversations;
    private long messages;
    private long assistantMessages;
    private long feedbackUp;
    private long feedbackDown;
    private long retrievalLogs;
    private long chatRetrievalLogs;
    private double avgRecallMs;
    private double avgRerankMs;
    private double avgTtftMs;
    private double avgTotalMs;
    private long p95TotalMs;
    private long usersTotal;
    private long activeUsers7d;
    private List<ModeCount> modeDistribution = new ArrayList<>();
    private List<DailyCount> dailyTrend = new ArrayList<>();
    private List<RoleCount> roleDistribution = new ArrayList<>();
    private List<DailyUserCount> newUsersTrend = new ArrayList<>();

    public long getKnowledgeBases() {
        return knowledgeBases;
    }

    public void setKnowledgeBases(long knowledgeBases) {
        this.knowledgeBases = knowledgeBases;
    }

    public long getDocuments() {
        return documents;
    }

    public void setDocuments(long documents) {
        this.documents = documents;
    }

    public long getDocumentsReady() {
        return documentsReady;
    }

    public void setDocumentsReady(long documentsReady) {
        this.documentsReady = documentsReady;
    }

    public long getDocumentsProcessing() {
        return documentsProcessing;
    }

    public void setDocumentsProcessing(long documentsProcessing) {
        this.documentsProcessing = documentsProcessing;
    }

    public long getDocumentsFailed() {
        return documentsFailed;
    }

    public void setDocumentsFailed(long documentsFailed) {
        this.documentsFailed = documentsFailed;
    }

    public long getConversations() {
        return conversations;
    }

    public void setConversations(long conversations) {
        this.conversations = conversations;
    }

    public long getMessages() {
        return messages;
    }

    public void setMessages(long messages) {
        this.messages = messages;
    }

    public long getAssistantMessages() {
        return assistantMessages;
    }

    public void setAssistantMessages(long assistantMessages) {
        this.assistantMessages = assistantMessages;
    }

    public long getFeedbackUp() {
        return feedbackUp;
    }

    public void setFeedbackUp(long feedbackUp) {
        this.feedbackUp = feedbackUp;
    }

    public long getFeedbackDown() {
        return feedbackDown;
    }

    public void setFeedbackDown(long feedbackDown) {
        this.feedbackDown = feedbackDown;
    }

    public long getRetrievalLogs() {
        return retrievalLogs;
    }

    public void setRetrievalLogs(long retrievalLogs) {
        this.retrievalLogs = retrievalLogs;
    }

    public long getChatRetrievalLogs() {
        return chatRetrievalLogs;
    }

    public void setChatRetrievalLogs(long chatRetrievalLogs) {
        this.chatRetrievalLogs = chatRetrievalLogs;
    }

    public double getAvgRecallMs() {
        return avgRecallMs;
    }

    public void setAvgRecallMs(double avgRecallMs) {
        this.avgRecallMs = avgRecallMs;
    }

    public double getAvgRerankMs() {
        return avgRerankMs;
    }

    public void setAvgRerankMs(double avgRerankMs) {
        this.avgRerankMs = avgRerankMs;
    }

    public double getAvgTtftMs() {
        return avgTtftMs;
    }

    public void setAvgTtftMs(double avgTtftMs) {
        this.avgTtftMs = avgTtftMs;
    }

    public double getAvgTotalMs() {
        return avgTotalMs;
    }

    public void setAvgTotalMs(double avgTotalMs) {
        this.avgTotalMs = avgTotalMs;
    }

    public long getP95TotalMs() {
        return p95TotalMs;
    }

    public void setP95TotalMs(long p95TotalMs) {
        this.p95TotalMs = p95TotalMs;
    }

    public long getUsersTotal() {
        return usersTotal;
    }

    public void setUsersTotal(long usersTotal) {
        this.usersTotal = usersTotal;
    }

    public long getActiveUsers7d() {
        return activeUsers7d;
    }

    public void setActiveUsers7d(long activeUsers7d) {
        this.activeUsers7d = activeUsers7d;
    }

    public List<ModeCount> getModeDistribution() {
        return modeDistribution;
    }

    public void setModeDistribution(List<ModeCount> modeDistribution) {
        this.modeDistribution = modeDistribution;
    }

    public List<DailyCount> getDailyTrend() {
        return dailyTrend;
    }

    public void setDailyTrend(List<DailyCount> dailyTrend) {
        this.dailyTrend = dailyTrend;
    }

    public List<RoleCount> getRoleDistribution() {
        return roleDistribution;
    }

    public void setRoleDistribution(List<RoleCount> roleDistribution) {
        this.roleDistribution = roleDistribution;
    }

    public List<DailyUserCount> getNewUsersTrend() {
        return newUsersTrend;
    }

    public void setNewUsersTrend(List<DailyUserCount> newUsersTrend) {
        this.newUsersTrend = newUsersTrend;
    }

    public static class ModeCount {
        private String mode;
        private long count;

        public ModeCount() {
        }

        public ModeCount(String mode, long count) {
            this.mode = mode;
            this.count = count;
        }

        public String getMode() {
            return mode;
        }

        public void setMode(String mode) {
            this.mode = mode;
        }

        public long getCount() {
            return count;
        }

        public void setCount(long count) {
            this.count = count;
        }
    }

    public static class DailyCount {
        private String date;
        private long messages;
        private long retrievals;

        public DailyCount() {
        }

        public DailyCount(String date, long messages, long retrievals) {
            this.date = date;
            this.messages = messages;
            this.retrievals = retrievals;
        }

        public String getDate() {
            return date;
        }

        public void setDate(String date) {
            this.date = date;
        }

        public long getMessages() {
            return messages;
        }

        public void setMessages(long messages) {
            this.messages = messages;
        }

        public long getRetrievals() {
            return retrievals;
        }

        public void setRetrievals(long retrievals) {
            this.retrievals = retrievals;
        }
    }

    /** Role distribution entry; ADMIN and USER are always present (zero-filled). */
    public static class RoleCount {
        private String role;
        private long count;

        public RoleCount() {
        }

        public RoleCount(String role, long count) {
            this.role = role;
            this.count = count;
        }

        public String getRole() {
            return role;
        }

        public void setRole(String role) {
            this.role = role;
        }

        public long getCount() {
            return count;
        }

        public void setCount(long count) {
            this.count = count;
        }
    }

    /** Daily new-user count for the 7-day trend (zero-filled for days without sign-ups). */
    public static class DailyUserCount {
        private String date;
        private long count;

        public DailyUserCount() {
        }

        public DailyUserCount(String date, long count) {
            this.date = date;
            this.count = count;
        }

        public String getDate() {
            return date;
        }

        public void setDate(String date) {
            this.date = date;
        }

        public long getCount() {
            return count;
        }

        public void setCount(long count) {
            this.count = count;
        }
    }
}
