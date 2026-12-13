package com.yc.studio.points;

import com.yc.studio.upstream.UpstreamPort;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/points")
@RequiredArgsConstructor
public class PointsController {

    private final UpstreamPort upstream;

    public record PointsView(String balanceMp, String availableMp, String heldMp, String spentMp,
                             Map<String, String> points, String note) {
    }

    @GetMapping("/profile")
    public PointsView profile() {
        UpstreamPort.PointsSnapshot p = upstream.points();
        return new PointsView(
                String.valueOf(p.balanceMp()),
                String.valueOf(p.availableMp()),
                String.valueOf(p.heldMp()),
                String.valueOf(p.spentMp()),
                Map.of("balance", points(p.balanceMp()),
                        "available", points(p.availableMp()),
                        "held", points(p.heldMp()),
                        "spent", points(p.spentMp())),
                "上游为账号级总账，个人用量请查看 /api/usage/me");
    }

    @GetMapping("/ledger")
    public Map<String, Object> ledger() {
        return Map.of("items", List.of(), "note", "MVP 暂未透传上游明细，个人省钱记录见 /api/usage/me");
    }

    @GetMapping("/usage")
    public Map<String, Object> usage() {
        return Map.of("items", List.of(), "note", "MVP 暂未透传上游用量统计");
    }

    private static String points(long mp) {
        return String.format("%.3f", mp / 1000.0);
    }
}
