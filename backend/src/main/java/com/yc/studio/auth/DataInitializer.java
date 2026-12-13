package com.yc.studio.auth;

import com.yc.studio.config.YcProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final UserRepository users;
    private final PasswordHasher hasher;
    private final YcProperties props;

    @Override
    @Transactional
    public void run(String... args) {
        String username = props.getAuth().getAdminUsername();
        if (users.existsByUsername(username)) {
            return;
        }
        AppUser admin = new AppUser();
        admin.setUsername(username);
        admin.setPasswordHash(hasher.hash(props.getAuth().getAdminPassword()));
        admin.setDisplayName("管理员");
        admin.setRole("ADMIN");
        admin.setStatus("ACTIVE");
        admin.setDailyQuotaMp(null);
        admin.setMonthlyQuotaMp(null);
        users.save(admin);
        log.info("seeded admin user: {}", username);
    }
}
