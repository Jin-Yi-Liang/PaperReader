package sspu.jyl.paperreader.service;

import sspu.jyl.paperreader.dao.PaperDao;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@Service
public class PaperService {
    private final PaperDao paperdao;
    private final RenderService renderservice;
    private final HttpClient client=HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public PaperService(PaperDao paperdao,RenderService renderservice){
        this.paperdao=paperdao;
        this.renderservice=renderservice;
    }

    public String download(String id) throws IOException, InterruptedException {
        if(paperdao.exists(id)){
            return "paper is already exists whose id is "+id+"\n";
        }

        String url="https://arxiv.org/html/"+id;
        HttpRequest request= HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .GET()
                .build();
        HttpResponse<String> response=client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        if(response.statusCode()!=200){
            throw new IOException("download error with status code "+response.statusCode());
        }
        String html=response.body();
        paperdao.save(id,html);
        return "download paper successfully whose id is "+id+"\n";
    }

    public String read(String id) throws IOException {
        if(!paperdao.exists(id)) {
            throw new IllegalArgumentException("paper id is invalid");
        }
        String html=paperdao.read(id);
        return renderservice.render(id,html);
    }
}
