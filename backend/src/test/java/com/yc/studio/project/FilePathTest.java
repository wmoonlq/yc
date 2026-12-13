package com.yc.studio.project;

import com.yc.studio.common.ApiException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FilePathTest {

    @Test
    void acceptsRelativePath() {
        assertThat(FileController.normalize("uploads/ref-01.png")).isEqualTo("uploads/ref-01.png");
        assertThat(FileController.normalize("assets/img-node-1/a.png")).isEqualTo("assets/img-node-1/a.png");
    }

    @Test
    void rejectsAbsolutePath() {
        assertThatThrownBy(() -> FileController.normalize("/etc/passwd"))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo("INVALID_PATH"));
    }

    @Test
    void rejectsTraversal() {
        assertThatThrownBy(() -> FileController.normalize("uploads/../../etc/passwd"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void rejectsWindowsAndDrivePaths() {
        assertThatThrownBy(() -> FileController.normalize("uploads\\a.png")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> FileController.normalize("C:/a.png")).isInstanceOf(ApiException.class);
    }

    @Test
    void rejectsBlank() {
        assertThatThrownBy(() -> FileController.normalize(" ")).isInstanceOf(ApiException.class);
    }
}
