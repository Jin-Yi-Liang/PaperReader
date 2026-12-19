package sspu.jyl.paperreader.service;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

@Service
public class ModelService {
    private final ChatClient chatclient;

    public ModelService(ChatClient.Builder builder){
        this.chatclient=builder.build();
    }

    public String call(String systemPrompt,String userPrompt){
        return chatclient.prompt()
                .system(systemPrompt)
                .user(userPrompt)
                .call()
                .content();
    }
}