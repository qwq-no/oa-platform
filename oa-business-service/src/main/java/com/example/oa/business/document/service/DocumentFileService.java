package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.oa.business.document.entity.DocArchive;
import com.example.oa.business.document.entity.DocExtractTask;
import com.example.oa.business.document.entity.DocSigned;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.mapper.DocArchiveMapper;
import com.example.oa.business.document.mapper.DocExtractTaskMapper;
import com.example.oa.business.document.mapper.DocSignedMapper;
import com.example.oa.business.document.mapper.DocTemplateMapper;
import com.example.oa.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 单文件删除（B86）：{@code DELETE /document/files/{id}} 的唯一入口。
 * <p>
 * 为什么要在 {@link FileStorageService#delete(Long)} 之上再加一层：底层只认「行 + 磁盘」，
 * 不知道文件被别人引用着。模板底稿被删掉，模板就渲染不出来；抽取任务的文件被删掉，
 * 校对台点开就是 404；档案和签章记录对应的是已交付件，删了等于证据丢失。
 * 所以先查引用，有引用一律拒绝并给中文原因，让用户自己去「文档设置」里按业务顺序删。
 * <p>
 * 引用判定全部<b>不区分软删</b>：{@code doc_template} 是物理删、{@code doc_archive} 只改状态
 * （{@code void} 仍是记录）、{@code doc_signed} 没有软删列，一律按「这一行存在就算引用」处理，
 * 宁可多拦一次，也不要删出悬空引用。
 * <p>
 * 注意 {@code doc_signed} 没有 {@code file_id} 列，它记的是 {@code source_file_id}（签名前的来源文件）
 * 和签名后的 {@code file_path}；能对上 {@code doc_file.id} 的只有 {@code source_file_id}。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentFileService {

    private final FileStorageService fileStorageService;
    private final DocTemplateMapper templateMapper;
    private final DocExtractTaskMapper taskMapper;
    private final DocArchiveMapper archiveMapper;
    private final DocSignedMapper signedMapper;

    /**
     * 删文件；被引用则抛 {@link BusinessException}，文件不存在按幂等成功处理。
     */
    public void delete(Long fileId) {
        if (fileId == null) {
            log.info("删除文件：fileId 为空，按幂等成功处理");
            return;
        }
        if (countOf(templateMapper.selectCount(
                new LambdaQueryWrapper<DocTemplate>().eq(DocTemplate::getDocxFileId, fileId))) > 0) {
            throw new BusinessException("该文件是模板底稿，请先在文档设置里删除模板");
        }
        if (countOf(taskMapper.selectCount(
                new LambdaQueryWrapper<DocExtractTask>().eq(DocExtractTask::getFileId, fileId))) > 0) {
            throw new BusinessException("该文件有抽取任务，删了会打断校对台");
        }
        if (countOf(archiveMapper.selectCount(
                new LambdaQueryWrapper<DocArchive>().eq(DocArchive::getFileId, fileId))) > 0) {
            throw new BusinessException("该文件已归档，不能删除");
        }
        if (countOf(signedMapper.selectCount(
                new LambdaQueryWrapper<DocSigned>().eq(DocSigned::getSourceFileId, fileId))) > 0) {
            throw new BusinessException("该文件有签章记录，不能删除");
        }
        fileStorageService.delete(fileId);
        log.info("删除文件 {}：无模板/抽取/档案/签章引用，已物理删除并标记 deleted=1", fileId);
    }

    /** {@code selectCount} 返回 {@code Long}，Mockito 未打桩时是 null，统一按 0 处理 */
    private static long countOf(Long count) {
        return count == null ? 0L : count;
    }
}
