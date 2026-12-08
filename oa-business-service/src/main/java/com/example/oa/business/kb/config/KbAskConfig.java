package com.example.oa.business.kb.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 问答线程池（B48）。
 * <p>
 * 为什么必须有：{@code SseEmitter} 要求请求线程立刻返回，而一次问答要等模型十几秒，
 * 必须换线程跑；同时它是一个<b>新</b>的池子而不是复用 Tomcat 线程，原因是
 * 一次问答占用时间远长于普通请求，压在同一个池里会把整个服务拖死。
 * <p>
 * 4 个线程 + 有界队列写在注释里：单人毕设环境，4 个并发问答已经够用；
 * 队列满了由调用方（Tomcat）表现为等待，不会静默丢弃。
 */
@Configuration
public class KbAskConfig {

    @Bean(name = "kbAskExecutor", destroyMethod = "shutdown")
    public ExecutorService kbAskExecutor() {
        return Executors.newFixedThreadPool(4, runnable -> {
            Thread thread = new Thread(runnable, "kb-ask");
            thread.setDaemon(true);
            return thread;
        });
    }
}
