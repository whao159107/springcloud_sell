# product 模块文档

本目录存放 `product` 商品服务的分层分析与函数分析文档，面向「从接口入口追踪到数据库」的阅读场景。使用指南类文档位于 [`../docs/guide/`](../docs/guide/)。

## 文档索引

| 文档 | 内容 |
|---|---|
| [商品服务分层调用分析](商品服务分层分析.md) | 按 `controller → service 接口 → service.impl → repository → JPA 实体` 梳理完整调用链、数据流与分层职责 |
| [ProductController.list 函数分析](ProductController_list分析.md) | `GET /product/list` 的逐函数深入分析、流程图、已知问题与改进建议 |
| [ServerController.msg 函数分析](ServerController_msg分析.md) | `GET /msg` 探测接口的流程、跨服务调用说明与端口风险 |
| [ProductController.listForOrder 函数分析](ProductController_listForOrder分析.md) | `GET /product/listForOrder` 按 ID 批量查询商品（供订单服务调用）的分层分析 |
| [ProductController.decreaseStock 函数分析](ProductController_decreaseStock分析.md) | `POST /product/decreaseStock` 扣减库存的分层分析、事务与并发风险说明 |
| [商品服务层说明](../docs/guide/product-service-layer.md) | `ProductService`、`ProductStatusEnum` 与测试的使用说明 |
| [类目服务层说明](../docs/guide/category-service.md) | `CategoryService` 的实现说明 |
| [商品列表接口说明](../docs/guide/product-controller-list.md) | `/product/list` 的实现过程与 `data: []` 排查记录 |
| [VO 说明](../docs/guide/product-vo.md) | `ResultVO`、`ProductVO`、`ProductInfoVO` 的字段与序列化规则 |

## 推荐阅读顺序

1. 先读本页，了解模块分层与运行前提。
2. 再读[商品服务分层调用分析](商品服务分层分析.md)，建立整体调用链。
3. 需要定位具体代码时，读 [ProductController.list 函数分析](ProductController_list分析.md)。
4. 需要按功能查阅实现步骤时，转到 `../docs/guide/` 下对应文档。

## 目录结构

```text
product/doc
├── README.md                       # 本页：文档索引与阅读说明
├── 商品服务分层分析.md              # 分层调用链总览
├── ProductController_list分析.md    # 入口函数深入分析
├── ServerController_msg分析.md      # /msg 探测接口分析
├── ProductController_listForOrder分析.md # 订单服务批量查商品接口分析
├── ProductController_decreaseStock分析.md # 扣库存接口分析
└── pic
    ├── ProductController_list.dot   # 主流程图源文件
    ├── ProductController_list.png
    ├── ProductController_list.svg
    ├── ProductService_layered.dot   # 分层架构图源文件
    ├── ProductService_layered.png
    ├── ProductService_layered.svg
    ├── ServerController_msg.dot      # /msg 流程图源文件
    ├── ServerController_msg.png
    ├── ServerController_msg.svg
    ├── ProductController_listForOrder.dot      # listForOrder 流程图源文件
    ├── ProductController_listForOrder.png
    ├── ProductController_listForOrder.svg
    ├── ProductController_listForOrder_layered.dot
    ├── ProductController_listForOrder_layered.png
    ├── ProductController_listForOrder_layered.svg
    ├── ProductController_decreaseStock.dot
    ├── ProductController_decreaseStock.png
    ├── ProductController_decreaseStock.svg
    ├── ProductController_decreaseStock_layered.dot
    ├── ProductController_decreaseStock_layered.png
    └── ProductController_decreaseStock_layered.svg
```

## 分层结构

```text
HTTP GET /product/list
  → ProductController
    → ProductService（接口）
      → ProductServiceImpl
        → ProductInfoRepository
          → ProductInfo（JPA 实体）
            → MySQL product_info

    → CategoryService（接口）
      → CategoryServiceImpl
        → ProductCategoryRepository
          → ProductCategory（JPA 实体）
            → MySQL product_category
```

- Controller 负责参数接收、流程编排和 VO 组装。
- Service 接口定义业务能力，实现类负责调用 Repository。
- Repository 继承 `JpaRepository`，通过方法名派生查询访问数据库。
- 实体类使用 JPA 注解映射表与字段，默认表名为驼峰转下划线。
- VO 负责对外输出，避免直接暴露实体内部字段。

## 本地运行前提

- JDK 8、Maven 3.x。
- 已启动 `eurkea` 模块，默认地址 `http://localhost:8761/eureka/`。
- 本地 MySQL 已创建 `SpringCloud_Sell` 数据库。
- `product_info`、`product_category` 表已建好并有测试数据。
- 两张表的 `category_type` 能对应，否则 `/product/list` 会返回空数组。
- `product` 默认监听 `8081` 端口。

## 图表维护

文档中的图使用 Graphviz dot 生成，源文件与输出统一放在 `pic/` 目录。修改 `.dot` 后执行：

```powershell
& "D:\Program Files\Graphviz\bin\dot.exe" -Tpng pic\ProductService_layered.dot -o pic\ProductService_layered.png
& "D:\Program Files\Graphviz\bin\dot.exe" -Tsvg pic\ProductService_layered.dot -o pic\ProductService_layered.svg
```

如果本机 Graphviz 安装路径不同，替换命令中的 `dot.exe` 路径即可。Markdown 中统一引用 `.svg`，便于缩放查看。
