package com.yc.studio.project;

import com.yc.studio.common.ApiException;
import com.yc.studio.common.Current;
import com.yc.studio.common.Ids;
import com.yc.studio.upstream.UpstreamPort;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Locale;

@RestController
@RequestMapping("/api/projects/{publicId}/files")
@RequiredArgsConstructor
public class FileController {

    private static final long MAX_BYTES = 100L * 1024 * 1024;

    private final ProjectService projects;
    private final UpstreamPort upstream;

    public record FileView(String path, long sizeBytes, String contentType) {
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<FileView> upload(@PathVariable String publicId,
                                           @RequestParam("file") MultipartFile file,
                                           @RequestParam(required = false) String path,
                                           HttpServletRequest request) throws Exception {
        Project project = projects.requireOwned(Current.userId(request), publicId);
        if (file == null || file.isEmpty()) {
            throw ApiException.validation("file", "文件为空");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new ApiException("FILE_TOO_LARGE", "VALIDATION",
                    org.springframework.http.HttpStatus.PAYLOAD_TOO_LARGE,
                    "单个文件不能超过 100MB", "file", null);
        }
        String target = path == null || path.isBlank()
                ? "uploads/" + Ids.shortId(10).toLowerCase(Locale.ROOT) + "." + extension(file.getOriginalFilename())
                : normalize(path);
        String contentType = file.getContentType() == null ? "application/octet-stream" : file.getContentType();
        upstream.writeFile(project.getUpstreamId(), target, file.getBytes(), contentType);
        return ResponseEntity.status(201).body(new FileView(target, file.getSize(), contentType));
    }

    @GetMapping("/download")
    public ResponseEntity<byte[]> download(@PathVariable String publicId,
                                           @RequestParam String path,
                                           HttpServletRequest request) {
        Project project = projects.requireOwned(Current.userId(request), publicId);
        String normalized = normalize(path);
        byte[] bytes = upstream.readFile(project.getUpstreamId(), normalized);
        String contentType = guessContentType(normalized);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + fileName(normalized) + "\"")
                .body(bytes);
    }

    /** 项目内相对路径：不能以 / 开头，不能含 ..、\、:（C-07）。 */
    static String normalize(String path) {
        if (path == null || path.isBlank()) {
            throw ApiException.validation("path", "路径不能为空");
        }
        if (path.startsWith("/") || path.contains("..") || path.contains("\\") || path.contains(":")) {
            throw ApiException.validation("path", "INVALID_PATH",
                    "路径必须是项目内相对路径，且不能包含 ..、\\ 或 :", null);
        }
        return path;
    }

    private static String extension(String name) {
        if (name == null) {
            return "bin";
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "bin";
        }
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return ext.matches("[a-z0-9]{1,8}") ? ext : "bin";
    }

    private static String fileName(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }

    private static String guessContentType(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".webm")) return "video/webm";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".wav")) return "audio/wav";
        if (lower.endsWith(".pdf")) return "application/pdf";
        return "application/octet-stream";
    }
}
