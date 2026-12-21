# PaperReader

Spring Boot 3.5、Java 17、MySQL 8、Flyway 与原生浏览器前端。按身份、文献库、阅读、学术资料和 Agent 分模块，单进程运行。业务设计见 [逻辑设计](docs/logical-design.md) 与 [完整 ER 图源文件](docs/schema.mmd)。评审基线见 [验收与源码审查](docs/verification.md)。

## 本机快速试用

需要 JDK 17、Maven、MySQL 8 的 mysqld、mysql、mysqladmin，以及 Bash、Python 3、OpenSSL 和 curl。在仓库根目录运行以下命令。

```bash
bash tests/accept.sh --serve
```

打开 [本机阅读室](http://127.0.0.1:19230/)，点「注册」，填写用户名和至少 8 个字符的密码，再点「注册并登录」。登录页保留可拖动、可用方向键控制的轮播。

### 文献库与阅读器

- 登录后默认打开「最近阅读」，仅显示打开过的文献。左侧「文件夹」按层级缩进，点击箭头展开或收起，点击名称进入目录。点标题旁的「＋」新建文件夹，默认建在当前目录下，也可改选根目录或其他上级。右上角「更多选项 → 管理文件夹」可调整目录。
- 在论文行末的「…」菜单选择「添加标签」或「整理到文件夹」。新建标签会自动关联当前文献。「筛选」只显示标签，每次勾选或取消勾选都会向服务器查询，命中任一所选标签即可。筛选会保留当前目录和搜索词。
- 点击搜索图标或按 `/` 在当前视图搜索，按 Esc 清空并收起搜索框。右上角「更多选项」包含「发现文献」、排序和列表／卡片切换。「最近阅读」固定按阅读时间排序。可通过「设置 → 管理文献」查看全部已添加文献，包括未读条目。
- 「导入文献」支持 arXiv 编号、链接、本地 PDF 和允许站点的 PDF 直链。试用脚本额外允许 www.w3.org 的 PDF 直链。上传文件只归上传者，可与添加的论文放在同一文件夹。打开「发现文献」中的论文会添加到个人库，单纯检索不会让它进入全库分析的授权范围。
- arXiv 导入先确定版本，再并行下载原生 HTML 和 PDF。首份校验并入库后即可阅读。第二份到达时只更新格式按钮，不切换正文。缺一种格式时可在阅读器重试，已有文件不会被覆盖。下载中可以离开页面，任务由当前 Spring 进程执行。重启后可用重试补缺。普通直链和上传只处理 PDF。
- HTML 和 PDF 分别记录阅读进度。PDF.js 随应用提供，按可视范围渲染原版页面，支持跳页、缩放和适宽。文字层与后端页内文本可可靠对应时支持选区标注、翻译和问答。扫描件或定位不可靠时可看原页或框选图表。浏览器原生查看器可另行打开，原生查看器内不记录选区或进度。
- 阅读工具侧栏初始收起。点击右侧标注、翻译或笔记图标展开。顶部「全文翻译」使用当前模型按段或页翻译，跳过已有的有效结果，完成后点「查看译文」打开结果。段落和选区翻译先预览结果，HTML 可选原文下方、临时替换或侧栏，PDF 可放大查看或放入侧栏。选区问答限 HTML 同一段或 PDF 同一页。HTML 公式通过随应用提供的 KaTeX 排版，划选时整条公式作为一个单元，保存位置沿用原文字符偏移。点击问题摘要可继续追问。
- 选区问答、分析和推荐会预填问题和相应范围，提示词可编辑。授权材料默认折叠。全局问答不自动读取当前论文，全库分析需要主动授权。切换到公开检索时需要单独输入检索词。普通用户可管理自己的提问，包括取消、重试和撤销授权。只有管理员能查看自己会话的任务、运行记录和文件。
- 研究助手支持搜索和切换历史会话，Enter 发送，Shift+Enter 换行。切换不会取消生成，切回可继续查看。刷新会恢复链接中的会话。回答支持 Markdown 和数学公式。
- 问答使用 SSE 展示处理阶段、耗时和逐步生成的正文。模型提供的公开摘要可在生成时显示，回答首行的公开方法概述会折叠为「分析思路」。内部推理不传给浏览器。模型忽略流式参数时等待同一次请求的完整 JSON。流式请求的 MODEL_TIMEOUT 按相邻有效事件的最长等待秒数计算。
- 「开发日志」列表仅显示摘要，点击进入详情页。详情链接支持刷新和直接打开，发布日志需要管理员权限。

脚本每次新建独立的临时 MySQL 与存储目录，仅在本机启动确定性模拟模型，回答会带 mock 前缀。服务启动时会打印测试目录。Ctrl+C 结束，目录留作排查，不自动复用。端口冲突可在命令前加 `LOCAL_PORT=其他端口`。实验版的 papers 和 .env 不会被读取。

## 持久运行

使用单独创建的空 MySQL 8 数据库与专用账号。Flyway 需要该库的 DDL 及 DML 权限。不要指向已有业务库。把 [.env.sample](.env.sample) 复制到仓库外并按实际情况填写，数据库密码、服务凭据以及路径按 shell 字符串规则加引号。存储目录应是应用独占的私有目录，不能在静态站点内。使用 `openssl rand -base64 32` 生成一次 KEY_ENCRYPTION 并安全保管。更换或丢失后无法使用旧 BYOK 密文。

```bash
set -a
source "$HOME/.config/paperreader/local.env"
set +a
mvn clean verify
java -jar target/paper-reader-0.1.0.jar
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

完整脚本还依赖本机 Google Chrome、arXiv 和 W3C 文件可用。它在临时库中创建测试账号和审计记录，并测试真实删除。不要把 tests/integration.py 单独指向用户数据库。脚本不调用外部推理服务。

## 源码走读

- `library/Importer.java` 处理身份和条目，`ImportTransfers.java` 并发调度，`EditionStore.java` 提交文件和版本，`static/reader.js` 的 watchFormats 更新可用格式。
- `static/pdf.js` 的 pdfMapping 在 PDF.js 文字层与 PDFBox 页内文本间转换位置。`static/reader.js` 的 capture 生成选区，`static/conversation.js` 发出 POST /api/ask。
- `agent/Conversations.java` 确认会话归属和固定位置，展开个人条目并建立授权。资源快照不能替代授权。
- `agent/Execution.java` 创建尝试并调度。`agent/Access.java` 校验授权、版本和可复用历史，`reading/Documents.java` 读取原文。
- `agent/AgentRuntime.java` 隔离模型调用，默认实现为 `infra/ChatAdapter.java`。成功后 Execution 在事务内保存可见消息、引用和运行索引。
- 服务端目录是 `src/main/java/sspu/jyl/paperreader/`，静态资源在 `src/main/resources/static/`。
