package com.hmdp.controller;

import com.hmdp.dto.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class UploadControllerTest {

    @TempDir
    Path tempDir;

    private UploadController uploadController;

    @BeforeEach
    void setUp() {
        uploadController = new UploadController(tempDir.toString());
    }

    @Test
    void uploadImage_shouldRejectEmptyFileAndDisallowedExtensions() {
        MockMultipartFile emptyFile = new MockMultipartFile(
                "file", "empty.jpg", "image/jpeg", new byte[0]);
        Result emptyRes = uploadController.uploadImage(emptyFile);
        assertFalse(emptyRes.getSuccess());
        assertEquals("上传文件不能为空", emptyRes.getErrorMsg());

        MockMultipartFile exeFile = new MockMultipartFile(
                "file", "evil.exe", "application/octet-stream", "MZ".getBytes(StandardCharsets.UTF_8));
        Result exeRes = uploadController.uploadImage(exeFile);
        assertFalse(exeRes.getSuccess());
        assertTrue(exeRes.getErrorMsg().contains("仅支持"));

        MockMultipartFile noExtFile = new MockMultipartFile(
                "file", "avatar", "image/png", "data".getBytes(StandardCharsets.UTF_8));
        assertFalse(uploadController.uploadImage(noExtFile).getSuccess());
    }

    @Test
    void uploadImage_shouldAcceptWhitelistedExtensionsCaseInsensitivelyAndPersistFile() {
        MockMultipartFile jpgFile = new MockMultipartFile(
                "file", "Photo.JPG", "image/jpeg", "fake-jpg-bytes".getBytes(StandardCharsets.UTF_8));

        Result res = uploadController.uploadImage(jpgFile);
        assertTrue(res.getSuccess());
        String returnedPath = (String) res.getData();
        assertNotNull(returnedPath);
        assertTrue(returnedPath.startsWith("/blogs/"));
        assertTrue(returnedPath.endsWith(".jpg"));

        Path savedFile = tempDir.resolve(returnedPath.substring(1));
        assertTrue(Files.isRegularFile(savedFile));
    }

    @Test
    void deleteBlogImg_shouldDeleteFileWithAndWithoutImgsPrefix() throws Exception {
        Path file1 = tempDir.resolve("blogs/1/2/test1.png");
        Path file2 = tempDir.resolve("blogs/3/4/test2.webp");
        Files.createDirectories(file1.getParent());
        Files.createDirectories(file2.getParent());
        Files.write(file1, "img1".getBytes(StandardCharsets.UTF_8));
        Files.write(file2, "img2".getBytes(StandardCharsets.UTF_8));

        Result res1 = uploadController.deleteBlogImg("/imgs/blogs/1/2/test1.png");
        assertTrue(res1.getSuccess());
        assertFalse(Files.exists(file1));

        Result res2 = uploadController.deleteBlogImg("/blogs/3/4/test2.webp");
        assertTrue(res2.getSuccess());
        assertFalse(Files.exists(file2));
    }

    @Test
    void deleteBlogImg_shouldBlockDirectoryTraversalAndDirectoryDeletion() throws Exception {
        Path outsideFile = tempDir.resolve("icons/logo.png");
        Files.createDirectories(outsideFile.getParent());
        Files.write(outsideFile, "keep-me".getBytes(StandardCharsets.UTF_8));

        Path blogSubDir = tempDir.resolve("blogs/1/2");
        Files.createDirectories(blogSubDir);

        assertFalse(uploadController.deleteBlogImg("/imgs/blogs/../../icons/logo.png").getSuccess());
        assertFalse(uploadController.deleteBlogImg("../../icons/logo.png").getSuccess());
        assertFalse(uploadController.deleteBlogImg("..\\..\\icons\\logo.png").getSuccess());
        assertFalse(uploadController.deleteBlogImg("/imgs/icons/logo.png").getSuccess());
        assertTrue(Files.exists(outsideFile));

        assertFalse(uploadController.deleteBlogImg("/imgs/blogs").getSuccess());
        assertFalse(uploadController.deleteBlogImg("/imgs/blogs/1/2").getSuccess());
        assertTrue(Files.isDirectory(blogSubDir));
    }
}
