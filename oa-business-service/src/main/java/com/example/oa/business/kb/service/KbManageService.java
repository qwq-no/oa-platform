package com.example.oa.business.kb.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.business.kb.entity.KbDoc;
import com.example.oa.business.kb.mapper.KbChunkMapper;
import com.example.oa.business.kb.mapper.KbDocMapper;
import com.example.oa.business.kb.vo.KbDocVO;
import com.example.oa.business.kb.vo.KbRebuildVO;
import com.example.oa.business.kb.vo.KbUploadResultVO;
import com.example.oa.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;

/**
 * 知识库管理（B88）：列表 / 上传 / 删除 / 重建索引。
 * <p>
 * 为什么单独一个 Service 而不是塞进 {@link KbImportService}：
 * 导入是「扫目录、批量落库」，管理是「单篇增删 + 分页查询」，两者的锁与事务边界不同。
 * 这里只复用 {@link KbImportService#importFile}，不重复写解析/切分/向量化。
 * <p>
 * 三条刻意的口径：
 * <ul>
 *   <li><b>删除必须删磁盘 .md</b>：{@code importAll} 扫的是目录，只软删库行的话，
 *       下次整库导入会把这篇「捞回来」，用户眼里就是删不掉；</li>
 *   <li><b>不上传就落盘再解析</b>：先落临时文件 → 解析成功才 rename 到正式路径，
 *       解析失败时不会把原来那篇同名语料覆盖成坏文件；</li>
 *   <li><b>一律软删</b>（{@code deleted=1}）：块 id 是历史答案里的引用编号，物理删会让旧引用断掉。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KbManageService {

    /** 上传上限 5 MB（plan 88 §二-2）；超过不落盘，直接给业务提示。 */
    public static final long MAX_UPLOAD_BYTES = 5L * 1024 * 1024;
    /** kb_doc.doc_key 是 VARCHAR(64)，超了会截断/报错，所以先挡在服务层。 */
    public static final int MAX_DOC_KEY_LENGTH = 64;
    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;

    private final KbDocMapper docMapper;
    private final KbChunkMapper chunkMapper;
    private final KbIndexService indexService;
    private final KbImportService importService;

    // ------------------------------------------------------------------ 列表

    /** 分页列表：只列未删的，按最近更新排（刚上传/刚改过的排前面）。 */
    public IPage<KbDocVO> list(String keyword, String category, Integer page, Integer pageSize) {
        int current = page == null || page < 1 ? 1 : page;
        int size = clampPageSize(pageSize);

        LambdaQueryWrapper<KbDoc> query = Wrappers.lambdaQuery(KbDoc.class)
                .eq(KbDoc::getDeleted, 0);
        String kw = trimToNull(keyword);
        if (kw != null) {
            query.and(w -> w.like(KbDoc::getTitle, kw).or().like(KbDoc::getDocKey, kw));
        }
        String cat = trimToNull(category);
        if (cat != null) {
            query.eq(KbDoc::getCategory, cat);
        }
        query.orderByDesc(KbDoc::getUpdatedAt).orderByDesc(KbDoc::getId);

        IPage<KbDoc> result = docMapper.selectPage(new Page<>(current, size), query);
        Page<KbDocVO> voPage = new Page<>(result.getCurrent(), result.getSize(), result.getTotal());
        List<KbDocVO> records = result.getRecords().stream().map(KbManageService::toVO).toList();
        voPage.setRecords(records);
        return voPage;
    }

    /** pageSize 落在 [1, 50]；不传/非法 → 10（别让一次请求把整库拖回来）。 */
    static int clampPageSize(Integer pageSize) {
        if (pageSize == null || pageSize < 1) return DEFAULT_PAGE_SIZE;
        return Math.min(pageSize, MAX_PAGE_SIZE);
    }

    static KbDocVO toVO(KbDoc doc) {
        KbDocVO vo = new KbDocVO();
        vo.setId(doc.getId());
        vo.setDocKey(doc.getDocKey());
        vo.setTitle(doc.getTitle());
        vo.setCategory(doc.getCategory());
        vo.setChunkCount(doc.getChunkCount());
        vo.setVersion(doc.getVersion());
        vo.setDeptScope(doc.getDeptScope());
        vo.setRoleScope(doc.getRoleScope());
        vo.setEffectiveDate(doc.getEffectiveDate());
        vo.setUpdatedAt(doc.getUpdatedAt());
        return vo;
    }

    // ------------------------------------------------------------------ 上传

    /**
     * 上传一篇 Markdown：校验 → 落临时文件 → 单篇导入 → 移到正式路径 → 重建索引。
     * <p>
     * 顺序上「先导入再改名」是有意的：解析失败时正式路径上那篇旧语料原封不动，
     * 不会出现「传了个坏文件，把库里同名制度覆盖坏、下次整库导入还报错」。
     */
    public KbUploadResultVO upload(MultipartFile file, String docKey) {
        if (file == null) {
            throw new BusinessException("请选择要上传的文件");
        }
        validateUpload(file.getOriginalFilename(), file.getSize());
        String key = normalizeDocKey(docKey == null || docKey.isBlank()
                ? file.getOriginalFilename() : docKey);

        Path root = importService.rootDir();
        String rel = key + ".md";
        Path target = resolveUnderRoot(root, rel);
        Path tmp = null;
        try {
            Files.createDirectories(root);
            // 临时文件放在语料目录里：同一分区才能 rename；`.tmp` 后缀不会被 importAll 扫到
            tmp = Files.createTempFile(root, ".upload-", ".tmp");
            // 不用 transferTo：Tomcat 的 Part.write 遇到已存在的目标文件会报错，而临时文件是刚建的
            Files.write(tmp, file.getBytes());

            KbImportService.ImportedDoc imported = importService.importFile(tmp, rel);
            Files.createDirectories(target.getParent());
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            log.info("知识库上传 {}：{} 块 / {} 块已向量化", key, imported.chunks(), imported.embedded());
            return new KbUploadResultVO(imported.docId(), imported.docKey(),
                    imported.chunks(), imported.embedded());
        } catch (IOException e) {
            throw new BusinessException("保存语料文件失败：" + e.getMessage());
        } finally {
            deleteQuietly(tmp, "上传临时文件");
        }
    }

    /** 只收 .md、非空、≤ 5 MB（前端也拦，但接口不能只信前端）。 */
    static void validateUpload(String filename, long size) {
        String name = filename == null ? "" : filename.trim();
        if (name.isEmpty()) {
            throw new BusinessException("请选择要上传的文件");
        }
        if (!name.toLowerCase(Locale.ROOT).endsWith(".md")) {
            throw new BusinessException("只支持 Markdown（.md）文件");
        }
        if (size <= 0) {
            throw new BusinessException("文件是空的");
        }
        if (size > MAX_UPLOAD_BYTES) {
            throw new BusinessException("文件超过 5 MB，请拆分后再上传");
        }
    }

    /**
     * 生成稳定键：去空白、去 .md 后缀、**只保留** {@code [A-Za-z0-9_一-龥-]}（plan 88 §二-2 的清洗口径）。
     *
     * <p>为什么把路径分隔符直接丢掉而不是报错：上传来源是浏览器的文件名，用户会把
     * 「制度/差旅费管理办法.md」这种带目录的名字粘进来，报错等于让人自己改文件名；
     * 丢掉后落到语料根目录、同名即覆盖，行为可预期。空格、括号等也一并去掉
     * （`doc_key` 是稳定键，不是展示名——展示名走 front-matter 的 `title`）。
     */
    static String normalizeDocKey(String raw) {
        String key = raw == null ? "" : raw.trim().replace('\\', '/');
        if (key.toLowerCase(Locale.ROOT).endsWith(".md")) {
            key = key.substring(0, key.length() - 3);
        }
        // 只留最后一段：doc_key 是平铺的，带目录的会被写到语料根目录
        int slash = key.lastIndexOf('/');
        if (slash >= 0) {
            key = key.substring(slash + 1);
        }
        key = key.replaceAll("[^A-Za-z0-9_\\u4e00-\\u9fa5-]", "");
        if (key.isEmpty()) {
            throw new BusinessException("文档标识不能为空（去掉特殊字符后没有可用字符）");
        }
        if (key.startsWith("_")) {
            throw new BusinessException("文档标识不能以 _ 开头（那是目录索引文件的约定）");
        }
        if (key.length() > MAX_DOC_KEY_LENGTH) {
            throw new BusinessException("文档标识超过 " + MAX_DOC_KEY_LENGTH + " 个字符，请改短文件名");
        }
        return key;
    }

    private static Path resolveUnderRoot(Path root, String rel) {
        Path target = root.resolve(rel).normalize();
        if (!target.startsWith(root)) {
            throw new BusinessException("文档标识不合法：不能写到语料目录之外");
        }
        return target;
    }

    // ------------------------------------------------------------------ 删除

    /**
     * 删除一篇：软删文档 + 其全部块 + 删磁盘 .md + 重建索引。
     * <p>
     * 幂等：已经删过的再删一次直接成功（前端重试、双击都不该报错）；
     * 但 id 根本不存在仍然报「文档不存在」，否则打错 id 也会被当成成功。
     */
    public void delete(Long id) {
        if (id == null) {
            throw new BusinessException("文档不存在");
        }
        KbDoc doc = docMapper.selectById(id);
        if (doc == null) {
            throw new BusinessException("文档不存在");
        }
        if (Integer.valueOf(1).equals(doc.getDeleted())) {
            log.info("知识库删除 {}：已是删除状态，幂等返回", doc.getDocKey());
            return;
        }

        doc.setDeleted(1);
        docMapper.updateById(doc);
        chunkMapper.softDeleteByDocId(doc.getId());

        Path file = corpusFile(doc.getDocKey());
        if (file != null && !deleteQuietly(file, "语料文件")) {
            log.warn("知识库删除 {}：磁盘文件不存在（可能早已手工移走）", doc.getDocKey());
        }

        try {
            indexService.rebuild();
        } catch (Exception e) {
            // 库已删干净，索引重建失败只影响本次进程内检索，下次重建自愈
            log.warn("知识库删除后重建索引失败：{}", e.getMessage());
        }
        log.info("知识库删除 {}（id={}）", doc.getDocKey(), doc.getId());
    }

    /** docKey → 磁盘路径；越界或空键返回 null（脏数据不该把删除动作带出语料目录）。 */
    Path corpusFile(String docKey) {
        if (docKey == null || docKey.isBlank()) return null;
        Path root = importService.rootDir();
        Path target = root.resolve(docKey + ".md").normalize();
        return target.startsWith(root) ? target : null;
    }

    /** @return true = 文件确实被删；false = 本来就没有 */
    private static boolean deleteQuietly(Path path, String what) {
        if (path == null) return false;
        try {
            return Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("删除{}失败：{}（{}）", what, path, e.getMessage());
            return false;
        }
    }

    // ------------------------------------------------------------------ 重建索引

    /**
     * 手动重建索引（B88）：整库还原 / SQL 直灌后 {@code kb_chunk} 变了但内存索引不会自己刷，
     * 表现是问答全「没有材料」——这个端点就是给那种情况留的后门。
     */
    public KbRebuildVO rebuild() {
        int chunks = indexService.rebuild();
        int vectors = indexService.vectorCount();
        log.info("知识库索引手动重建：{} 块 / {} 条向量", chunks, vectors);
        return new KbRebuildVO(chunks, vectors);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
