package com.ragkb.embedding;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.ragkb.config.EmbeddingProperties;

/**
 * Selects the EmbeddingClient implementation from EMBEDDING_PROVIDER:
 * placeholder (default when unset; local dev only), openai, ollama.
 */
@Configuration
public class EmbeddingClientConfig {

    @Bean
    @ConditionalOnProperty(name = "EMBEDDING_PROVIDER", havingValue = "placeholder", matchIfMissing = true)
    public EmbeddingClient placeholderEmbeddingClient() {
        return new PlaceholderEmbeddingClient();
    }

    @Bean
    @ConditionalOnProperty(name = "EMBEDDING_PROVIDER", havingValue = "openai")
    public EmbeddingClient openAiEmbeddingClient(
            EmbeddingProperties properties,
            @Value("${EMBEDDING_BASE_URL:}") String baseUrl,
            @Value("${EMBEDDING_MODEL:}") String model,
            @Value("${EMBEDDING_API_KEY:}") String apiKey) {
        return new OpenAiEmbeddingClient(baseUrl, model, apiKey, properties);
    }

    @Bean
    @ConditionalOnProperty(name = "EMBEDDING_PROVIDER", havingValue = "ollama")
    public EmbeddingClient ollamaEmbeddingClient(
            EmbeddingProperties properties,
            @Value("${EMBEDDING_BASE_URL:}") String baseUrl,
            @Value("${EMBEDDING_MODEL:}") String model,
            @Value("${EMBEDDING_API_KEY:}") String apiKey) {
        return new OllamaEmbeddingClient(baseUrl, model, apiKey, properties);
    }
}
