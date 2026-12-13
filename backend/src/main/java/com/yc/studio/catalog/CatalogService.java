package com.yc.studio.catalog;

import com.yc.studio.upstream.UpstreamPort;
import com.yc.studio.upstream.UpstreamPort.ModelDef;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/** 模型目录缓存：能力校验的唯一依据，TTL 10 分钟。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CatalogService {

    private static final long TTL_MS = 10 * 60 * 1000L;

    private final UpstreamPort upstream;

    private volatile List<ModelDef> cache = List.of();
    private volatile long cachedAt = 0L;
    private volatile boolean lastLoadFailed = false;

    public synchronized List<ModelDef> models() {
        long now = System.currentTimeMillis();
        if (cache.isEmpty() || now - cachedAt > TTL_MS) {
            try {
                List<ModelDef> loaded = upstream.models();
                if (loaded != null && !loaded.isEmpty()) {
                    cache = loaded;
                    cachedAt = now;
                    lastLoadFailed = false;
                }
            } catch (Exception e) {
                lastLoadFailed = true;
                log.warn("load model catalog failed: {}", e.getMessage());
                if (cache.isEmpty()) {
                    throw e;
                }
            }
        }
        return cache;
    }

    public Optional<ModelDef> find(String providerId, String modelId) {
        return models().stream()
                .filter(m -> m.providerId().equals(providerId) && m.modelId().equals(modelId))
                .findFirst();
    }

    public boolean lastLoadFailed() {
        return lastLoadFailed;
    }
}
