package com.example.oa.business.document.service;

import com.example.oa.business.context.UserContext;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.mapper.DocFileMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.UUID;

/**
 * 文件存储。文件实体落磁盘，库里只存相对路径与摘要。
 * <p>
 * 写入采用"先写临时文件再原子移动"，避免事务失败后留下半个文件。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileStorageService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final DocFileMapper docFileMapper;

    @Value("${document.storage.root:./data/document}")
    private String storageRoot;

    public Path root() {
        return Paths.get(storageRoot).toAbsolutePath().normalize();
    }

    /** 保存上传文件，返回已入库的文件记录 */
    public DocFile store(MultipartFile file, String category, String uploaderId) throws IOException {
        String original = file.getOriginalFilename() == null ? "unnamed" : file.getOriginalFilename();
        String ext = extOf(original);
        String day = LocalDateTime.now().format(DAY);
        String name = UUID.randomUUID().toString().replace("-", "") + (ext.isEmpty() ? "" : "." + ext);
        Path dir = root().resolve(category).resolve(day);
        Files.createDirectories(dir);

        Path tmp = Files.createTempFile(dir, "upload-", ".tmp");
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
        }
        String sha256 = sha256Of(tmp);
        Path target = dir.resolve(name);
        Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);

        DocFile record = new DocFile();
        record.setFileName(original);
        record.setFilePath(root().relativize(target).toString().replace('\\', '/'));
        record.setSha256(sha256);
        record.setSizeBytes(Files.size(target));
        record.setMime(file.getContentType());
        record.setUploaderId(uploaderId);
        record.setDeleted(0);
        record.setCreatedAt(LocalDateTime.now());
        docFileMapper.insert(record);
        return record;
    }

    /** 保存内存中的内容（渲染产物等） */
    public DocFile store(byte[] content, String fileName, String mime, String category) throws IOException {
        String ext = extOf(fileName);
        String day = LocalDateTime.now().format(DAY);
        String name = UUID.randomUUID().toString().replace("-", "") + (ext.isEmpty() ? "" : "." + ext);
        Path dir = root().resolve(category).resolve(day);
        Files.createDirectories(dir);

        Path tmp = Files.createTempFile(dir, "gen-", ".tmp");
        Files.write(tmp, content);
        String sha256 = sha256Of(tmp);
        Path target = dir.resolve(name);
        Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);

        DocFile record = new DocFile();
        record.setFileName(fileName);
        record.setFilePath(root().relativize(target).toString().replace('\\', '/'));
        record.setSha256(sha256);
        record.setSizeBytes((long) content.length);
        record.setMime(mime);
        record.setUploaderId("system");
        record.setDeleted(0);
        record.setCreatedAt(LocalDateTime.now());
        docFileMapper.insert(record);
        return record;
    }

    public DocFile require(Long id) {
        DocFile file = docFileMapper.selectById(id);
        if (file == null || Integer.valueOf(1).equals(file.getDeleted())) {
            throw new com.example.oa.common.exception.BusinessException("文件不存在: " + id);
        }
        return file;
    }

    /** 解析为绝对路径，并校验没有越出存储根目录 */
    public Path pathOf(DocFile file) {
        Path p = root().resolve(file.getFilePath()).normalize();
        if (!p.startsWith(root())) {
            throw new com.example.oa.common.exception.BusinessException("非法文件路径");
        }
        return p;
    }

    public static String sha256Of(Path path) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            return sha256Of(in);
        }
    }

    public static String sha256Of(InputStream in) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (DigestInputStream dis = new DigestInputStream(in, digest)) {
                byte[] buf = new byte[8192];
                while (dis.read(buf) != -1) {
                    // 读完即可，摘要由流自动更新
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    public static String sha256OfText(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String extOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase();
    }
}
