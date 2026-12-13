package com.yc.studio.catalog;

import com.yc.studio.common.Current;
import com.yc.studio.project.Project;
import com.yc.studio.project.ProjectService;
import com.yc.studio.upstream.UpstreamPort;
import com.yc.studio.upstream.UpstreamPort.ModelDef;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/catalog")
@RequiredArgsConstructor
public class CatalogController {

    private final CatalogService catalog;
    private final UpstreamPort upstream;
    private final ProjectService projects;

    public record ModelView(String providerId, String modelId, String capability,
                            List<String> sizes, List<String> ratios,
                            List<String> resolutions, List<Integer> durations, List<String> modes) {
        static ModelView of(ModelDef m) {
            return new ModelView(m.providerId(), m.modelId(), m.capability(), m.sizes(), m.ratios(),
                    m.resolutions(), m.durations(), m.modes());
        }
    }

    public record PriceReq(String projectId, String mediaType, String providerId, String modelId,
                           String size, String resolution, String ratio, Integer duration) {
    }

    public record PriceView(String estimateMp, String estimatePoints, Integer normalizedDuration,
                            boolean durationAdjusted, String note) {
    }

    @GetMapping("/models")
    public List<ModelView> models(@RequestParam(required = false) String capability) {
        return catalog.models().stream()
                .filter(m -> capability == null || capability.isBlank() || capability.equals(m.capability()))
                .map(ModelView::of)
                .toList();
    }

    @PostMapping("/price")
    public PriceView price(@RequestBody PriceReq req, HttpServletRequest request) {
        if (req.projectId() == null || req.projectId().isBlank()) {
            throw com.yc.studio.common.ApiException.validation("projectId", "估价需要指定项目");
        }
        Project p = projects.requireOwned(Current.userId(request), req.projectId());
        UpstreamPort.PriceResult result = upstream.price(new UpstreamPort.PriceReq(
                p.getUpstreamId(), req.mediaType(), req.providerId(), req.modelId(),
                req.size(), req.resolution(), req.ratio(), req.duration()));
        return new PriceView(
                String.valueOf(result.estimateMp()),
                points(result.estimateMp()),
                result.normalizedDuration(),
                result.durationAdjusted(),
                result.note());
    }

    public static String points(long mp) {
        return String.format("%.3f", mp / 1000.0);
    }
}
