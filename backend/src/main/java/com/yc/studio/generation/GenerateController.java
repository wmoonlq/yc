package com.yc.studio.generation;

import com.yc.studio.common.ApiException;
import com.yc.studio.common.Current;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/projects/{publicId}/generations")
@RequiredArgsConstructor
public class GenerateController {

    private final GenerateService generateService;

    public record CreateReq(
            @NotBlank String nodeId,
            @NotBlank String mediaType,
            @NotBlank String providerId,
            @NotBlank String modelId,
            @NotBlank String prompt,
            String size,
            String ratio,
            String resolution,
            Integer duration,
            String mode,
            Boolean generateAudio,
            List<String> images,
            List<String> videos,
            List<String> audios,
            Boolean confirmed,
            Boolean confirmedDuration) {
    }

    @PostMapping
    public ResponseEntity<TaskView> create(@PathVariable String publicId,
                                           @RequestBody @Valid CreateReq req,
                                           HttpServletRequest request) {
        if (!"image".equals(req.mediaType()) && !"video".equals(req.mediaType())) {
            throw ApiException.validation("mediaType", "mediaType 只支持 image / video");
        }
        ParamValidator.GenerateInput input = new ParamValidator.GenerateInput(
                req.nodeId(), req.mediaType(), req.providerId(), req.modelId(), req.prompt(),
                req.size(), req.ratio(), req.resolution(), req.duration(), req.mode(),
                req.images(), req.videos(), req.audios(), req.confirmed(), req.confirmedDuration());
        TaskView view = generateService.create(Current.userId(request), publicId, input);
        return ResponseEntity.status(202).body(view);
    }
}
