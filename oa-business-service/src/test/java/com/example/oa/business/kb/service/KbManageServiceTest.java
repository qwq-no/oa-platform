package com.example.oa.business.kb.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.business.kb.entity.KbDoc;
import com.example.oa.business.kb.mapper.KbChunkMapper;
import com.example.oa.business.kb.mapper.KbDocMapper;
import com.example.oa.business.kb.vo.KbDocVO;
import com.example.oa.business.kb.vo.KbRebuildVO;
import com.example.oa.business.kb.vo.KbUploadResultVO;
import com.example.oa.common.exception.BusinessException;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 知识库管理（B88）：列表过滤、上传校验与落盘、删除（含幂等）、重建索引。
 * <p>
 * 这里不碰真库、真索引：{@link KbDocMapper} 与 {@link KbIndexService} 都是 mock，
 * 目录用 {@code @TempDir}——「删完磁盘文件没了」「上传只留正式文件不留 .tmp」
 * 这两条恰恰是只能在真实文件系统上验的，所以别把它们也 mock 掉。
 */
class KbManageServiceTest {

    private KbDocMapper docMapper;
    private KbChunkMapper chunkMapper;
    private KbIndexService indexService;
    private KbImportService importService;
    private KbManageService service;

    @BeforeEach
    void setUp() {
        docMapper = mock(KbDocMapper.class);
        chunkMapper = mock(KbChunkMapper.class);
        indexService = mock(KbIndexService.class);
        importService = mock(KbImportService.class);
        service = new KbManageService(docMapper, chunkMapper, indexService, importService);
    }

    /**
     * 纯单测里没有 MyBatis 的启动流程，{@code LambdaQueryWrapper} 解析列名时找不到实体元数据
     * （报 "can not find lambda cache"）。手动初始化一次就够，不影响别的用例。
     */
    @BeforeAll
    static void initLambdaCache() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), KbDoc.class);
    }

    // ------------------------------------------------------------------ 列表

    @Test
    void 列表按关键字与分类过滤且分页大小被封顶() {
        doReturn(new Page<KbDoc>(2, 50, 0)).when(docMapper).selectPage(any(), any());

        service.list("差旅", "制度", 2, 999);

        verify(docMapper).selectPage(
                argThat((Page<KbDoc> p) -> p.getCurrent() == 2 && p.getSize() == 50),
                argThat(query -> {
                    LambdaQueryWrapper<KbDoc> lqw = (LambdaQueryWrapper<KbDoc>) query;
                    String sql = lqw.getSqlSegment();
                    return sql.contains("deleted")
                            && sql.contains("title")
                            && sql.contains("doc_key")
                            && sql.contains("category")
                            && lqw.getParamNameValuePairs().containsValue("制度")
                            && lqw.getParamNameValuePairs().containsValue("%差旅%");
                }));
    }

    @Test
    void 列表把实体映射成管理页字段() {
        KbDoc doc = new KbDoc();
        doc.setId(7L);
        doc.setDocKey("制度/差旅费管理办法");
        doc.setTitle("差旅费管理办法");
        doc.setCategory("制度");
        doc.setChunkCount(12);
        doc.setVersion("v2");
        doc.setDeptScope("d1,d2");
        doc.setRoleScope(null);
        doc.setUpdatedAt(LocalDateTime.of(2026, 12, 1, 9, 30));

        Page<KbDoc> dbPage = new Page<>(1, 10, 1);
        dbPage.setRecords(List.of(doc));
        doReturn(dbPage).when(docMapper).selectPage(any(), any());

        KbDocVO vo = service.list(null, null, null, null).getRecords().get(0);

        assertEquals(7L, vo.getId());
        assertEquals("制度/差旅费管理办法", vo.getDocKey());
        assertEquals("差旅费管理办法", vo.getTitle());
        assertEquals("制度", vo.getCategory());
        assertEquals(12, vo.getChunkCount());
        assertEquals("v2", vo.getVersion());
        assertEquals("d1,d2", vo.getDeptScope());
        assertNull(vo.getRoleScope());
        assertEquals(LocalDateTime.of(2026, 12, 1, 9, 30), vo.getUpdatedAt());
    }

    @Test
    void 分页大小不传或非法时回落到默认值() {
        assertEquals(10, KbManageService.clampPageSize(null));
        assertEquals(10, KbManageService.clampPageSize(0));
        assertEquals(10, KbManageService.clampPageSize(-3));
        assertEquals(7, KbManageService.clampPageSize(7));
        assertEquals(50, KbManageService.clampPageSize(999));
    }

    // ------------------------------------------------------------------ 上传校验

    @Test
    void 上传只收md且非空且不超过5MB() {
        assertMsg("请选择要上传的文件", () -> KbManageService.validateUpload(null, 1));
        assertMsg("请选择要上传的文件", () -> KbManageService.validateUpload("  ", 1));
        assertMsg("只支持 Markdown（.md）文件", () -> KbManageService.validateUpload("制度.pdf", 100));
        assertMsg("文件是空的", () -> KbManageService.validateUpload("制度.md", 0));
        assertMsg("文件超过 5 MB，请拆分后再上传",
                () -> KbManageService.validateUpload("制度.md", KbManageService.MAX_UPLOAD_BYTES + 1));
        // 边界：正好 5 MB 放行
        KbManageService.validateUpload("制度.MD", KbManageService.MAX_UPLOAD_BYTES);
    }

    @Test
    void 文档键只保留安全字符并拒绝空键与下划线开头() {
        assertEquals("差旅费管理办法", KbManageService.normalizeDocKey("制度/差旅费管理办法.md"));
        assertEquals("会议室使用管理办法", KbManageService.normalizeDocKey("  会议室使用管理办法.MD  "));
        // Windows 复制来的反斜杠路径只留最后一段
        assertEquals("采购管理办法", KbManageService.normalizeDocKey("制度\\采购管理办法.md"));
        // 空格、括号、点号这类展示性字符不进稳定键（标题走 front-matter）
        assertEquals("会议室使用管理办法试行", KbManageService.normalizeDocKey("会议室使用管理办法（试行）.md"));
        assertEquals("a-b_c9", KbManageService.normalizeDocKey("a-b_c9.md"));

        assertMsg("文档标识不能为空", () -> KbManageService.normalizeDocKey("  "));
        assertMsg("文档标识不能为空", () -> KbManageService.normalizeDocKey("。。.md"));
        assertMsg("文档标识不能以 _ 开头", () -> KbManageService.normalizeDocKey("_outline.md"));
        assertMsg("文档标识超过", () -> KbManageService.normalizeDocKey("长".repeat(65) + ".md"));
    }

    @Test
    void 上传成功会落盘正式文件且不留临时文件(@TempDir Path root) throws IOException {
        when(importService.rootDir()).thenReturn(root);
        when(importService.importFile(any(), eq("会议室使用管理办法.md")))
                .thenReturn(new KbImportService.ImportedDoc(88L, "会议室使用管理办法", 3, 2));
        MockMultipartFile file = new MockMultipartFile("file", "会议室使用管理办法.md",
                "text/markdown", "# 会议室使用管理办法\n正文".getBytes(StandardCharsets.UTF_8));

        // 传入带目录的 docKey：清洗后只留文件名，落到语料根目录
        KbUploadResultVO vo = service.upload(file, "制度/会议室使用管理办法.md");

        assertEquals(88L, vo.getDocId());
        assertEquals("会议室使用管理办法", vo.getDocKey());
        assertEquals(3, vo.getChunks());
        assertEquals(2, vo.getEmbedded());
        assertTrue(Files.exists(root.resolve("会议室使用管理办法.md")), "正式语料文件应已就位");
        try (Stream<Path> files = Files.walk(root)) {
            assertTrue(files.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")),
                    "导入完不该留下 .upload-*.tmp");
        }
    }

    @Test
    void 上传解析失败时不覆盖同名旧语料(@TempDir Path root) throws IOException {
        when(importService.rootDir()).thenReturn(root);
        when(importService.importFile(any(), eq("差旅费管理办法.md")))
                .thenThrow(new BusinessException("缺少 title 且正文没有 H1"));
        Path target = root.resolve("差旅费管理办法.md");
        Files.writeString(target, "# 旧版本\n原有内容");
        MockMultipartFile file = new MockMultipartFile("file", "差旅费管理办法.md",
                "text/markdown", "坏文件".getBytes(StandardCharsets.UTF_8));

        assertMsg("缺少 title", () -> service.upload(file, "差旅费管理办法"));
        assertEquals("# 旧版本\n原有内容", Files.readString(target), "解析失败不该动旧文件");
        try (Stream<Path> files = Files.walk(root)) {
            assertTrue(files.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")));
        }
    }

    @Test
    void 上传文件名为空时提示选文件() {
        MockMultipartFile empty = new MockMultipartFile("file", "", "text/markdown", new byte[0]);
        assertMsg("请选择要上传的文件", () -> service.upload(empty, null));
        assertMsg("请选择要上传的文件", () -> service.upload(null, null));
    }

    // ------------------------------------------------------------------ 删除

    @Test
    void 删除软删文档与块并删磁盘文件且重建索引(@TempDir Path root) throws IOException {
        when(importService.rootDir()).thenReturn(root);
        KbDoc doc = doc(7L, "制度/差旅费管理办法", 0);
        when(docMapper.selectById(7L)).thenReturn(doc);
        Path file = root.resolve("制度/差旅费管理办法.md");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "# 差旅费管理办法");

        service.delete(7L);

        verify(docMapper).updateById(argThat((KbDoc d) -> Integer.valueOf(1).equals(d.getDeleted())));
        verify(chunkMapper).softDeleteByDocId(7L);
        verify(indexService).rebuild();
        assertFalse(Files.exists(file), "磁盘 .md 必须删掉，否则下次 importAll 又扫回来");
    }

    @Test
    void 重复删除幂等且不再动块和索引(@TempDir Path root) {
        when(importService.rootDir()).thenReturn(root);
        when(docMapper.selectById(7L)).thenReturn(doc(7L, "制度/差旅费管理办法", 1));

        service.delete(7L);

        verify(chunkMapper, never()).softDeleteByDocId(anyLong());
        verify(indexService, never()).rebuild();
        verify(docMapper, never()).updateById(any(KbDoc.class));
    }

    @Test
    void 删除不存在的文档报文档不存在() {
        when(docMapper.selectById(404L)).thenReturn(null);
        assertMsg("文档不存在", () -> service.delete(404L));
        assertMsg("文档不存在", () -> service.delete(null));
    }

    @Test
    void 文档键带空值时不会去删语料目录(@TempDir Path root) {
        when(importService.rootDir()).thenReturn(root);
        when(docMapper.selectById(9L)).thenReturn(doc(9L, null, 0));

        service.delete(9L);

        verify(chunkMapper).softDeleteByDocId(9L);
        verify(indexService).rebuild();
    }

    // ------------------------------------------------------------------ 重建索引

    @Test
    void 重建索引返回块数与向量数() {
        when(indexService.rebuild()).thenReturn(225);
        when(indexService.vectorCount()).thenReturn(0);

        KbRebuildVO vo = service.rebuild();

        assertEquals(225, vo.getIndexedChunks());
        assertEquals(0, vo.getVectorCount());
    }

    // ------------------------------------------------------------------ 工具

    private static KbDoc doc(Long id, String docKey, int deleted) {
        KbDoc doc = new KbDoc();
        doc.setId(id);
        doc.setDocKey(docKey);
        doc.setTitle(docKey);
        doc.setDeleted(deleted);
        return doc;
    }

    private static void assertMsg(String expected, ThrowingRunnable action) {
        BusinessException e = assertThrows(BusinessException.class, action::run);
        assertTrue(e.getMsg() != null && e.getMsg().contains(expected),
                "提示应包含「" + expected + "」，实际：" + e.getMsg());
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
