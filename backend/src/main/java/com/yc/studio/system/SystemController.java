package com.yc.studio.system;

import com.yc.studio.catalog.CatalogService;
import com.yc.studio.upstream.UpstreamPort;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.Map;

@RestController
@RequestMapping("/api/system")
@RequiredArgsConstructor
public class SystemController {

    private final UpstreamPort upstream;
    private final CatalogService catalog;

    @GetMapping("/status")
    public Map<String, Object> status() {
        int modelCount;
        try {
            modelCount = catalog.models().size();
        } catch (Exception e) {
            modelCount = 0;
        }
        return Map.of(
                "app", "UP",
                "upstream", upstream.healthy() ? "UP" : "DOWN",
                "upstreamMode", upstream.mode(),
                "modelCount", modelCount,
                "checkedAt", LocalDateTime.now().toString()
        );
    }
}
