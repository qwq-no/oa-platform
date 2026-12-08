package com.example.oa.ai.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 流式问答的转发线程池（B48）。
 * <p>
 * 为什么单独一个池：{@code SseEmitter} 的写法要求请求线程立刻返回，真正的上游读取必须另起线程；
 * 池子放到 8 个是因为一次问答会占住一个线程十几秒（等模型吐字），
 * 而 ai-service 只做转发、不做计算，池子不用大。
 * <p>
 * 用 {@code ExecutorService} 而不是 {@code @Async}：本模块没有开 {@code @EnableAsync}，
 * 为了两个端点加一套异步代理不值得。
 */
@Configuration
public class KbStreamConfig {

    @Bean(name = "kbStreamExecutor", destroyMethod = "shutdown")
    public ExecutorService kbStreamExecutor() {
        return Executors.newFixedThreadPool(8, runnable -> {
            Thread thread = new Thread(runnable, "kb-stream");
            thread.setDaemon(true);
            return thread;
        });
    }
}
