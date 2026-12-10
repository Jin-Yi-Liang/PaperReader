package com.example.demo.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Service;

@Service
public class RenderService {
    public String render(String id,String html){
        Document source = Jsoup.parse(html,"http://arxiv.org/html"+id);
        source.select("script,iframe,object,embed,form").remove();
        // parse element
        Element toc=source.selectFirst(".ltx_page_navbar");
        Element article=source.selectFirst("article.ltx_document");
        Element info=source.selectFirst("#infobox");

        if(article==null){
            throw new IllegalArgumentException("article is not found during rendering");
        }

        //revise url of photos
        for(Element img:article.select("img[src]")){
            img.attr("src",img.absUrl("src"));
            img.removeAttr("srcset");
        }

        //create new html document:result
        Document result=Document.createShell("");
        result.outputSettings().prettyPrint(false);
        //add head info
        result.head()
                .appendElement("meta")
                .attr("charset","UTF-8");
        //add our stylesheet
        result.head()
                .appendElement("link")
                .attr("rel","stylesheet")
                .attr("href","/paper.css");
        //add body info
        result.body()
                .append("""
                        <header class="previewbar">
                            <strong>arxiv</strong>
                            <span>HTML Paper Reader</span>
                            <span class="right">Paper Reader</span>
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
