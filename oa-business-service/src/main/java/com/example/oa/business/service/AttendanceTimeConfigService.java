package com.example.oa.business.service;

import com.example.oa.business.pojo.entity.AttendanceTimeConfig;

import java.util.List;

public interface AttendanceTimeConfigService {
    List<AttendanceTimeConfig> listAll();
    AttendanceTimeConfig getById(String id);
    void create(AttendanceTimeConfig config);
    void update(String id, AttendanceTimeConfig config);
    void disable(String id);
    void restore(String id);
    void delete(String id);
}
