package com.imooc.apigateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 网关忽略路径配置（对应课程中的 zuul.ignored-patterns）。
 *
 * <p>Spring Cloud Gateway 没有 Zuul 的 ignored-patterns 配置项，
 * 这里通过自定义属性 + 全局过滤器实现等价能力。</p>
 */
@Component
@ConfigurationProperties(prefix = "gateway")
public class IgnoredPathProperties {

    /**
     * 禁止通过网关访问的路径模式（Ant 风格，如 /myProduct/product/listForOrder）。
     */
    private List<String> ignoredPatterns = new ArrayList<>();

    public List<String> getIgnoredPatterns() {
        return ignoredPatterns;
    }

    public void setIgnoredPatterns(List<String> ignoredPatterns) {
        this.ignoredPatterns = ignoredPatterns;
    }
}
