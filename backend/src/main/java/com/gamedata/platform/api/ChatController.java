package com.gamedata.platform.api;

import com.gamedata.platform.service.DemoDataService;
import com.gamedata.platform.service.DemoDataService.ChatRequest;
import com.gamedata.platform.service.DemoDataService.ChatResponse;

import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@CrossOrigin
@RestController
@RequestMapping("/api")
public class ChatController {

    private final DemoDataService demoDataService;

    public ChatController(DemoDataService demoDataService) {
        this.demoDataService = demoDataService;
    }

    @PostMapping("/chat")
    public ChatResponse chat(@RequestBody ChatRequest request) {
        return demoDataService.answer(request);
    }
}
