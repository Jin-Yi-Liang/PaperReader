# PaperReader 逻辑设计

基于 Notion 领域模型 V1.3.0、PRD 与历史系统分析。后两者的书签、旧任务关联和冗余默认模型字段不采用。实验版无数据库，旧 papers 文件不自动导入，避免将未知归属文件公开。

## 聚合与事务

Spring 模块化单体。身份上下文由 User 管理偏好与角色，服务端会话仅持有用户主键。角色与权限由 MySQL 管理，普通用户按显式授权访问，管理员执行全权限策略。个人数据仍按所有权查询。后台采集器仅作为导入用例内的端口，不提供登录身份。共享仓储由 GlobalPaper 管理来源、标识、作者、资产与学术资料。LibraryItem 是个人阅读的入口，恰有共享或私人目标之一。个人库管理分类和归属，阅读上下文管理锚点和增强。Conversation 管理消息及引用，AgentTask 管理授权及运行。应用服务协调事务，领域值对象负责版本、定位和授权规则，基础设施提供 SQL、文件和模型适配。网络调用在短事务外执行。

## 关系与依赖

下图是可编辑 Mermaid 源。另见 [V4 完整物理 ER 图](schema.mmd)，包含从测试库 information_schema 校对的所有业务表、字段和外键。每个独立实体除列出的业务键外以 id 决定全部非键属性。关联表的组合主键整体决定关系属性。无多值作者或标签列。内容快照是生成时事实，不随当前标题和对象更新。权限判定不依赖快照。

```mermaid
erDiagram
 User ||--|| UserPreference : owns
 User ||--o{ UserRole : holds
 Role ||--o{ UserRole : assigned
 Role ||--o{ RolePermission : allows
 Permission ||--o{ RolePermission : defines
 User ||--o{ ImportTask : requests
 GlobalPaper |o--o{ ImportTask : resolved
 PaperSource |o--o{ ImportTask : via
 GlobalPaper ||--|{ PaperSource : from
 GlobalPaper ||--o{ PaperIdentifier : identified
 GlobalPaper ||--o{ PaperAuthor : credits
 GlobalPaper ||--|{ PaperAsset : contains
 GlobalPaper ||--o{ PublicationRecord : publishes
 GlobalPaper ||--o{ ReviewRecord : receives
 ReviewRecord ||--o{ AuthorResponse : receives
 User ||--o{ PersonalPaper : uploads
 User ||--o{ LibraryItem : owns
 GlobalPaper |o--o{ LibraryItem : shared
 PersonalPaper |o--|| LibraryItem : private
 User ||--o{ Folder : creates
 Folder |o--o{ Folder : parent
 Folder ||--o{ FolderItem : groups
 LibraryItem ||--o{ FolderItem : filed
 User ||--o{ Tag : defines
 Tag ||--o{ LibraryItemTag : labels
 LibraryItem ||--o{ LibraryItemTag : tagged
 LibraryItem ||--o{ ReadingProgress : resumes
 LibraryItem ||--o{ Annotation : anchors
 Annotation |o--o{ Annotation : comments
 LibraryItem ||--o{ Note : records
 LibraryItem ||--o{ Translation : translates
 User ||--o{ ModelConfig : selects
 ModelProvider ||--o{ ModelConfig : speaks
 User ||--o{ Conversation : starts
 Conversation ||--o{ Message : orders
 Conversation ||--o{ ConversationResource : cites
 Message |o--o{ ConversationResource : cites
 LibraryItem |o--o{ ConversationResource : references
 Conversation ||--o{ AgentTask : initiates
 AgentTask ||--o{ AgentTaskResource : grants
 LibraryItem |o--o{ AgentTaskResource : permits
 AgentTask ||--o{ AgentRun : attempts
 AgentRun ||--o{ RunFile : indexes
 User ||--o{ AdminAuditLog : acts
 User ||--o{ BlogPost : writes
 CleanupJob {
   string storage_key PK
   int attempts
 }
```

* 用户名 → 用户、密码摘要、状态。用户 → 回答语言、字体、译文模式。用户与角色组成键。配置 ID → 用户、端点、模型名、密文、默认标记。生成列只映射默认行到用户 ID，唯一索引允许多个非默认 NULL。
* 平台、平台原生 ID、非空版本 → 来源、规范 URL、共享版本。普通链接以规范 URL 的摘要作原生 ID，以内容摘要作该 URL 内的修订号。无明确版本的 arXiv 先解析再写。论文与格式 → 资产 Key、摘要。论文与署名顺序 → 作者。标识类型、值只在同一论文内唯一。收录记录保存场所名称和来源 URL，评审和回复按公开来源定位。导入任务记录状态、输入和可空的解析结果。
* 导入按明确来源版本合并在途下载。HTML 与 PDF 独立抓取和校验。第一份成功的资产与来源、论文在一个短事务中提交，随后请求按会话绑定条目。另一份文件只能在原论文仍有效且目标格式缺失时补入，不重建条目或论文，不覆盖管理员替换的文件。下载期间不持有数据库锁。直链只下载 PDF，上传不发起远程请求。
* 已有 import_task.id → 发起人、输入、来源、论文和状态。RUNNING 且已关联论文表示已有可读格式，另一格式仍在获取。全部成功为 DONE，部分成功为 PARTIAL，都失败为 FAILED。进程中断后保留已提交的资产，重试重新核对 (paper, fmt) 并仅补缺。读取格式列表要重新检查条目归属与论文是否可用，轮询不会修改最近阅读时间。
* 用户与共享版本 → 条目、最近打开时间。私人文件 ID → 唯一条目，事务同时创建，复合外键校验同属。用户行锁串行化目录移动，沿父链拒绝环。文件夹与条目、标签与条目均按二元组去重，同属校验在写入时完成。用户与标签名 → 标签。
* 条目与格式 → 最后进度。定位值含内容摘要、格式、块序号、UTF-16 半开区间、原文，PDF 块对应页并使用页内偏移。校验原文与版本，禁止用首次字符串匹配恢复。高亮和评论共享 Annotation，关联高亮须同条目。笔记独立多份。每次翻译追加结果，失败不覆盖。
* 会话与消息序号 → 角色、可见性和正文。选区绑定不可变，即使条目消失也不转为全局。资源引用记录当时标题和位置，只用于展示。任务与条目 → 当次授权状态。全库在创建时展开。每次读取及重试重新检查授权、所有权、可用性与摘要。任务与尝试号 → 运行状态、实际模型快照和可空用量。运行与文件类型 → 受控 Key。JSON/JSONL 存运行细节，没有断点恢复。
* 移除条目级联清理分类关联和阅读增强，引用及授权置空。私人删除同步登记清理文件。下架阻断新读取并撤销旧授权。管理员修改、替换、下架和删除保留操作人、时间、目标和原因。物理删除先预览再确认，事务清理全部相关条目和资产，导入历史置空，受影响运行文件从索引移除并登记清理。保留会话、消息、任务、运行元数据和审计。清理队列按 Key 幂等重试。

## 与关系实现的对应

| 上下文 | 逻辑对象和表 | 强制点 |
| --- | --- | --- |
| 身份 | User 对应 account，UserPreference 对应 preference，Role 对应 app_role | 会话过滤器读取账号状态和角色权限，管理员入口另做管理员校验，个人接口始终限定所有者。 |
| 共享库 | GlobalPaper 对应 paper，PaperSource、PaperIdentifier、PaperAuthor、PaperAsset 分别为 source、identifier、author、asset | 版本标识禁止 NULL。普通 URL 的哈希只在该 URL 下参与去重。后台下载适配器仅接收网络服务与部署配置。 |
| 私人库 | PersonalPaper 对应 personal，LibraryItem 对应 item，FolderItem 和 LibraryItemTag 对应 folder_item 和 item_tag | 条目目标互斥检查，用户行锁和目录祖先校验，复合外键防止跨用户关联。 |
| 阅读 | ReadingProgress 对应 progress，Highlight 和 Comment 共用 annotation，Note 和 Translation 各自独立 | 进度保留每格式一项，翻译按成功结果追加。PDF 页号从 1 开始，块序号从 0 开始。图像位置另有区域比例、子图序号与连续页数。 |
| 对话 | conversation、message、conversation_resource | 选区在会话创建时一次性绑定。定位包含原文、内容摘要、对象种类，资源快照保存标题与来源。历史材料失效后仍可读消息。 |
| 任务 | agent_task、task_resource、agent_run、run_file | 授权按条目展开，执行、发送、写回时校验。previous_task 记录历史依赖，历史使用的资源需在本轮重新授权。检索到的公开 URL 仅作引用。 |
| 模型 | model_provider、model_config | 协议代码决定供应商名称和协议。单一默认标记，运行保存非敏感的模型、服务根地址、协议、运行版本与可空使用量。 |
| 管理 | audit、cleanup、blog | 审计目标用历史编号，避免目标删除破坏审计。清理按 Key 重试，不接受客户端路径。 |
| 学术信息 | publication、review、response | 发表事件保留来源中的场所名称，未建立单独的会刊追踪目录。回复引用评审，公开信息与模型输出独立。 |

## 函数依赖与范式

角色代码决定全权限标记，权限代码与角色代码共同决定一条授权。用户角色和所有分类关联均无独立多值属性。folder_item、item_tag 的 uid 以及 item 的个人资源所有者在逻辑上可沿外键得到，保留 uid 是有意冗余，用复合外键把所属约束交给数据库。普通实体所保存的非键属性依赖于自身主键。发表场所仅保存来源描述，不从名称推导独立实体属性。其余快照表示生成时的事实，不能从当前论文或配置反推。

AgentTask 与 AgentRun 是一对多。任务内尝试编号只在任务行锁下分配。每次尝试可产生 manifest.json、input.json、context.json、trace.jsonl、result.json 或 error.json。文件按任务、运行和种类隔离，数据库记录受控 Key。未创建任何虚构的检查点。单进程重启会把遗留的活动任务标记失败，不自动重复发出模型请求。

纯关联和个人阅读增强随条目级联清理。删除与下架会撤销相关任务授权，物理删除还会清除关联运行文件，任务摘要和会话主体保留。已生成的历史回答仍可能引用原文片段，删除不等于账户数据擦除。
