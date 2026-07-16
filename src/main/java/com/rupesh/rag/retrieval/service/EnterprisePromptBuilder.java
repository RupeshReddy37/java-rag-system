package com.rupesh.rag.retrieval.service;

import com.rupesh.rag.conversation.model.ChatMessage;
import com.rupesh.rag.retrieval.model.RetrievedChunk;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class EnterprisePromptBuilder {

    public String build(String query, List<RetrievedChunk> chunks) {
        return build(query, chunks, List.of());
    }

    public String build(String query, List<RetrievedChunk> chunks, List<ChatMessage> history) {
        StringBuilder context = new StringBuilder();
        for (RetrievedChunk chunk : chunks) {
            context.append("Source: ").append(chunk.getFileName()).append('\n');
            context.append("Section: ").append(chunk.getSectionTitle()).append('\n');
            if (chunk.getSubsectionTitle() != null) {
                context.append("Subsection: ").append(chunk.getSubsectionTitle()).append('\n');
            }
            if (chunk.getPageNumber() != null) {
                context.append("Page: ").append(chunk.getPageNumber()).append('\n');
            }
            context.append(chunk.getContent()).append("\n\n");
        }
        StringBuilder conversation = new StringBuilder();
        if (history != null && !history.isEmpty()) {
            conversation.append("Conversation History:\n");
            for (ChatMessage message : history) {
                conversation.append(message.getRole().name()).append(": ").append(message.getContent()).append('\n');
            }
            conversation.append('\n');
        }
        return """
                You are an enterprise RAG assistant.
                Answer only from the provided context.
                If the answer is not grounded in context, say:
                I do not know based on the provided documents.

                %s\
                Context:
                """.formatted(conversation) + context + "\nQuestion:\n" + query + "\nAnswer:";
    }
}
