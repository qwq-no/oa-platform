package com.example.oa.business.document.controller;

import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.service.SealSchemeService;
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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 印章方案：一个文档模板配多套「印章 + 位置」，生成页选一套直接盖。
 */
@RestController
@RequestMapping("/document")
@RequiredArgsConstructor
public class DocSealSchemeController {

    private final SealSchemeService schemeService;

    /** 某模板下的所有方案 */
    @GetMapping("/seal-schemes")
    public Result<List<Map<String, Object>>> list(@RequestParam Long templateId) {
        return Result.success(schemeService.list(templateId));
    }

    /** 保存（整方案覆盖）：body = { templateId, id?, name, items:[{sealId,page,xPct,yPct,diameterPct,diameterMm,opacity}] } */
    @RequirePermission("seal:manage")
    @PostMapping("/seal-schemes")
    public Result<Map<String, Object>> save(@RequestBody Map<String, Object> body) {
        Long templateId = body.get("templateId") == null ? null : Long.valueOf(body.get("templateId").toString());
        Long id = body.get("id") == null ? null : Long.valueOf(body.get("id").toString());
        String name = body.get("name") == null ? null : body.get("name").toString();
        List<SealSchemeService.ItemInput> items = new java.util.ArrayList<>();
        Object raw = body.get("items");
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> m)) {
                    continue;
                }
                items.add(new SealSchemeService.ItemInput(
                        num(m.get("sealId")) == null ? null : num(m.get("sealId")).longValue(),
                        num(m.get("page")) == null ? 1 : num(m.get("page")).intValue(),
                        dec(m.get("xPct")), dec(m.get("yPct")),
                        dec(m.get("diameterPct")), dec(m.get("diameterMm")), dec(m.get("opacity")),
                        bool(m.get("ridge")),
                        // 新契约：NONE/RIGHT/LEFT；旧 body 只有 ridge=1 时服务端按 RIGHT 处理
                        m.get("ridgeSide") == null ? null : m.get("ridgeSide").toString()));
            }
        }
        return Result.success(schemeService.save(templateId, id, name, items));
    }

    @RequirePermission("seal:manage")
    @DeleteMapping("/seal-schemes/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        schemeService.delete(id);
        return Result.success(null);
    }

    /** 按方案盖章：一次把所有章盖完 */
    @RequirePermission("seal:use")
    @PostMapping("/stamp-scheme")
    public Result<Map<String, Object>> stamp(@RequestParam Long fileId,
                                             @RequestParam Long schemeId) throws Exception {
        DocFile saved = schemeService.stampByScheme(fileId, schemeId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("file", saved);
        body.put("fileName", saved.getFileName());
        body.put("sizeBytes", saved.getSizeBytes());
        body.put("id", saved.getId());
        return Result.success(body);
    }

    private java.math.BigDecimal num(Object o) {
        if (o == null) {
            return null;
        }
        return new java.math.BigDecimal(o.toString());
    }

    private java.math.BigDecimal dec(Object o) {
        return num(o);
    }

    /** ridge 兼容 true/false、1/0、"1"/"0" */
    private Boolean bool(Object o) {
        if (o == null) {
            return null;
        }
        String s = o.toString().trim();
        return "true".equalsIgnoreCase(s) || "1".equals(s);
    }
}
