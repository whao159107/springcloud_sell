package com.imooc.order.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;

import java.util.Arrays;

/**
 * 服务容错示例 Controller（对应课程 10-2 ~ 10-5 的 HystrixController）。
 *
 * <p>课程使用 {@code @HystrixCommand(fallbackMethod = "fallback")} 与
 * {@code @DefaultProperties(defaultFallback = "defaultFallback")}；
 * 本项目 Spring Cloud 2020.0.6 已移除 Netflix Hystrix，
 * 使用 Spring Cloud CircuitBreaker（Resilience4j 实现）完成方法级降级。</p>
 */
@RestController
public class HystrixController {

    @Autowired
    private CircuitBreakerFactory circuitBreakerFactory;

    /**
     * 调用商品服务查询商品列表；调用异常或超时时执行降级。
     */
    @GetMapping("/getProductInfoList")
    public String getProductInfoList() {
        CircuitBreaker circuitBreaker = circuitBreakerFactory.create("getProductInfoList");
        return circuitBreaker.run(() -> {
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
