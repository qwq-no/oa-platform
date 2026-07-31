package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.mapper.AttendanceTimeConfigMapper;
import com.example.oa.business.pojo.entity.AttendanceTimeConfig;
import com.example.oa.business.service.AttendanceTimeConfigService;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.utils.TokenUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Slf4j
@Service
public class AttendanceTimeConfigServiceImpl implements AttendanceTimeConfigService {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AttendanceTimeConfigMapper mapper;

    public AttendanceTimeConfigServiceImpl(AttendanceTimeConfigMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<AttendanceTimeConfig> listAll() {
        return mapper.selectList(
                new QueryWrapper<AttendanceTimeConfig>().ne("status", -1).orderByAsc("sort_order"));
    }

    @Override
    public AttendanceTimeConfig getById(String id) {
        AttendanceTimeConfig config = mapper.selectById(id);
        if (config == null) throw new BusinessException("时间段不存在");
        return config;
    }

    @Override
    @Transactional
    public void create(AttendanceTimeConfig config) {
        config.setId(TokenUtil.newUuid());
        String now = LocalDateTime.now().format(DB_DT);
        config.setCreatedAt(now);
        config.setUpdatedAt(now);
        if (config.getStatus() == null) config.setStatus(1);
        if (config.getSortOrder() == null) config.setSortOrder(1);
        mapper.insert(config);
        log.info("考勤时间段创建: {} ({} - {})", config.getLabel(), config.getStartTime(), config.getEndTime());
    }

    @Override
    @Transactional
    public void update(String id, AttendanceTimeConfig config) {
        AttendanceTimeConfig exist = mapper.selectById(id);
        if (exist == null) throw new BusinessException("时间段不存在");

        if (config.getLabel() != null) exist.setLabel(config.getLabel());
        if (config.getType() != null) exist.setType(config.getType());
        if (config.getStartTime() != null) exist.setStartTime(config.getStartTime());
        if (config.getEndTime() != null) exist.setEndTime(config.getEndTime());
        if (config.getSortOrder() != null) exist.setSortOrder(config.getSortOrder());
        if (config.getStatus() != null) exist.setStatus(config.getStatus());
        exist.setUpdatedAt(LocalDateTime.now().format(DB_DT));
        mapper.updateById(exist);

        log.info("考勤时间段更新: {}", exist.getLabel());
    }

    @Override
    @Transactional
    public void disable(String id) {
        AttendanceTimeConfig exist = mapper.selectById(id);
        if (exist == null) throw new BusinessException("时间段不存在");
        if (exist.getStatus() != null && exist.getStatus() != 1) {
            throw new BusinessException("该时间段不是启用状态");
        }
        exist.setStatus(0);
        exist.setUpdatedAt(LocalDateTime.now().format(DB_DT));
        mapper.updateById(exist);
        log.info("考勤时间段停用: {}", exist.getLabel());
    }

    @Override
    @Transactional
    public void restore(String id) {
        AttendanceTimeConfig exist = mapper.selectById(id);
        if (exist == null) throw new BusinessException("时间段不存在");
        if (exist.getStatus() != null && exist.getStatus() != 0) {
            throw new BusinessException("该时间段不是停用状态");
        }
        exist.setStatus(1);
        exist.setUpdatedAt(LocalDateTime.now().format(DB_DT));
        mapper.updateById(exist);
        log.info("考勤时间段恢复: {}", exist.getLabel());
    }

    @Override
    @Transactional
    public void delete(String id) {
        AttendanceTimeConfig exist = mapper.selectById(id);
        if (exist == null) throw new BusinessException("时间段不存在");
        exist.setStatus(-1);
        exist.setDeletedAt(LocalDateTime.now().format(DB_DT));
        exist.setUpdatedAt(LocalDateTime.now().format(DB_DT));
        mapper.updateById(exist);
        log.info("考勤时间段删除: {}", exist.getLabel());
    }
}
