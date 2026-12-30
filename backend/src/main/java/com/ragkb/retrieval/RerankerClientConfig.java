package com.ragkb.retrieval;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.ragkb.config.RerankerProperties;

/**
 * Selects the RerankerClient implementation from app.reranker.provider, which
 * application.yml maps from RERANKER_PROVIDER (default local):
 *   local     - tiebreak flat protocol, no API key required
 *   openai    - remote OpenAI-compatible flat protocol, API key + model required
 *   dashscope - DashScope native qwen3-rerank protocol, API key + model required
 * The API key is RERANKER_API_KEY when non-empty, otherwise EMBEDDING_API_KEY.
 */
@Configuration
public class RerankerClientConfig {

    @Bean
    @ConditionalOnProperty(name = "app.reranker.provider", havingValue = "local", matchIfMissing = true)
    public RerankerClient localTiebreakRerankerClient(
            RerankerProperties properties,
            @Value("${RERANKER_URL:}") String rerankerUrl,
            @Value("${RERANKER_API_KEY:}") String rerankerApiKey,
            @Value("${EMBEDDING_API_KEY:}") String embeddingApiKey) {
        return new TiebreakRerankerClient(
                RerankerProperties.PROVIDER_LOCAL,
                properties,
                rerankerUrl,
                properties.resolvedModel(),
                RerankerProperties.resolveApiKey(rerankerApiKey, embeddingApiKey),
                false);
    }

    @Bean
    @ConditionalOnProperty(name = "app.reranker.provider", havingValue = "openai")
    public RerankerClient openAiRerankerClient(
            RerankerProperties properties,
            @Value("${RERANKER_URL:}") String rerankerUrl,
            @Value("${RERANKER_API_KEY:}") String rerankerApiKey,
            @Value("${EMBEDDING_API_KEY:}") String embeddingApiKey) {
        return new TiebreakRerankerClient(
                RerankerProperties.PROVIDER_OPENAI,
                properties,
                rerankerUrl,
                properties.resolvedModel(),
                RerankerProperties.resolveApiKey(rerankerApiKey, embeddingApiKey),
                true);
    }

    @Bean
    @ConditionalOnProperty(name = "app.reranker.provider", havingValue = "dashscope")
    public RerankerClient dashScopeRerankerClient(
            RerankerProperties properties,
            @Value("${RERANKER_URL:}") String rerankerUrl,
            @Value("${RERANKER_API_KEY:}") String rerankerApiKey,
            @Value("${EMBEDDING_API_KEY:}") String embeddingApiKey) {
        return new DashScopeRerankerClient(
                properties,
                rerankerUrl,
                properties.resolvedModel(),
                RerankerProperties.resolveApiKey(rerankerApiKey, embeddingApiKey));
    }
}
