package sspu.jyl.paperreader.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Service;

@Service
public class RenderService {
    public String render(String id,String html){
        Document source = Jsoup.parse(html,"https://arxiv.org/html/"+id);
        source.select("script,iframe,embed,form").remove();
        // parse element
        Element toc=source.selectFirst(".ltx_page_navbar");
        Element article=source.selectFirst("article.ltx_document");
        Element info=source.selectFirst("#infobox");

        if(article==null){
            throw new IllegalArgumentException("article is not found during rendering");
        }
        int index=0;
        for(Element paragraph:article.select("p.ltx_p")){
            paragraph.attr("data-element-id","paragraph"+(++index));
        }

        //revise src(url) of images
        for (Element object : article.select("object[data]")) {
            String url = object.absUrl("data");
            if (object.attr("type").equals("image/svg+xml")
                    || url.endsWith(".svg")) {
                Element img = new Element("img");
                img.attr("src", url);
                object.replaceWith(img);
            }
        }
        article.select("object").remove();
        for (Element img : article.select("img[src]")) {
            String url = img.absUrl("src");
            img.attr("src", url);
            img.removeAttr("srcset");
        }

        //create new html document:result
        Document result=Jsoup.parse("<!DOCTYPE html><html></html>");
        result.outputSettings().prettyPrint(false);
        Element element = result.selectFirst("html");
        if (element != null) {
            element.attr("lang","en");
        }
        //add head info
        result.head()
                .appendElement("meta")
                .attr("charset","UTF-8");
        Element title = article.selectFirst(".ltx_title_document");
        result.title(title!=null? title.text() : "arxiv "+id);
        //add our stylesheet
        result.head()
                .appendElement("link")
                .attr("rel","stylesheet")
                .attr("href","/paper.css");
        result.head()
                .appendElement("script")
                .attr("src","/paper.js")
                .attr("defer","defer");
        //add body info
        result.body()
                .append("""
                        <header class="previewbar">
                            <strong>Paper-Reader</strong>
                            <span>HTML Edition</span>
                            <span class="right">Preview version</span>
                           </header>
                        """);
        //create main:navigation and article
        Element main=result.body().appendElement("main");
        if(toc!=null){
            toc.tagName("nav");
            main.appendChild(toc);
        }
        else{
            main.appendElement("nav")
                    .addClass("ltx_page_navbar");
        }
        Element paper=main.appendElement("div")
                .addClass("paper");
        if(info!=null){
            paper.appendChild(info);
        }
        paper.appendChild(article);

        //convert document-tree to String
        return result.outerHtml();
    }
}
