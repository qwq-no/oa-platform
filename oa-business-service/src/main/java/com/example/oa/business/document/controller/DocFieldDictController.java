package com.example.oa.business.document.controller;

import com.example.oa.business.document.entity.DocFieldDict;
import com.example.oa.business.document.service.DocFieldDictService;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 字段字典维护（HTTP 层：只管入参与 Result 包装，规则在 {@link DocFieldDictService}）。
 * <p>
 * B25 起字典属于模板：{@code templateId} 优先，{@code docType} 只为兼容旧前端而保留
 * （读的是种子行；两个都不给就报错）。
 */
@RestController
@RequestMapping("/document/field-dict")
@RequiredArgsConstructor
public class DocFieldDictController {

    private final DocFieldDictService dictService;

    @GetMapping
    @RequirePermission("document:extract")
    public Result<List<DocFieldDict>> list(@RequestParam(required = false) Long templateId,
                                           @RequestParam(required = false) String docType) {
        return Result.success(dictService.list(templateId, docType));
    }

    @PostMapping
    @RequirePermission("document:extract")
    public Result<DocFieldDict> save(@RequestBody Map<String, Object> body) {
        return Result.success(dictService.save(body));
    }

    /** 追加一个别名（学到新写法时用） */
    @PostMapping("/{id}/aliases")
    @RequirePermission("document:extract")
    public Result<DocFieldDict> addAlias(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return Result.success(dictService.addAlias(id, body));
    }

    @DeleteMapping("/{id}")
    @RequirePermission("document:extract")
    public Result<Void> delete(@PathVariable Long id) {
        dictService.delete(id);
        return Result.success();
    }
}
