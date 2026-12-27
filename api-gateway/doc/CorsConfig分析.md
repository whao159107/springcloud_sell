# 网关跨域配置分析

> 所属类：`com.imooc.apigateway.config.CorsConfig`
> 功能：在网关统一配置 CORS（跨域资源共享），通过 `CorsWebFilter` 处理预检请求与跨域响应头
> 对应视频：第 9 章 Zuul 综合使用 · 9-9 Zuul：跨域
> 相关文档：[Zuul：跨域](../docs/guide/zuul-cors.md)

---

## 1. 概述

- 函数定位：`CorsConfig` 提供 `CorsWebFilter` Bean，作为 WebFilter 在网关路由之前处理所有路径 `/**` 的 CORS 请求：

```text
浏览器跨域请求
  ├─ 预检：OPTIONS /myProduct/product/list
  │     Headers: Origin、Access-Control-Request-Method、Access-Control-Request-Headers
  │     → CorsWebFilter 匹配 /** 配置 → 返回 200 + Access-Control-Allow-* 响应头（不转发下游）
  └─ 实际请求：GET /myProduct/product/list（带 Origin / Cookie）
        → CorsWebFilter 校验来源并添加 Access-Control-Allow-Origin 等响应头
        → 后续 GlobalFilter（Auth等）→ 路由转发 → product
```

- 核心区别（两种跨域方案）：

| 维度 | `@CrossOrigin`（Controller 注解） | 网关 `CorsConfig`（本节） |
|---|---|---|
| 作用范围 | 单个类/方法 | 所有经过网关的接口（`/**`） |
| 维护成本 | 每个服务/接口都要加 | 网关统一配置一处生效 |
| 预检处理 | 由各服务处理 | 网关 `CorsWebFilter` 在路由前统一处理 |
| 适用场景 | 直连服务/少量接口 | 微服务统一入口（推荐） |

- 命令示例：

```bash
curl -i -X OPTIONS "http://localhost:9000/myProduct/product/list" \
  -H "Origin: http://localhost:8080" \
  -H "Access-Control-Request-Method: GET"
```

- 限制条件：`allowCredentials=true` 时 `Access-Control-Allow-Origin` 不能为 `*`，需使用 `originPatterns` 或明确来源；生产应按域名白名单配置，避免任意来源携带 Cookie。

## 2. 主流程图

### 2.1 CORS 预检与实际请求流程

![CORS 预检与实际请求流程](pic/CorsConfig_preflight.svg)

## 3. 主要函数/类分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `CorsConfig.corsWebFilter()` | 是 | 展开分析 | 创建 CORS 配置源、配置规则并返回 CorsWebFilter |
| `CorsConfiguration` 配置项 | 是 | 展开分析 | 跨域策略核心参数（凭证、来源、头、方法、缓存） |
| 框架 `CorsWebFilter` / `UrlBasedCorsConfigurationSource` | 是 | 框架说明 | 处理预检与响应头的核心类 |

### 3.1 CorsConfig.corsWebFilter（20-33 行）

```java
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
```

**要点**：

- **配置源**：`UrlBasedCorsConfigurationSource` 按路径注册配置，`registerCorsConfiguration("/**", config)` 对所有路径生效；
- **允许凭证**：`setAllowCredentials(true)` 允许浏览器跨域携带 Cookie（本项目登录态依赖 Cookie）；
- **允许来源**：使用 `addAllowedOriginPattern("*")` 而非课程 `setAllowedOrigins(Arrays.asList("*"))`，因为 Spring 5.3 起凭证为 true 时 `allowedOrigins` 含 `*` 会在处理请求时抛 `IllegalArgumentException`；
- **允许头/方法**：`addAllowedHeader("*")`、`addAllowedMethod("*")` 放开所有请求头与 HTTP 方法（GET/POST/OPTIONS 等）；
- **预检缓存**：`setMaxAge(300L)` 预检结果缓存 300 秒，减少 OPTIONS 请求；
- **返回过滤器**：`CorsWebFilter` 是 WebFlux 的 CORS 过滤器，在进入 Gateway 路由处理器前拦截并处理预检；对简单/实际请求附加 `Access-Control-Allow-Origin` 等响应头。

### 3.2 框架处理说明

| 类 | 作用 |
|---|---|
| `org.springframework.web.cors.reactive.CorsWebFilter` | WebFlux 过滤器：识别 CORS 请求（含 OPTIONS 预检），写入响应头或拒绝非法来源 |
| `UrlBasedCorsConfigurationSource`（reactive 包） | 根据请求路径匹配 `CorsConfiguration` |
| `CorsConfiguration` | 保存 allowCredentials、allowedOriginPatterns、allowedHeaders、allowedMethods、maxAge 等策略 |
| `@CrossOrigin`（课程对比方案） | Spring MVC 注解，等价于在单个 Controller/方法上配置 CORS 规则 |

### 3.3 与 @CrossOrigin 的关系

视频先演示在 product 的 `list` 方法上加 `@CrossOrigin`，再改为网关统一配置。本项目最终保留网关 `CorsConfig`，未在 product 上添加 `@CrossOrigin`，避免经网关访问时下游服务与网关各自添加 `Access-Control-Allow-Origin` 导致响应头重复。

**对象转换**：无对象转换，仅读取请求头/方法并生成 CORS 响应头。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 网关统一处理 CORS | 在入口层统一配置，所有服务受益，避免分散注解 |
| 预检由网关响应 | OPTIONS 请求在网关 CorsWebFilter 阶段完成，不转发到后端 |
| 凭证与通配符冲突 | Spring 5.3 下 allowCredentials=true 需用 originPatterns 或具体域名 |
| 缓存预检 | maxAge=300s 降低预检频率 |
| 与其他过滤器关系 | CorsWebFilter 属于 WebFilter，先于 Gateway 的 GlobalFilter 与路由执行 |

## 5. 已知问题 / 风险

- **允许任意来源且允许凭证**：`originPatterns("*")` + `allowCredentials(true)` 等于允许任意站点携带 Cookie 访问，存在 CSRF/数据泄露风险；生产必须配置来源白名单。
- **允许所有头与方法**：范围过宽（包括 PUT/DELETE），应按接口需要收敛。
- **与 Cookie SameSite 的关系**：跨域携带 Cookie 还需考虑浏览器 SameSite=None + Secure 策略，本地 HTTP 场景可能受浏览器限制。
- **重复响应头风险**：若下游服务同时配置 `@CrossOrigin`，经网关返回可能出现重复的 CORS 头，需统一由网关处理。
- **与鉴权过滤器交互**：预检 OPTIONS 请求不携带 Cookie，若 AuthFilter 对 OPTIONS 也拦截会返回 401 导致跨域失败；CorsWebFilter 需先于 GlobalFilter 处理预检或需放行 OPTIONS。
- **maxAge 较长**：300 秒内浏览器缓存预检结果，配置变更不会立即生效。

## 6. 建议改进方向

1. 将允许来源改为配置项/白名单（如 `https://www.a.com`），并按环境区分。
2. 仅允许必要的方法与请求头，减少攻击面。
3. 评估使用 Spring Cloud Gateway 原生 `globalcors` 配置（YAML）替代 Java 配置，便于集中管理。
4. 与登录/鉴权配合时，确保预检请求不被鉴权过滤器拦截（或在鉴权过滤器中放行 OPTIONS）。
5. 增加跨域配置的集成测试，验证预检与实际请求的响应头。
