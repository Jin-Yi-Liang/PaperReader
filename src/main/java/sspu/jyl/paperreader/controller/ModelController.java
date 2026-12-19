package sspu.jyl.paperreader.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import sspu.jyl.paperreader.service.TranslationService;

@RestController
@RequestMapping("/model")
public class ModelController {
    private final TranslationService translationService;

    public ModelController(TranslationService translationService) {
        this.translationService = translationService;
    }

    public record TranslationRequest(String text){}
    public record TranslationResponse(String translation){}

    @PostMapping("/translate")
    public TranslationResponse translate(@RequestBody TranslationRequest request){
        if(request.text()==null
                || request.text().isBlank()
                || request.text().length()>translationService.MAX_LENGTH
        ){
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "text waining for translation is invalid or too long");
        }

        String translation=translationService.translate(request.text());
        return new TranslationResponse(translation);
    }
}
