package com.dialogue.service;

import com.dialogue.entity.GameCharacter;
import com.dialogue.mapper.GameCharacterMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CharacterImageService {
    private final GameCharacterMapper mapper;

    // 由角色新增或更新事务调用。未提交的图片保留原值，空字符串明确移除。
    public void apply(GameCharacter card) {
        write(card, true, card.getAvatarUpload());
        write(card, false, card.getSpriteUpload());
    }

    private void write(GameCharacter card, boolean avatar, String upload) {
        if (upload == null) return;
        byte[] bytes = upload.isEmpty() ? null : decode(upload, avatar);
        String version = bytes == null ? null : UUID.randomUUID().toString();
        Assert.isTrue(mapper.writeImage(card.getId(), card.getProjectId(), avatar, bytes, version) == 1,
                "角色不存在，请刷新后重试");
    }

    static byte[] decode(String upload, boolean avatar) {
        int limit = (avatar ? 3 : 8) * 1024 * 1024;
        boolean png = upload.startsWith("data:image/png;base64,");
        Assert.isTrue(png || upload.startsWith("data:image/jpeg;base64,"), "仅支持 PNG 或 JPEG 图片");
        int offset = upload.indexOf(',') + 1;
        Assert.isTrue(upload.length() - offset <= 4 * ((limit + 2) / 3), "图片文件过大");
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(upload.substring(offset));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("图片编码无效");
        }
        Assert.isTrue(bytes.length > 0 && bytes.length <= limit, "图片为空或文件过大");
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            Assert.isTrue(readers.hasNext(), "无法识别图片内容");
            var reader = readers.next();
            try {
                Assert.isTrue((png ? "PNG" : "JPEG").equalsIgnoreCase(reader.getFormatName()), "图片格式与内容不符");
                reader.setInput(input, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                Assert.isTrue(w > 0 && h > 0 && w <= 8192 && h <= 8192 && (long) w * h <= 16000000L,
                        "图片单边不能超过8192像素，且总像素不能超过1600万");
                reader.read(0).flush();
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof IllegalArgumentException bad) throw bad;
            throw new IllegalArgumentException("图片无法解码，请重新导出后上传");
        }
        return bytes;
    }

    public ResponseEntity<byte[]> read(long id, long projectId, String kind, String version) {
        if (!"avatar".equals(kind) && !"sprite".equals(kind)) return ResponseEntity.notFound().build();
        var row = mapper.readImage(id, projectId, "avatar".equals(kind), version);
        if (row == null || row.content() == null) return ResponseEntity.notFound().build();
        byte[] bytes = row.content();
        return ResponseEntity.ok().contentType(bytes[0] == (byte) 0x89 ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG)
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noCache().cachePrivate()).body(bytes);
    }
}
