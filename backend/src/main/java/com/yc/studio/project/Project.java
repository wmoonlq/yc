package com.yc.studio.project;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "project", indexes = {
        @Index(name = "idx_project_owner", columnList = "owner_id"),
        @Index(name = "idx_project_upstream", columnList = "upstream_id")
})
@Getter
@Setter
@NoArgsConstructor
public class Project {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, length = 26)
    private String publicId;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "upstream_id", length = 64)
    private String upstreamId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 16)
    private String mode = "manual";

    @Column(nullable = false, length = 8)
    private String ratio = "16:9";

    @Column(nullable = false, length = 8)
    private String resolution = "720p";

    @Column(name = "style_json", columnDefinition = "TEXT")
    private String styleJson = "{}";

    /** 画布视口：{"x":0,"y":0,"zoom":1}，用于刷新后恢复位置。 */
    @Column(name = "viewport_json", columnDefinition = "TEXT")
    private String viewportJson = "{\"x\":0,\"y\":0,\"zoom\":1}";

    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();
}
