package com.finsight.rag.config;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.output.Response;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class LlmConfig {

    @Bean
    public ChatLanguageModel chatLanguageModel(@Value("${openai.api-key:}") String apiKey) {
        if (apiKey != null && !apiKey.isBlank()) {
            return OpenAiChatModel.builder()
                    .apiKey(apiKey)
                    .modelName("gpt-4o-mini")
                    .build();
        }
        return new ChatLanguageModel() {
            @Override
            public Response<AiMessage> generate(List<ChatMessage> messages) {
                return Response.from(AiMessage.from(
                        "Demo mode: set OPENAI_API_KEY or openai.api-key for real LLM answers. "
                                + "Sources below are retrieved from search."
                ));
            }
        };
    }
}
