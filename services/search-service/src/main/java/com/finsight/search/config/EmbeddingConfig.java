package com.finsight.search.config;

import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.openai.OpenAiEmbeddingModel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers an EmbeddingModel only when openai.api-key is non-empty.
 */
@Configuration
@Slf4j
public class EmbeddingConfig {

    @Bean
    @ConditionalOnExpression("'${openai.api-key:}'.trim().length() > 0")
    public EmbeddingModel embeddingModel(@Value("${openai.api-key}") String apiKey) {
        log.info("Using OpenAI text-embedding-3-small for query embeddings (semantic search enabled)");
        return OpenAiEmbeddingModel.builder()
                .apiKey(apiKey)
                .modelName("text-embedding-3-small")
                .build();
    }
}