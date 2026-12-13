package com.yc.studio;

import com.yc.studio.auth.AppUser;
import com.yc.studio.auth.UserRepository;
import com.yc.studio.project.Project;
import com.yc.studio.project.ProjectRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 Flyway 迁移脚本能建出与实体匹配的 schema。
 * <p>用 H2 的 MySQL 兼容模式跑同一份迁移，并让 JPA（ddl-auto=none）直接读写，
 * 相当于在不启 MySQL 的情况下先验证 SQL 与实体是否对得上。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:flywaytest;MODE=MySQL;DB_CLOSE_DELAY=-1",
                "spring.flyway.enabled=true",
                "spring.jpa.hibernate.ddl-auto=none"
        })
class FlywayMigrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    UserRepository users;

    @Autowired
    ProjectRepository projects;

    @Test
    void migrationCreatesAllTables() {
        List<String> tables = jdbc.queryForList(
                        "select table_name from information_schema.tables where table_schema = 'PUBLIC'",
                        String.class)
                .stream()
                .map(name -> name.toLowerCase(java.util.Locale.ROOT))
                .toList();

        assertThat(tables).contains(
                "app_user", "project", "canvas_node", "generation_task",
                "text_request", "usage_daily", "upstream_call_log",
                "flyway_schema_history");
    }

    @Test
    void entitiesWorkAgainstMigratedSchema() {
        // DataInitializer 用 JPA 写了 admin，能读到说明列名/类型对得上
        assertThat(users.findByUsername("admin")).isPresent();

        AppUser owner = users.findByUsername("admin").orElseThrow();
        Project project = new Project();
        project.setPublicId("01FLYWAYTESTPROJECT000000");
        project.setOwnerId(owner.getId());
        project.setUpstreamId("mock-proj-flyway");
        project.setName("flyway-project");
        project.setStyleJson("{}");
        project.setViewportJson("{\"x\":0,\"y\":0,\"zoom\":1}");
        project.setCreatedAt(LocalDateTime.now());
        project.setUpdatedAt(LocalDateTime.now());
        projects.saveAndFlush(project);

        assertThat(projects.findByPublicId("01FLYWAYTESTPROJECT000000")).isPresent();
    }
}
