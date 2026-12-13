package com.yc.studio.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "yc")
public class YcProperties {

    private Upstream upstream = new Upstream();
    private Auth auth = new Auth();
    private Cost cost = new Cost();
    private Quota quota = new Quota();
    private Concurrency concurrency = new Concurrency();

    @Getter
    @Setter
    public static class Upstream {
        private String mode = "mock";
        private String baseUrl;
        private String username;
        private String password;
        private int connectTimeoutMs = 5000;
        private int readTimeoutMs = 30000;
    }

    @Getter
    @Setter
    public static class Auth {
        private String secret;
        private String cookieName = "yc_session";
        private int sessionTtlHours = 168;
        private boolean allowRegister = true;
        private String adminUsername = "admin";
        private String adminPassword = "admin123";
    }

    @Getter
    @Setter
    public static class Cost {
        private long confirmThresholdMp = 1_000_000L;
    }

    @Getter
    @Setter
    public static class Quota {
        private long defaultDailyMp = 20_000_000L;
        private long defaultMonthlyMp = 200_000_000L;
        private long platformFloorMp = 50_000_000L;
    }

    @Getter
    @Setter
    public static class Concurrency {
        private int globalImage = 2;
        private int globalVideo = 1;
        private int perUserImage = 1;
        private int perUserVideo = 1;
    }
}
