# PaperReader

Spring Boot 3.5、Java 17、MySQL 8、Flyway 与原生浏览器前端。按身份、文献库、阅读、学术资料和 Agent 分模块，单进程运行。业务设计见 [逻辑设计](docs/logical-design.md) 与 [完整 ER 图源文件](docs/schema.mmd)。评审基线见 [验收与源码审查](docs/verification.md)。

## 本机快速试用

需要 JDK 17、Maven、MySQL 8 的 mysqld、mysql、mysqladmin，以及 Bash、Python 3、OpenSSL 和 curl。在仓库根目录运行以下命令。

```bash
bash tests/accept.sh --serve
```

打开 [本机阅读室](http://127.0.0.1:19230/)，点「注册」，填写用户名和至少 8 个字符的密码，再点「注册并登录」。登录页保留可拖动、可用方向键控制的轮播。

### 文献库与阅读器

- 登录后默认打开「最近阅读」，仅显示打开过的文献。左侧「文件夹」按层级缩进，点击箭头展开或收起，点击名称进入目录。点「文件夹」标题旁的「＋」新建顶层文件夹，点某个文件夹旁的「＋」新建子文件夹。悬停或键盘聚焦文件夹条目时，可重命名、换上级或删除。文献可批量放入文件夹，也可拖入左侧文件夹。
- 在论文行末的「…」菜单选择「添加标签」或「整理到文件夹」。新建标签会自动关联当前文献。「筛选」只显示标签，支持任一或全部命中。每次调整筛选都会向服务器查询，并保留当前目录和搜索词。
- 点击搜索图标或按 `/` 在当前视图搜索，按 Esc 清空并收起搜索框。工具栏直接提供「发现文献」、排序和「显示」，后者切换条目或卡片。可通过「设置 → 管理文献」查看全部已添加文献，包括未读条目。
- 「导入文献」支持 arXiv 编号、链接、本地 PDF 和允许站点的 PDF 直链。试用脚本额外允许 www.w3.org 的 PDF 直链。上传文件只归上传者，可与添加的论文放在同一文件夹。打开「发现文献」中的论文会添加到个人库，单纯检索不会让它进入全库分析的授权范围。
- arXiv 导入先确定版本，再并行下载原生 HTML 和 PDF。首份校验并入库后即可阅读。第二份到达时只更新格式按钮，不切换正文。缺一种格式时可在阅读器重试，已有文件不会被覆盖。下载中可以离开页面，任务由当前 Spring 进程执行。重启后可用重试补缺。普通直链和上传只处理 PDF。
- HTML 和 PDF 分别记录阅读进度。PDF.js 随应用提供，按可视范围渲染原版页面，支持跳页、缩放和适宽。文字层与后端页内文本可可靠对应时支持选区标注、翻译和问答。扫描件或定位不可靠时可看原页或框选图表。浏览器原生查看器可另行打开，原生查看器内不记录选区或进度。
- 阅读器左侧提供 HTML 标题与 PDF 书签目录。右侧阅读工具初始收起。点击右侧标注、翻译或笔记图标展开。HTML 公式通过随应用提供的 KaTeX 排版，划选时整条公式作为一个单元，保存位置沿用原文字符偏移。
- 点击 HTML 正文中的引用或 PDF 自带的文内链接可跳到对应位置，点左下角「返回引用处」逐次返回。参考文献中带有网页链接的条目可以在新标签页打开。HTML 替换原文后，译文下方的「原文引用」仍可点击。
- 「全文翻译」按 HTML 段落或 PDF 页面依次处理。顶部或翻译侧栏可暂停，当前段或页处理完后停止。继续时跳过同一版本、格式和语言下已完成的部分。完成后点「查看译文」。段落和选区翻译先预览结果。PDF 译文可以在侧栏和浮窗间切换，也可在浮窗中放大查看。
- HTML 已完成的译文可随时切换为「原文下方」「替换原文」或「仅侧栏」。字号旁的控件和翻译侧栏的「整篇显示」控制全篇，段落下方可单独调整。点「只看原文」再点「恢复译文」会恢复先前各段的显示位置，无需重新翻译。当前浏览器按账号、论文版本和目标语言记住显示设置。结构化表格、算法和公式保留原排版，选「替换原文」时译文放在下方。
- 选区问答限 HTML 同一段或 PDF 同一页。气泡数字表示该段或该页关联的会话数。单条直接打开，多条可从列表选择。查看提问会短暂高亮原文，手动标注独立保留。
- 选区问答、分析和推荐会预填问题和相应范围，提示词可编辑。授权材料默认折叠。全局问答不自动读取当前论文，全库分析需要主动授权。切换到公开检索时需要单独输入检索词。普通用户可管理自己的提问，包括取消、重试和撤销授权。只有管理员能查看自己会话的任务、运行记录和文件。
- 文献库右下角提供「研究助手」悬浮按钮。阅读器内的助手入口在右侧工具栏底部，手机上位于底栏右端，再次点击即可收起。桌面端拖动助手左边缘或聚焦分隔线后按左右方向键调整宽度，浏览器记住上次设置，双击分隔线恢复默认。历史默认查看本篇并可搜索、重命名、置顶或归档。Enter 发送，Shift+Enter 换行。收起或切换会话时正在生成的任务会继续运行。既有会话链接仍可打开。回答支持 Markdown 和数学公式。
- 问答使用 SSE 展示处理阶段、耗时和逐步生成的正文。模型提供的公开摘要可在生成时显示，回答首行的公开方法概述会折叠为「分析思路」。内部推理不传给浏览器。模型忽略流式参数时等待同一次请求的完整 JSON。流式请求的 MODEL_TIMEOUT 按相邻有效事件的最长等待秒数计算。
- 从个人库移除的文献进入「最近删除」，可在 30 天内恢复原条目以及标注、笔记、翻译和进度。清空或到期后停止恢复，数据库保留软删除记录。
- 「开发日志」列表仅显示摘要，点击进入详情页。详情链接支持刷新和直接打开，发布日志需要管理员权限。

脚本每次新建独立的临时 MySQL 与存储目录，仅在本机启动确定性模拟模型，回答会带 mock 前缀。服务启动时会打印测试目录。Ctrl+C 结束，目录留作排查，不自动复用。端口冲突可在命令前加 `LOCAL_PORT=其他端口`。实验版的 papers 和 .env 不会被读取。

## 持久运行

使用单独创建的空 MySQL 8 数据库与专用账号。Flyway 需要该库的 DDL 及 DML 权限。不要指向已有业务库。把 [.env.sample](.env.sample) 复制到仓库外并按实际情况填写，数据库密码、服务凭据以及路径按 shell 字符串规则加引号。存储目录应是应用独占的私有目录，不能在静态站点内。使用 `openssl rand -base64 32` 生成一次 KEY_ENCRYPTION 并安全保管。更换或丢失后无法使用旧 BYOK 密文。

```bash
set -a
source "$HOME/.config/paperreader/local.env"
set +a
mvn clean verify
java -jar target/paper-reader-*.jar
```

示例使用 [127.0.0.1:19230](http://127.0.0.1:19230/)。默认会话超时 8 小时。系统 Qwen 的根地址与每个个人模型地址都必须在 MODEL_ENDPOINTS 中精确列出，不跟随重定向。只允许可信服务，公网用 HTTPS，HTTP 仅用于显式批准的内部服务或本机。使用兼容 chat/completions 的服务，系统路径可单独设置。只有 VISION_MODELS 列出的模型能处理显式框选。设置真实模型后，翻译、问题、图像或任务执行会把所选内容发送至相应服务，可能产生费用。未配置模型仍可管理和阅读文献。

新账号只有 USER 权限。首次管理员由数据库管理者在专用库核验账号后授予。下列语句中的用户名需替换为实际值。

```sql
INSERT INTO user_role (uid, role_name)
SELECT id, 'ADMIN' FROM account WHERE username = '已核验的用户名';
```

后续可在管理员设置中调整其他账号的角色。用搜索或「发现文献」找到目标论文，在行末菜单选择「管理资源」。替换用于同一 arXiv 版本的 PDF 修复。新版本和发生内容变化的普通 URL 请重新导入。物理删除需先预览并再次确认。

## 测试

```bash
mvn clean verify
uv venv .venv
uv pip install --python .venv/bin/python playwright requests reportlab
PYTHON=.venv/bin/python bash tests/accept.sh
```

完整脚本默认使用本机 Google Chrome，也可设置环境变量 `PAPERREADER_BROWSER=msedge` 使用本机 Edge。脚本依赖 arXiv 和 W3C 文件可用。它在临时库中创建测试账号和审计记录，并测试真实删除。不要把 tests/integration.py 单独指向用户数据库。脚本不调用外部推理服务。

## 后端分层与源码走读

后端在 [sspu.jyl.paperreader](src/main/java/sspu/jyl/paperreader/) 中采用 Controller → Service → DAO 三层结构。切换旧分支后请先执行 `mvn clean verify` 清掉已移动的类，避免 Spring 同时扫描到新旧路由。

| 层 | 主要职责 |
| --- | --- |
| [controller](src/main/java/sspu/jyl/paperreader/controller/) | 接收 HTTP 请求、从会话提取身份、处理上传和 SSE，统一映射业务错误。SessionGate 在进入接口前检查权限。 |
| [service](src/main/java/sspu/jyl/paperreader/service/) | 按 identity、library、reading、agent、academic 和 storage 组织业务流程。服务决定资源归属、任务权限、事务范围和重试策略。 |
| [dao](src/main/java/sspu/jyl/paperreader/dao/) | 按用途提供具名查询和写操作，封装 SQL、参数绑定与行锁。Sql 限于包内使用。 |
| [domain](src/main/java/sspu/jyl/paperreader/domain/) | 保留原文定位、来源版本、文件夹环检测、任务状态和授权规则。业务错误独立于 HTTP 状态码。 |
| [infra](src/main/java/sspu/jyl/paperreader/infra/) | 负责文件系统、外部 HTTP 和模型协议适配。 |

### 选区问答

1. `static/reader.js` 捕捉选区，`static/conversation.js` 提交 `POST /api/ask`。PDF 文字层与页内原文的映射在 `static/pdf.js`。
2. [ConversationController](src/main/java/sspu/jyl/paperreader/controller/ConversationController.java) 把当前用户和请求交给 [ConversationService](src/main/java/sspu/jyl/paperreader/service/agent/ConversationService.java)。服务校验选区和会话归属，在一个事务中通过 ConversationDao、ExecutionDao 建立消息、引用、授权、任务和首次尝试，提交后才启动后台工作。
3. [ExecutionService](src/main/java/sspu/jyl/paperreader/service/agent/ExecutionService.java) 调用 AccessService 复核授权、当前版本和可复用历史，通过 DocumentService 获取原文。模型请求经 AgentRuntime 和 ChatAdapter 在数据库事务外执行。
4. ReplyStreamController 管理浏览器连接。ReplyStreamService 仅在当前任务与历史授权仍有效时发布预览。完整回答返回后，ExecutionService 在事务内再次复核权限，通过 [ExecutionDao](src/main/java/sspu/jyl/paperreader/dao/ExecutionDao.java) 保存消息、引用和运行索引。

### 导入与清理

ImportService 管理个人条目，ImportTransfers 调度双格式下载，EditionService 与 EditionDao 提交共享版本及资源。首份资源落库后即可打开。后续到达的格式由前端 watchFormats 更新。StorageService 在写文件前注册事务回滚清理，失败时通过 CleanupDao 独立记录重试。

### 回归边界

`HttpContractTest` 对照 [HTTP 接口清单](src/test/resources/http-contract.txt) 检查方法、路径、参数、请求体第一层字段和显式响应类型。清单来自合并后的 `master` 提交 `76e32fc`。有意调整 API 时同步审查调用方和清单。LayeringTest 检查各层源码依赖与 SQL 所在位置。运行时的身份、权限、事务和前端行为由上述 MySQL 与 Chrome 验收补充。
