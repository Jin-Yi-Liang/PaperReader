package sspu.jyl.paperreader.service;

import org.springframework.stereotype.Service;

@Service
public class TranslationService {
    public final Integer MAX_LENGTH=100000;
    private final ModelService modelservice;

    public TranslationService(ModelService modelservice){
        this.modelservice = modelservice;
    }

    public String translate(String text){
        String systemPrompt= """
                translate following content from English to Chinese
                """;
        return modelservice.call(systemPrompt, text);
    }
}
