# 函数分析文档规范

> 当用户要求「分析某个函数并写文档」时，按此规范生成。

## 触发条件
- 用户要求分析函数、方法、流程的代码逻辑
- 用户要求生成函数/模块的文档
- 用户要求补充或更新分析文档

## 技术栈规则：Java Spring Web 项目按分层分析

满足「Java + Spring Web（Spring MVC / Spring Boot Web，含 `@Controller` / `@RestController`）」时，**必须按分层调用链分析**，不得只孤立罗列函数：

1. **入口层**：从 HTTP 入口开始，写清 Controller 类路径、方法路径、请求参数、返回类型。
2. **分层顺序**（按项目实际存在的层展开，缺失的层跳过并说明，不得跳层）：
   - `Controller` → `Service` 接口 → `ServiceImpl`（`@Service`）
   - → `Repository` / `Mapper` / `DAO`
   - → `Entity` / `DO`（JPA 实体或表映射）
   - 辅助层：`VO` / `DTO` / `Enum` / 配置（`application.yml`）
3. **调用链主线**：从 Controller 入口方法逐层向下追踪，说明每层调用了哪个方法、传入什么、返回什么；Controller 不得越过 Service 直接分析 Repository。
4. **接口与实现分离**：Service 接口与实现类分别列出，说明接口职责、实现类如何调用下一层。
5. **第 3 节排列顺序**：主要函数按「Controller → Service 接口 → ServiceImpl → Repository/Mapper/DAO → Entity」的顺序展开；每层至少覆盖本次调用链涉及的关键函数。
6. **分层调用图**：至少包含一张分层架构/调用图，展示 `Controller → Service 接口 → ServiceImpl → Repository/Mapper → Entity → DB`；子函数图沿用主流程图规范。
7. **数据访问说明**：Spring Data JPA 需说明方法名派生查询对应的 SQL 条件；MyBatis 需说明 Mapper 方法对应的 SQL/XML 映射。
8. **对象转换说明**：Entity 与 VO/DTO 的转换（字段映射、`BeanUtils.copyProperties`、手写转换等）必须单独说明，不得省略。

## 文档结构（6 节固定模板）

参考样例：项目内已有的 `*分析.md` 文档（如有）

```markdown
# <函数名> 函数分析

> 所属类：<全限定类名>
> 功能：<一句话说明>

---

## 1. 概述
- 函数定位：在调用链中的位置（如 <入口函数>() → <上层函数>() → 本函数）
- 核心区别：与类似方案的对比表
- 调用链：一行说明
- 命令示例：给一个可直接运行的命令
- 限制条件：列表

## 2. 主流程图
- 使用 SVG 引用（见下文「图表生成规范」）
- 每张图一个三级标题

## 3. 主要函数分析
- 每个函数一个三级标题
- 格式：`### 3.X <函数名>（<行号范围>）`
- 内容：
  - 代码片段（关键逻辑，可省略细节）
  - **要点**：每条加粗关键词 + 冒号 + 说明
  - 流程图（可选）：逻辑复杂时加 `#### 流程图`，引用 `<目标函数>_<函数名>.svg`
- 辅助函数可汇总成表格

## 4. 设计要点总结
- 表格形式：要点 | 说明

## 5. 已知问题 / 风险
- 列表形式，每条说明问题 + 原因

## 6. 建议改进方向
- 列表形式，每条给具体可执行的建议
```

## 主要函数清单（写第 3 节前必做）

> 目的：保证第 3 节列出的主要函数完整，不漏列。

1. 用 `codegraph_callees` / `codegraph_callers` 拉取目标函数的**完整调用集合**（不要靠肉眼翻代码）。
2. 列一张清单表，逐项判定「展开 / 汇总」：

| 函数名 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| <函数A> | 是 | 展开分析 | 含分支与错误处理 |
| <函数B> | 否 | 汇总表格 | getter，一行返回 |

3. 对照 callee 全集逐项打勾，确认无遗漏后再动笔写第 3 节。

**展开 / 汇总判定标准**：
- 展开：含分支、循环、IO、状态变更、错误处理 → 单独三级标题分析。
- 汇总：getter/setter、一行返回、纯转发 → 并入辅助函数表格。

## 图表生成规范

**必须使用 Graphviz dot 格式，禁止使用 mermaid。**

### 生成流程

1. 创建 `.dot` 文件（可参考项目内已有的 `*.dot` 文件风格）
2. 用 `dot` 命令转换为 `.png` 和 `.svg`
3. 在 markdown 中用 `![描述](pic/xxx.svg)` 引用

**目录组织**：`.dot` 源文件与生成的 `.png` / `.svg` 统一放在 `<文档目录>/pic/` 下，避免与 md 文件混在根目录；md 中引用图片用相对路径 `pic/xxx.svg`。

### 配图触发条件（第 3 节子函数图）

子函数单独配图需满足以下任一条件，否则文字 + 代码片段即可：
- 含 ≥2 个判断分支
- 含 ≥1 个循环
- 含错误/异常处理分支

子函数图命名：`<目标函数>_<函数名>.dot`，与主图 `<目标函数>.dot` 区分。

### dot 文件风格约定

```dot
digraph <函数名> {
    rankdir=TB;
    bgcolor="white";
    graph [fontname="Microsoft YaHei", nodesep=0.45, ranksep=0.55];
    node [fontname="Microsoft YaHei", fontsize=11];
    edge [fontname="Microsoft YaHei", fontsize=9, color="#555555"];

    // 颜色约定
    // 开始/结束：ellipse + fillcolor="#e8f0fe"
    // 普通步骤：box + fillcolor="#e2e3e5"
    // 判断条件：diamond + fillcolor="#fff3cd"
    // 操作动作：box + fillcolor="#d1ecf1"
    // 成功路径：box + fillcolor="#d4edda"
    // 错误/异常：box + fillcolor="#f8d7da"
    // 错误边：style=dotted, color="#999999"
}
```

> 图表含中文时，`fontname` 需换成目标系统可用的中文字体（如 Windows 用 `Microsoft YaHei`，macOS 用 `PingFang SC`，Linux 用 `Noto Sans CJK`）。

### 转换命令

**先定位 dot 可执行文件**（按优先级检测）：

```bash
# 1. 如果在 PATH 中
which dot 2>/dev/null && DOT="dot"
# 2. Windows git-bash / MSYS 风格
[ -x "/d/Program Files/Graphviz/bin/dot" ] && DOT="/d/Program Files/Graphviz/bin/dot"
# 3. Windows cmd 风格（需配合 cmd.exe /c）
# 4. macOS Homebrew
[ -x "/opt/homebrew/bin/dot" ] && DOT="/opt/homebrew/bin/dot"
[ -x "/usr/local/bin/dot" ] && DOT="/usr/local/bin/dot"
```

**转换**（图片输出到 `pic/` 目录）：

```bash
mkdir -p <文档目录>/pic
cd <文档目录>/pic
"$DOT" -Tpng <name>.dot -o <name>.png
"$DOT" -Tsvg <name>.dot -o <name>.svg
```

**批量转换当前目录所有 dot 文件**（在 `pic/` 目录下执行）：

```bash
for f in *.dot; do "$DOT" -Tpng "$f" -o "${f%.dot}.png" && "$DOT" -Tsvg "$f" -o "${f%.dot}.svg"; done
```

**说明**：
- `<文档目录>` 用绝对路径或工作目录变量替换
- `pic/` 目录不存在时先 `mkdir -p`
- 如果 dot 不在 PATH 中，先询问用户 Graphviz 安装位置，不要假设路径
- 不同 OS 的 dot 路径不同，每次使用前检测一次

## 代码分析深度

- **必须读到的内容**：函数本体 + 直接调用/被调用的关键函数 + 相关常量定义
- **工具优先级**：codegraph_explore（一次拿完整调用链） > Read（读具体行） > Grep（定位符号）；无 codegraph 时改用 Read + Grep
- **行号标注**：每个函数分析必须标注行号范围
- **代码片段**：保留关键逻辑，省略无关细节；不可见字符（如 BOM）用转义形式标注

## 关键发现必写

以下类型的问题必须写入「已知问题 / 风险」或「设计要点」：
- 静默忽略用户参数或配置
- 硬编码魔数或环境相关常量
- 代码重复（多条路径重复相同逻辑）
- 防御性逻辑（为规避数据损坏或异常而加的条件）
- 边界条件处理（EOF、BOM、CRLF 归一、空输入等）

## 与用户交互

- 写文档前确认参考样例（项目内已有的分析文档路径）
- 生成 dot 文件后立即转换，不等待用户确认
- 完成后汇报：文档路径 + 生成图表清单 + 关键发现摘要
