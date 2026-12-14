package com.example.oa.business.kb.service;

import com.example.oa.business.kb.support.KbMarkdown;
import com.example.oa.business.kb.support.MarkdownChunker;
import com.example.oa.business.kb.vo.KbImportResultVO;
import com.example.oa.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;

/**
 * 语料导入：扫 {@code data/kb/**}{@code /*.md} → 解析 → 切分 → 落库 → 重建索引。
 * <p>
 * 几个刻意的口径：
 * <ul>
 *   <li>以 {@code _} 开头的文件跳过（如 {@code _outline.md} 是目录索引，不是语料），
 *       跳过项进 {@code skipped} 而不是 {@code errors}；</li>
 *   <li>文件名排序后再导，保证两次导入的 doc 顺序、块 id 顺序一致；</li>
 *   <li>单篇失败（缺标题、front-matter 写错）记进 {@code errors}，**不影响其它篇**；</li>
 *   <li>并发加锁：单人系统，一个进程内互斥就够，不引分布式锁。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KbImportService {

    private final KbDocWriter docWriter;
    private final KbIndexService indexService;
    private final KbEmbedService embedService;

    @Value("${kb.data-dir:./data/kb}")
    private String dataDir;

    private final ReentrantLock lock = new ReentrantLock();

    public KbImportResultVO importAll() {
        if (!lock.tryLock()) {
            throw new BusinessException("已有导入在进行，请稍后重试");
        }
        try {
            return doImport();
        } finally {
            lock.unlock();
        }
    }

    private KbImportResultVO doImport() {
        Path root = Paths.get(dataDir).toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new BusinessException("语料目录不存在：" + root);
        }

        KbImportResultVO result = new KbImportResultVO();
        List<Path> files = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(root)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".md"))
                    .sorted(Comparator.comparing(p -> relative(root, p)))
                    .forEach(files::add);
        } catch (IOException e) {
            throw new BusinessException("扫描语料目录失败：" + e.getMessage());
        }

        int totalChunks = 0;
        int totalEmbedded = 0;
        for (Path file : files) {
            String rel = relative(root, file);
            if (file.getFileName().toString().startsWith("_")) {
                result.getSkipped().add(rel + "（以 _ 开头的索引文件不入库）");
                continue;
            }
            try {
                OneResult one = importOne(file, rel);
                if (one.chunks() >= 0) {
                    result.setDocs(result.getDocs() + 1);
                    totalChunks += one.chunks();
                    totalEmbedded += one.embedded();
                }
            } catch (BusinessException e) {
                result.getErrors().add(new KbImportResultVO.Error(rel, e.getMsg()));
            } catch (Exception e) {
                log.warn("导入 {} 失败", rel, e);
                result.getErrors().add(new KbImportResultVO.Error(rel, String.valueOf(e.getMessage())));
            }
        }
        result.setChunks(totalChunks);
        result.setEmbedded(totalEmbedded);

        try {
            indexService.rebuild();
        } catch (Exception e) {
            log.warn("导入后重建索引失败：{}", e.getMessage());
        }
        log.info("知识库导入完成：{} 篇 / {} 块 / {} 块已向量化 / {} 跳过 / {} 失败",
                result.getDocs(), result.getChunks(), result.getEmbedded(),
                result.getSkipped().size(), result.getErrors().size());
        return result;
    }

    /**
     * 单篇结果：落库的文档 id + 块数 + 补向量块数（补向量失败只记 0，不影响 chunks）。
     * <p>
     * B88 补了 {@code docId}：上传接口要把「导进去的是哪一行」回给前端。
     */
    private record OneResult(Long docId, int chunks, int embedded) {
    }

    /** 单篇导入结果（B88 上传用）：docKey 是落库的稳定键，不含 .md。 */
    public record ImportedDoc(Long docId, String docKey, int chunks, int embedded) {
    }

    /** 语料根目录（绝对、归一化）。上传接口落盘前要用它做越界校验。 */
    public Path rootDir() {
        return Paths.get(dataDir).toAbsolutePath().normalize();
    }

    /**
     * 单篇导入（B88 上传用）：调用方负责把文件放好，这里只解析 → 落库 → 补向量 → 重建索引。
     * <p>
     * 与 {@link #importAll()} 共用同一把锁：一边在整库导入时，另一边不能插队改索引。
     *
     * @param file 已落盘的语料文件
     * @param rel  相对语料根目录的路径（决定 doc_key，如 {@code 制度/差旅费管理办法.md}）
     */
    public ImportedDoc importFile(Path file, String rel) {
        if (!lock.tryLock()) {
            throw new BusinessException("已有导入在进行，请稍后重试");
        }
        try {
            OneResult one;
            try {
                one = importOne(file, rel);
            } catch (IOException e) {
                throw new BusinessException("读取语料文件失败：" + e.getMessage());
            }
            if (one.chunks() < 0) {
                throw new BusinessException("该文件没有可入库的内容");
            }
            try {
                indexService.rebuild();
            } catch (Exception e) {
                // 与 importAll 口径一致：索引重建失败不回滚已落库的内容，检索等下次重建
                log.warn("单篇导入后重建索引失败：{}", e.getMessage());
            }
            return new ImportedDoc(one.docId(), stripMd(rel), one.chunks(), one.embedded());
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return 落库的块数；返回负数表示"不算成功也不报错"（当前没有这种情况，留作扩展位）
     */
    private OneResult importOne(Path file, String rel) throws IOException {
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        KbMarkdown.MarkdownDoc md = KbMarkdown.parse(raw, rel);

        String title = md.resolvedTitle();
        if (title == null) {
            throw new BusinessException("缺少 title 且正文没有 H1");
        }
        String category = (md.frontMatter() != null && md.frontMatter().category() != null
                && !md.frontMatter().category().isBlank())
                ? md.frontMatter().category().trim()
                : parentDir(rel);

        List<MarkdownChunker.Draft> drafts = MarkdownChunker.chunk(title, md.body());
        if (drafts.isEmpty()) {
            throw new BusinessException("切分后没有有效块（全是标题/分隔线）");
        }

        String docKey = rel.toLowerCase().endsWith(".md")
                ? rel.substring(0, rel.length() - 3) : rel;
        String version = md.frontMatter() == null ? null : md.frontMatter().version();
        String deptScope = md.frontMatter() == null ? null : md.frontMatter().deptScope();
        String roleScope = md.frontMatter() == null ? null : md.frontMatter().roleScope();

        Long docId = docWriter.write(new KbDocWriter.WriteCommand(
                docKey, title, category,
                md.frontMatter() == null ? null : md.frontMatter().effectiveDate(),
                version, blankToNull(deptScope), blankToNull(roleScope), drafts));
        // 补向量：失败只返回 0，不影响本篇导入（向量是增强，不是主流程）
        int embedded = docId == null ? 0 : embedService.embedDoc(docId);
        return new OneResult(docId, drafts.size(), embedded);
    }

    private static String stripMd(String rel) {
        return rel.toLowerCase().endsWith(".md") ? rel.substring(0, rel.length() - 3) : rel;
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    private static String parentDir(String rel) {
        int slash = rel.lastIndexOf('/');
        return slash < 0 ? "" : rel.substring(0, slash);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
