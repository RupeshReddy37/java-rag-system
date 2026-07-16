package com.rupesh.rag.retrieval.service;

import com.rupesh.rag.conversation.model.ChatMessage;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class EnterpriseConversationQueryRewriter {

    public String rewrite(String currentQuery, List<ChatMessage> history) {
        if (currentQuery == null || currentQuery.isBlank()) {
            return "";
        }
        if (history == null || history.isEmpty()) {
            return currentQuery;
        }

        String lastUserMessage = null;
        for (int index = history.size() - 1; index >= 0; index--) {
            ChatMessage message = history.get(index);
            if (message.getRole() == ChatMessage.Role.USER
                    && message.getContent() != null
                    && !message.getContent().isBlank()) {
                lastUserMessage = message.getContent().trim();
                break;
            }
        }

        if (lastUserMessage == null || lastUserMessage.isBlank()) {
            return currentQuery;
        }

        return (lastUserMessage + " " + currentQuery).trim();
    }
}
