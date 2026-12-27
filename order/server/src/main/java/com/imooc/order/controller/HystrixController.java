package com.imooc.order.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;

import java.util.Arrays;

/**
 * 服务容错示例 Controller（对应课程 10-2 ~ 10-5 的 HystrixController）。
 *
 * <p>课程使用 {@code @HystrixCommand} 注解；本项目 Spring Cloud 2020.0.6 已移除 Netflix Hystrix，
 * 使用 Spring Cloud CircuitBreaker（Resilience4j 实现）完成降级与断路器保护。</p>
 */
@RestController
public class HystrixController {

    @Autowired
    private CircuitBreakerFactory circuitBreakerFactory;

    /**
     * 断路器模式演示：
     * number 为偶数返回 success；
     * number 为奇数调用 product 服务（product 休眠 2 秒，超过默认 1 秒超时造成失败，用于触发断路器）。
     */
    @GetMapping("/getProductInfoList")
    public String getProductInfoList(@RequestParam("number") Integer number) {
        CircuitBreaker circuitBreaker = circuitBreakerFactory.create("getProductInfoList");
        return circuitBreaker.run(() -> {
            if (number % 2 == 0) {
                return "success";
            }
            RestTemplate restTemplate = new RestTemplate();
            return restTemplate.postForObject("http://127.0.0.1:8080/product/listForOrder",
                    Arrays.asList("157875196366160022"),
                    String.class);
        }, throwable -> defaultFallback());
    }

    /**
     * 指定降级方法（课程 fallbackMethod = "fallback"）。
     */
    private String fallback() {
        return "太拥挤了，请稍后再试~";
    }

    /**
     * 默认降级方法（课程 @DefaultProperties(defaultFallback = "defaultFallback")）。
     */
    private String defaultFallback() {
        return "默认提示：太拥挤了，请稍后再试~~";
    }
}
