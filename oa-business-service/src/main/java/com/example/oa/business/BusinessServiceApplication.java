package com.example.oa.business;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = {"com.example.oa.business", "com.example.oa.common"})
@EnableDiscoveryClient
@EnableFeignClients(basePackages = "com.example.oa.business.feign")
@EnableScheduling
@MapperScan({"com.example.oa.business.mapper",
        "com.example.oa.business.document.mapper",
        "com.example.oa.business.kb.mapper",
        "com.example.oa.business.semantic.mapper"})
public class BusinessServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(BusinessServiceApplication.class, args);
    }
}
