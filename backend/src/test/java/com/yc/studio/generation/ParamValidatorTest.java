package com.yc.studio.generation;

import com.yc.studio.common.ApiException;
import com.yc.studio.project.CanvasNode;
import com.yc.studio.upstream.UpstreamPort.ModelDef;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParamValidatorTest {

    private final ParamValidator validator = new ParamValidator();

    private static final ModelDef IMAGE_MODEL = new ModelDef(
            "provider_volc_ark", "doubao-seedream-5-0-flash-260915", "image",
            List.of("1K", "2K"), List.of("16:9", "9:16", "1:1"),
            List.of(), List.of(), List.of());

    private static final ModelDef VIDEO_MODEL = new ModelDef(
            "provider_f3", "seedance-2-0-mini", "video",
            List.of(), List.of("16:9"), List.of("480p", "720p"),
            List.of(4, 5, 8, 10, 12, 15), List.of("text", "singleImage", "reference"));

    private static CanvasNode node(String type) {
        CanvasNode n = new CanvasNode();
        n.setNodeId("n-1");
        n.setNodeType(type);
        return n;
    }

    private static ParamValidator.GenerateInput image(String size, String prompt) {
        return new ParamValidator.GenerateInput("n-1", "image", "p", "m", prompt,
                size, "16:9", null, null, null, List.of(), List.of(), List.of(), true, false);
    }

    private static ParamValidator.GenerateInput video(int duration, String mode,
                                                      List<String> images, boolean confirmedDuration) {
        return new ParamValidator.GenerateInput("n-1", "video", "p", "m", "prompt",
                null, "16:9", "480p", duration, mode, images, List.of(), List.of(), true, confirmedDuration);
    }

    @Test
    void acceptsValidImage() {
        Integer duration = validator.validate(node("remote-imageGenerationNode"), IMAGE_MODEL, image("2K", "hi"));
        assertThat(duration).isNull();
    }

    @Test
    void rejectsUnsupportedSize() {
        assertThatThrownBy(() -> validator.validate(node("remote-imageGenerationNode"), IMAGE_MODEL, image("4K", "hi")))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo("PARAM_NOT_SUPPORTED"));
    }

    @Test
    void roundsVideoDurationUpAndRequiresConfirmation() {
        assertThatThrownBy(() -> validator.validate(node("remote-videoGenerationNode"), VIDEO_MODEL,
                video(7, "text", List.of(), false)))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException ex = (ApiException) e;
                    assertThat(ex.getCode()).isEqualTo("DURATION_NOT_ALLOWED");
                    assertThat(ex.getField()).isEqualTo("duration");
                    assertThat(ex.getDetail().toString()).contains("normalizedDuration=8");
                });
    }

    @Test
    void acceptsDurationAfterConfirmation() {
        Integer effective = validator.validate(node("remote-videoGenerationNode"), VIDEO_MODEL,
                video(7, "text", List.of(), true));
        assertThat(effective).isEqualTo(8);
    }

    @Test
    void rejectsNodeTypeMismatch() {
        assertThatThrownBy(() -> validator.validate(node("remote-videoGenerationNode"), IMAGE_MODEL, image("1K", "hi")))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getField()).isEqualTo("nodeId"));
    }

    @Test
    void rejectsSingleImageModeWithoutImage() {
        assertThatThrownBy(() -> validator.validate(node("remote-videoGenerationNode"), VIDEO_MODEL,
                video(4, "singleImage", List.of(), true)))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo("VALIDATION_ERROR"));
    }

    @Test
    void rejectsTooLongPrompt() {
        String huge = "x".repeat(ParamValidator.MAX_PROMPT_BYTES + 1);
        assertThatThrownBy(() -> validator.validate(node("remote-imageGenerationNode"), IMAGE_MODEL, image("1K", huge)))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo("PROMPT_TOO_LONG"));
    }

    @Test
    void rejectsTooManyReferenceImages() {
        List<String> images = List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10");
        assertThatThrownBy(() -> validator.validate(node("remote-videoGenerationNode"), VIDEO_MODEL,
                video(4, "reference", images, true)))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo("ASSET_LIMIT_EXCEEDED"));
    }
}
