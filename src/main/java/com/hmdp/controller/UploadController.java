package com.hmdp.controller;

import cn.hutool.core.util.StrUtil;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.service.IUserService;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import javax.servlet.http.HttpServletRequest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("upload")
public class UploadController {

    private static final Set<String> ALLOWED_EXTENSIONS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("jpg", "jpeg", "png", "gif", "webp"))
    );

    private static final long MAX_AVATAR_BYTES = 5L * 1024L * 1024L;

    private final Path imageUploadDir;

    @Autowired(required = false)
    private IUserService userService;

    @Autowired
    public UploadController(@Value("${hmdp.upload.image-dir:}") String configuredImageDir) {
        this.imageUploadDir = resolveImageUploadDir(configuredImageDir);
        log.info("文件上传根目录初始化完成：{}", this.imageUploadDir);
    }

    @PostMapping("blog")
    public Result uploadImage(@RequestParam("file") MultipartFile image) {
        if (image == null || image.isEmpty()) {
            return Result.fail("上传文件不能为空");
        }
        String originalFilename = image.getOriginalFilename();
        String suffix = extractValidExtension(originalFilename);
        if (suffix == null) {
            return Result.fail("仅支持 jpg、jpeg、png、gif、webp 格式图片");
        }
        try {
            String fileName = createNewFileName(suffix);
            Path targetPath = imageUploadDir.resolve(stripLeadingSlashes(fileName)).normalize();
            Files.createDirectories(targetPath.getParent());
            image.transferTo(targetPath.toFile());
            log.debug("文件上传成功，{}", fileName);
            return Result.ok(fileName);
        } catch (IOException e) {
            throw new RuntimeException("文件上传失败", e);
        }
    }

    @PostMapping("/avatar")
    public Result uploadAvatar(@RequestParam("file") MultipartFile image, HttpServletRequest request) {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        if (image == null || image.isEmpty()) {
            return Result.fail("上传头像不能为空");
        }
        if (image.getSize() > MAX_AVATAR_BYTES) {
            return Result.fail("头像大小不能超过 5MB");
        }
        String suffix = extractValidExtension(image.getOriginalFilename());
        if (suffix == null) {
            return Result.fail("仅支持 jpg、jpeg、png、gif、webp 格式图片");
        }
        try {
            String fileName = StrUtil.format("/avatars/{}_{}.{}",
                    currentUser.getId(), UUID.randomUUID().toString().replace("-", ""), suffix);
            Path avatarsDir = imageUploadDir.resolve("avatars").normalize();
            Path targetPath = imageUploadDir.resolve(stripLeadingSlashes(fileName)).normalize();
            if (!targetPath.startsWith(avatarsDir) || targetPath.equals(avatarsDir)) {
                return Result.fail("非法的文件路径");
            }
            Files.createDirectories(targetPath.getParent());
            image.transferTo(targetPath.toFile());
            String token = request == null ? null : request.getHeader("authorization");
            if (userService != null) {
                userService.updateAvatar(fileName, token);
            }
            log.debug("头像上传成功，userId={}, path={}", currentUser.getId(), fileName);
            return Result.ok(fileName);
        } catch (IOException e) {
            throw new RuntimeException("头像上传失败", e);
        }
    }

    @GetMapping("/blog/delete")
    public Result deleteBlogImg(@RequestParam("name") String filename) {
        if (StrUtil.isBlank(filename)) {
            return Result.fail("错误的文件名称");
        }
        String normalized = filename.trim().replace('\\', '/');
        if (normalized.indexOf('\0') >= 0) {
            return Result.fail("非法的文件路径");
        }
        if (normalized.startsWith("/imgs/")) {
            normalized = normalized.substring("/imgs".length());
        } else if (normalized.startsWith("imgs/")) {
            normalized = normalized.substring("imgs".length());
        }
        String relativePath = stripLeadingSlashes(normalized);
        if (StrUtil.isBlank(relativePath)) {
            return Result.fail("错误的文件名称");
        }

        Path blogsDir = imageUploadDir.resolve("blogs").normalize();
        Path targetPath;
        try {
            targetPath = imageUploadDir.resolve(relativePath).normalize();
        } catch (InvalidPathException e) {
            return Result.fail("非法的文件路径");
        }

        if (!targetPath.startsWith(blogsDir) || targetPath.equals(blogsDir)) {
            return Result.fail("非法的文件路径");
        }
        if (Files.isSymbolicLink(targetPath)) {
            return Result.fail("非法的文件路径");
        }
        if (Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) {
            if (Files.isDirectory(targetPath) || !Files.isRegularFile(targetPath)) {
                return Result.fail("错误的文件名称");
            }
            try {
                Files.deleteIfExists(targetPath);
            } catch (IOException e) {
                log.error("删除文件失败，path={}", targetPath, e);
                return Result.fail("删除文件失败");
            }
        }
        return Result.ok();
    }

    public Path getImageUploadDir() {
        return imageUploadDir;
    }

    private static Path resolveImageUploadDir(String configuredImageDir) {
        if (StrUtil.isNotBlank(configuredImageDir)) {
            return Paths.get(configuredImageDir.trim()).toAbsolutePath().normalize();
        }
        Path projectNginxImgs = Paths.get("nginx-1.18.0-hmdp", "html", "hmdp", "imgs")
                .toAbsolutePath()
                .normalize();
        if (Files.isDirectory(projectNginxImgs)) {
            return projectNginxImgs;
        }
        return Paths.get(SystemConstants.IMAGE_UPLOAD_DIR).toAbsolutePath().normalize();
    }

    private String extractValidExtension(String originalFilename) {
        if (StrUtil.isBlank(originalFilename) || !originalFilename.contains(".")) {
            return null;
        }
        String suffix = StrUtil.subAfter(originalFilename, ".", true);
        if (StrUtil.isBlank(suffix)) {
            return null;
        }
        String lower = suffix.trim().toLowerCase(Locale.ROOT);
        return ALLOWED_EXTENSIONS.contains(lower) ? lower : null;
    }

    private String createNewFileName(String suffix) {
        String name = UUID.randomUUID().toString();
        int hash = name.hashCode();
        int d1 = hash & 0xF;
        int d2 = (hash >> 4) & 0xF;
        return StrUtil.format("/blogs/{}/{}/{}.{}", d1, d2, name, suffix);
    }

    private String stripLeadingSlashes(String path) {
        int index = 0;
        while (index < path.length() && path.charAt(index) == '/') {
            index++;
        }
        return path.substring(index);
    }
}
