package com.ragkb.chat;

import java.util.List;

import com.ragkb.dto.RetrievalResult;

/**
 * Builds the chat system/user prompts from retrieved parent chunk contents.
 * Reference chunks are presented in retrieval rank order. Answers carry no [n] markers:
 * the UI lists the cited documents (and opens the original PDF) below each answer.
 */
public final class PromptBuilder {

    private PromptBuilder() {
    }

    public static String systemPrompt() {
        return "你是知识库问答助手。你只能根据用户消息中提供的参考资料回答问题，"
                + "不得编造参考资料之外的事实。回答时请直接组织语言，不要输出 [1]、[2] 之类的引用编号；"
                + "如果参考资料不足以回答问题，请明确说明知识库中未检索到足够的相关内容。";
    }

    public static String userPrompt(String question, List<RetrievalResult> results) {
        StringBuilder sb = new StringBuilder();
        sb.append("问题：").append(question).append("\n\n");
        sb.append("参考资料：\n");
        if (results == null || results.isEmpty()) {
            sb.append("（无检索结果）\n");
        } else {
            for (int i = 0; i < results.size(); i++) {
                RetrievalResult result = results.get(i);
                sb.append("资料 ").append(i + 1).append("：\n");
                String content = result.getContent() == null ? "" : result.getContent().trim();
                sb.append(content).append("\n\n");
            }
        }
        sb.append("请仅依据以上参考资料回答问题，不要输出 [1]、[2] 等引用编号；资料不足时请说明。");
        return sb.toString();
    }

    /**
     * System prompt for the optional query rewrite step (used only when
     * app.chat.query-rewrite-enabled=true). Structured JSON output keeps the small model
     * from drifting into answering the question instead of rewriting it.
     */
    public static String queryRewriteSystemPrompt() {
        return "你是检索查询改写助手，只负责把用户的口语化问题改写为适合知识库检索的查询语句，不要回答问题。"
                + "要求：保留关键实体、专有名词、数字和限定条件；补全口语中省略的表达，"
                + "去掉寒暄、语气词和与检索无关的指令；查询尽量简短，可只保留关键词或短语。"
                + "只输出一个 JSON 对象，格式为 {\"query\": \"改写后的检索查询\"}，"
                + "不要输出解释、Markdown 或任何其他文字。\n"
                + "示例：\n"
                + "用户问题：那个 ESP32 的功耗模式都有啥？\n"
                + "输出：{\"query\": \"ESP32 低功耗模式有哪些\"}";
    }

    public static String queryRewriteUserPrompt(String question) {
        return "用户问题：" + (question == null ? "" : question);
    }

    /**
     * System prompt for selecting which candidate documents the final answer actually used.
     * The selection only controls which source chips the UI shows; retrieval logs keep all results.
     */
    public static String usedDocumentsSystemPrompt() {
        return "你是引用核对助手，只负责判断助手的回答实际使用了哪些参考文档，不要回答问题。"
                + "只有当回答内容直接使用了某份参考文档中的信息时才选中该文档；仅出现在候选列表、"
                + "未被回答使用，或只提供通用背景的文档不要选中。"
                + "只输出一个 JSON 整数数组，例如 [1] 或 [1,3]；没有使用任何文档时输出 []，"
                + "不要输出解释、Markdown 或任何其他文字。";
    }

    public static String usedDocumentsUserPrompt(String question, String answer, String candidateDocuments) {
        return "用户问题：\n" + (question == null ? "" : question)
                + "\n\n助手回答：\n" + (answer == null ? "" : answer)
                + "\n\n候选参考文档：\n" + (candidateDocuments == null ? "" : candidateDocuments)
                + "\n请输出回答实际使用到的文档编号数组。";
    }

    /** System prompt for generating suggested follow-up questions after an answer. */
    public static String suggestedQuestionsSystemPrompt() {
        return "你是知识库问答助手。请根据用户的问题和回答内容，提出 2 到 3 个用户接下来可能继续追问的问题。"
                + "要求：每个问题简洁、具体、可以独立成句，不要重复原问题；"
                + "紧扣回答中提到的概念、数据或步骤展开；"
                + "只输出一个 JSON 字符串数组，例如 [\"问题一\", \"问题二\", \"问题三\"]，不要输出任何其他文字。";
    }

    public static String suggestedQuestionsUserPrompt(String question, String answer) {
        return "用户问题：\n" + (question == null ? "" : question)
                + "\n\n回答内容：\n" + (answer == null ? "" : answer);
    }
}
