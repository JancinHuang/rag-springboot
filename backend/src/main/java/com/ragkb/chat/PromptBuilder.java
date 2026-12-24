package com.ragkb.chat;

import java.util.List;

import com.ragkb.dto.RetrievalResult;

/**
 * Builds the chat system/user prompts from retrieved parent chunk contents.
 * Citations are numbered [1]..[n] in retrieval rank order.
 */
public final class PromptBuilder {

    private PromptBuilder() {
    }

    public static String systemPrompt() {
        return "你是知识库问答助手。你只能根据用户消息中提供的参考资料回答问题，"
                + "不得编造参考资料之外的事实。回答时请使用 [编号] 标注引用的参考资料；"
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
                sb.append('[').append(i + 1).append("] ");
                String content = result.getContent() == null ? "" : result.getContent().trim();
                sb.append(content).append("\n\n");
            }
        }
        sb.append("请仅依据以上参考资料回答问题，并用 [编号] 标注引用来源；资料不足时请说明。");
        return sb.toString();
    }
}
