package com.yc.studio.text;

import com.yc.studio.common.Current;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/projects/{publicId}/text")
@RequiredArgsConstructor
public class TextController {

    private final TextStreamService service;

    public record StreamReq(String providerId, String modelId, String prompt, String systemPrompt,
                            List<Map<String, String>> history) {
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable String publicId,
                             @RequestBody StreamReq req,
                             HttpServletRequest request) {
        return service.stream(Current.userId(request), publicId,
                new TextStreamService.Req(req.providerId(), req.modelId(), req.prompt(),
                        req.systemPrompt(), req.history()));
    }
}
