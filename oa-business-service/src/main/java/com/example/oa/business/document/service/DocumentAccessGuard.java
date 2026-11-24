package com.example.oa.business.document.service;

import com.example.oa.business.context.UserContext;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.common.exception.PermissionDeniedException;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 数据级可见性校验。
 * <p>
 * 页面权限只管"能不能进这个功能"，挡不住改一个 fileId 去下载别人的文件。
 * 规则：本人上传的可访问；系统生成的可访问；拥有印章管理权限的（行政/管理员）可访问全部。
 */
@Component
public class DocumentAccessGuard {

    private static final List<String> PRIVILEGED = List.of("seal:manage", "sign:use");

    public void check(DocFile file) {
        List<String> permissions = UserContext.getPermissions();
        if (permissions != null && permissions.stream().anyMatch(PRIVILEGED::contains)) {
            return;
        }
        String userId = UserContext.getUserId();
        String uploader = file.getUploaderId();
        if (uploader == null || "system".equals(uploader) || uploader.equals(userId)) {
            return;
        }
        throw new PermissionDeniedException();
    }
}
