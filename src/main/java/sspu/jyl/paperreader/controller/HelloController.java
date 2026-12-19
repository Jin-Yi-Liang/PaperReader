package sspu.jyl.paperreader.controller;

import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class HelloController {
    @GetMapping("/hello")
    public String hello(){
        return "hello,world\n";
    }

    @PostMapping("/greet")
    public Map<String,String> greet(@RequestBody Map<String, String> data){
        String name=data.get("name");
        String message="hello,"+name;
        return Map.of("message",message);
    }
}
