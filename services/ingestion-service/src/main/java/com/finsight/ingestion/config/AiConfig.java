package com.finsight.ingestion.config;

import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiEmbeddingModel;
import dev.langchain4j.model.output.Response;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
@Slf4j
public class AiConfig {

    @Bean
    public DocumentSplitter documentSplitter() {
        return DocumentSplitters.recursive(800, 100);
    }

    @Bean
    public EmbeddingModel embeddingModel(@Value("${openai.api-key:}") String apiKey) {
        if (apiKey != null && !apiKey.isBlank()) {
            log.info("Using OpenAI text-embedding-3-small (1536 dims) for chunk embeddings");
            return OpenAiEmbeddingModel.builder()
                    .apiKey(apiKey)
                    .modelName("text-embedding-3-small")
                    .build();
        }
        log.warn("openai.api-key not set -> ingestion will store zero-vectors. Set OPENAI_API_KEY to enable real embeddings.");
        return new ZeroVectorEmbeddingModel(1536);
    }

    @Bean
    public ChatLanguageModel chatLanguageModel(@Value("${openai.api-key:}") String apiKey) {
        if (apiKey != null && !apiKey.isBlank()) {
            return OpenAiChatModel.builder()
                    .apiKey(apiKey)
                    .modelName("gpt-4o-mini")
                    .build();
        }
        return messages -> Response.from(AiMessage.from("{\"summary\":\"\",\"keyMetrics\":{},\"keywords\":[],\"suggestedQuestions\":[]}"));
    }

    private record ZeroVectorEmbeddingModel(int dims) implements EmbeddingModel {
        @Override
        public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
            float[] zero = new float[dims];
            List<Embedding> vectors = segments.stream()
                    .map(s -> Embedding.from(zero))
                    .toList();
            return Response.from(vectors);
        }
    }
}