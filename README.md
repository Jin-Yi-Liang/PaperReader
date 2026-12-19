# PaperReader

Spring Boot 3.5、Java 17、MySQL 8、Flyway 与原生浏览器前端。按身份、文献库、阅读、学术资料和 Agent 分模块，单进程运行。业务设计见 [逻辑设计](docs/logical-design.md) 与 [完整 ER 图源文件](docs/schema.mmd)。评审基线见 [验收与源码审查](docs/verification.md)。

## 本机快速试用

需要 JDK 17、Maven、MySQL 8 的 mysqld、mysql、mysqladmin，以及 Bash、Python 3、OpenSSL 和 curl。在仓库根目录运行以下命令。

```bash
bash tests/accept.sh --serve
```

打开 [本机阅读室](http://127.0.0.1:19230/)，填写用户名和至少 8 个字符的密码，点「注册」。右上角「导入文献」支持 arXiv 编号、链接或私人 PDF，试用脚本额外允许 www.w3.org 的 PDF 直链。侧栏展开文献分类，行末菜单整理文献，勾选多篇后可分析或推荐。打开正文并划选文字即可操作。登录页可拖动轮播或使用方向键。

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

后续可在管理员设置中调整其他账号的角色。共享资源管理入口在共享论文行末。替换用于同一 arXiv 版本的 PDF 修复。新版本和发生内容变化的普通 URL 请重新导入。物理删除需先预览并再次确认。

## 测试

```bash
mvn clean verify
uv venv .venv
uv pip install --python .venv/bin/python playwright requests reportlab
PYTHON=.venv/bin/python bash tests/accept.sh
```

完整脚本还依赖本机 Google Chrome、arXiv 和 W3C 文件可用。它在临时库中创建测试账号和审计记录，并测试真实删除。不要把 tests/integration.py 单独指向用户数据库。脚本不调用外部推理服务。

## 源码走读

- `static/reader.js` 的 capture 生成选区，`static/conversation.js` 发出 POST /api/ask。
- `agent/Conversations.java` 确认会话归属和固定位置，展开个人条目并建立授权。资源快照不能替代授权。
- `agent/Execution.java` 创建尝试并调度。`agent/Access.java` 校验授权、版本和可复用历史，`reading/Documents.java` 读取原文。
- `agent/AgentRuntime.java` 隔离模型调用，默认实现为 `infra/ChatAdapter.java`。成功后 Execution 在事务内保存可见消息、引用和运行索引。
- 服务端目录是 `src/main/java/sspu/jyl/paperreader/`，静态资源在 `src/main/resources/static/`。
