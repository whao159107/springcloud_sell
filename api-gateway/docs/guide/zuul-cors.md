# Zuul：跨域

> 分支：`zuul_9.9`
> 对应课程：第 9 章 Zuul 综合使用 · 9-9 Zuul：跨域
> 相关文档：[网关跨域配置分析](../doc/CorsConfig分析.md) | [完成权限校验（下）](zuul-auth-check-lower.md)

## 1. 跨域问题与两种解决方式

浏览器同源策略下，前端（不同协议/域名/端口）调用后端接口会触发跨域校验：

- 简单请求直接检查响应头 `Access-Control-Allow-Origin` 等；
- 非简单请求/携带 Cookie 的请求会先发 `OPTIONS` 预检请求（preflight），通过后才发真实请求。

课程演示两种方案：

| 方案 | 做法 | 适用范围 |
|---|---|---|
| ① 被调用类/方法加注解 | 在 `ProductController.list` 上添加 `@CrossOrigin` | 单个服务/接口，改动分散 |
| ② 网关统一跨域（本节采用） | 在 api-gateway 中增加 CORS 过滤器/配置 | 所有经网关的接口统一处理，推荐 |

## 2. 课程中的 Zuul 写法

`@CrossOrigin` 示例（加在 product 的接口上，仅演示）：

```java
@GetMapping("/list")
@CrossOrigin(allowCredentials = "true")
public ResultVO<ProductVO> list() { ... }
```

网关层 `CorsConfig`（Servlet 版 `CorsFilter`）：

```java
@Configuration
public class CorsConfig {
    @Bean
    public CorsFilter corsFilter() {
        final UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        final CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(true);
        config.setAllowedOrigins(Arrays.asList("*"));
        config.setAllowedHeaders(Arrays.asList("*"));
        config.setAllowedMethods(Arrays.asList("*"));
        config.setMaxAge(300L);
        source.registerCorsConfiguration("/**", config);
        return new CorsFilter(source);
    }
}
```

## 3. 本项目适配（Spring Cloud Gateway）

Gateway 基于 WebFlux，使用响应式版本的 `CorsWebFilter`：

```java
@Configuration
public class CorsConfig {

    @Bean
    public CorsWebFilter corsWebFilter() {
        final UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        final CorsConfiguration config = new CorsConfiguration();

        config.setAllowCredentials(true);
        // Spring 5.3 起 allowCredentials=true 时 allowedOrigins 不能为 "*"，用 originPatterns 匹配所有来源
        config.addAllowedOriginPattern("*");
        config.addAllowedHeader("*");
        config.addAllowedMethod("*");
        config.setMaxAge(300L);

        source.registerCorsConfiguration("/**", config);
        return new CorsWebFilter(source);
    }
}
```

**适配要点**：

- 过滤器类型：Servlet `CorsFilter` → WebFlux `CorsWebFilter`（`org.springframework.web.cors.reactive` 包）；
- `setAllowedOrigins(Arrays.asList("*"))` 在 Spring 5.3 + `allowCredentials=true` 时会抛 `IllegalArgumentException`，改为 `addAllowedOriginPattern("*")`；
- 不在 product 服务上叠加 `@CrossOrigin`，避免网关与服务重复返回 `Access-Control-Allow-Origin` 导致浏览器报多值错误；跨域统一由网关处理。

## 4. 验证

```bash
# 模拟浏览器预检请求（携带 Origin 与 Access-Control-Request-Method）
curl -i -X OPTIONS "http://localhost:9000/myProduct/product/list" \
  -H "Origin: http://localhost:8080" \
  -H "Access-Control-Request-Method: GET" \
  -H "Access-Control-Request-Headers: content-type"

# 期望响应头包含：
# Access-Control-Allow-Origin: http://localhost:8080
# Access-Control-Allow-Credentials: true
# Access-Control-Allow-Methods: GET,POST,...
# Access-Control-Max-Age: 300

# 模拟带 Cookie 的跨域请求
curl -i "http://localhost:9000/myProduct/product/list" \
  -H "Origin: http://localhost:8080" \
  -H "Cookie: openid=abc"
```

## 5. 课程 Zuul 与本项目 Gateway 对照

| 能力 | 课程 Zuul（Servlet） | 本项目 Spring Cloud Gateway（WebFlux） |
|---|---|---|
| 网关 CORS 组件 | `org.springframework.web.filter.CorsFilter` | `org.springframework.web.cors.reactive.CorsWebFilter` |
| 配置源 | `UrlBasedCorsConfigurationSource`（servlet 包） | `org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource` |
| 允许任意来源 | `setAllowedOrigins(Arrays.asList("*"))` | `addAllowedOriginPattern("*")`（兼容 Spring 5.3 凭证限制） |
| 其他配置 | allowCredentials=true、headers/methods=*、maxAge=300 | 同左 |

## 6. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `api-gateway/src/main/java/com/imooc/apigateway/config/CorsConfig.java` | 网关全局跨域配置（CorsWebFilter） |
