package com.example.demo.controller;

import com.example.demo.dao.PaperDao;
import com.example.demo.service.PaperService;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;

@RestController
@RequestMapping("/paper")
public class PaperController {
    private final PaperService paperservice;

    public PaperController(PaperService paperservice){
        this.paperservice=paperservice;
    }

    @PostMapping("/download")
    public String download(@RequestParam("id") String id)
            throws IOException, InterruptedException {
        return paperservice.download(id);
    }

    @GetMapping(
            value="/read",
            produces="text/html;charset=UTF-8"
    )
    public String read(@RequestParam("id") String id)
            throws IOException {
        return paperservice.read(id);
    }
}
