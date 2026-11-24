package com.example.oa.ai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * 模型能力服务。
 * <p>
 * 只做一件事：接收调用方传入、且已按调用方权限过滤过的片段，返回结构化结果。
 * 不访问数据库、不持有业务数据、不缓存全量语料——越权在结构上不可能发生。
 */
@SpringBootApplication(scanBasePackages = {"com.example.oa.ai", "com.example.oa.common"})
@EnableDiscoveryClient
public class AiServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(AiServiceApplication.class, args);
    }
}
