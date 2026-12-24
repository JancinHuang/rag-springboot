package com.ragkb.embedding;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Selects the EmbeddingClient implementation from EMBEDDING_PROVIDER.
 * In slice 2A only placeholder is implemented; openai / ollama are added in slice 2B.
 * Placeholder is the default when EMBEDDING_PROVIDER is unset so local dev starts without it.
 */
@Configuration
public class EmbeddingClientConfig {

    @Bean
    @ConditionalOnProperty(name = "EMBEDDING_PROVIDER", havingValue = "placeholder", matchIfMissing = true)
    public EmbeddingClient placeholderEmbeddingClient() {
        return new PlaceholderEmbeddingClient();
    }
}
