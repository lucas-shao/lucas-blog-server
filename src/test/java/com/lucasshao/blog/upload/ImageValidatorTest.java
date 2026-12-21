package com.lucasshao.blog.upload;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.lucasshao.blog.common.BusinessException;
import com.lucasshao.blog.common.ErrorCode;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

public class ImageValidatorTest {

    private final ImageValidator validator = new ImageValidator();

    @BeforeAll
    static void plugins() {
        ImageIO.scanForPlugins();
    }

    @Test
    void acceptsPngJpegAndWebp() throws Exception {
        ImageInspection png = validator.validate(file("cover.png", "image/png", pngBytes()));
        assertThat(png.width()).isEqualTo(2);
        assertThat(png.mimeType()).isEqualTo("image/png");

        ImageInspection jpeg = validator.validate(file("cover.jpg", "image/jpeg", jpegBytes()));
        assertThat(jpeg.height()).isEqualTo(2);

        ImageInspection webp = validator.validate(file("cover.webp", "image/webp", webpBytes()));
        assertThat(webp.mimeType()).isEqualTo("image/webp");
        assertThat(webp.width()).isGreaterThan(0);
    }

    @Test
    void rejectsOversizedFile() throws Exception {
        byte[] huge = new byte[(int) ImageValidator.MAX_BYTES + 1];
        System.arraycopy(pngBytes(), 0, huge, 0, pngBytes().length);
        assertThatThrownBy(() -> validator.validate(file("big.png", "image/png", huge)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.FILE_TOO_LARGE);
    }

    @Test
    void rejectsSvgAndSpoofedContent() throws Exception {
        assertThatThrownBy(() -> validator.validate(file("icon.svg", "image/svg+xml", "<svg></svg>".getBytes())))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.UNSUPPORTED_FILE_TYPE);

        assertThatThrownBy(() -> validator.validate(file("fake.png", "image/png", "not-an-image".getBytes())))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.UNSUPPORTED_FILE_TYPE);

        byte[] png = pngBytes();
        assertThatThrownBy(() -> validator.validate(file("fake.webp", "image/webp", png)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.UNSUPPORTED_FILE_TYPE);

        byte[] spoofedWebp = webpBytes();
        spoofedWebp[8] = 'X';
        spoofedWebp[9] = 'X';
        spoofedWebp[10] = 'X';
        spoofedWebp[11] = 'X';
        assertThatThrownBy(() -> validator.validate(file("spoof.webp", "image/webp", spoofedWebp)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.UNSUPPORTED_FILE_TYPE);
    }

    public static MockMultipartFile file(String name, String mime, byte[] bytes) {
        return new MockMultipartFile("file", name, mime, bytes);
    }

    public static byte[] pngBytes() throws Exception {
        return imageBytes("png");
    }

    public static byte[] jpegBytes() throws Exception {
        return imageBytes("jpg");
    }

    public static byte[] webpBytes() {
        return Base64.getDecoder().decode("UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==");
    }

    private static byte[] imageBytes(String format) throws Exception {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, format, output);
        return output.toByteArray();
    }
}
