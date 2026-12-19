# PinTodo 共用测试样例的格式

日期：2026-12-18
配套文档：`2026-12-12-sync-design.md`（下面简称"设计"）。本文是设计 5.14 的展开，定下每个样例文件长什么样、每一边的测试要断言什么。三份实施计划（同步服务、安卓、Mac）都以本文为准。

本文以后会原样成为 `pintodoserver/spec-tests/README.md`，随样例一起拷到两个客户端。

## 1. 通用约定

- 每个文件是一个 JSON 对象：`{"file": "times.json", "version": 1, "cases": [ … ]}`。每条样例都有 `name`（英文短语，文件内唯一），测试失败时要报出它。
- 测试必须**逐条运行全部样例**，并断言"实际运行的条数 = `cases` 的长度"。
- 测试不读系统时钟和系统时区。需要"现在"的样例带 `now`（UTC 时刻，整秒，如 `"2026-12-12T16:30:00Z"`）；需要时区的带 `zone`（如 `"Asia/Shanghai"`）。"现在的毫秒数" = `now` 的秒数 × 1000。
- 样例里的记录用设计 5.2、5.3 的线上格式。客户端本地的记录多两个可选的键：`pending`（未上传的字段名数组，顺序不重要；没有就是空）和 `rejected`（`true` 表示被服务器拒绝过；没有就是 `false`）。
- 事项用 `id` 标识，结果用 `(todoId, day)` 标识。
- 期望结果里的 `changedTodos`、`changedResults` 列出操作之后**有变化的记录的完整样子**（含 `stamps`、`pending`、`rejected`）。没列出的记录必须和操作前完全一样。新增的记录也列在里面。
- 比较两条记录是否相同：所有键的值相等；`pending` 按集合比较。
- `spec-tests/SHA256SUMS`：每行 `<sha256>  <文件名>`，覆盖所有 `.json` 文件。客户端的测试先核对拷贝和它一致、文件一个不少。
- `spec-tests/VERSION`：一个整数，样例有任何改动就加一。三个目录里的值必须相同。

## 2. 排序键的生成算法

设计 5.6 的"在 a 和 b 之间生成一个键"，两个客户端必须算出**完全相同**的键。

- 字符表（共 62 个，按 ASCII 从小到大）：`0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz`。字符的"值"是它在表里的下标，`0` 的值是 0，`z` 的值是 61。
- 键是非空字符串，只含字符表里的字符，**不以 `0` 结尾**。（服务器检查 `position` 时也检查这一条。）
- 键按字节比较大小。

```
between(a, b)        // a、b 是键或"没有"；两个都有时要求 a < b
    return mid(a 没有 ? "" : a, b)

mid(a, b)            // a 是字符串，可以为空；b 是键或"没有"
    if b 有:
        n = 0
        while n < len(b) and digit(a, n) == b[n]:      // digit(a, n)：n < len(a) 时是 a[n]，否则是 '0'
            n = n + 1
        if n > 0:
            return b[0..n) + mid(a 去掉前 n 个字符（不够就是空）, b 去掉前 n 个字符)
    da = a 非空 ? 值(a[0]) : 0
    db = b 有 ? 值(b[0]) : 62
    if db - da > 1:
        return 字符((da + db) 整除 2)
    if b 有 and len(b) > 1:
        return b[0..1)
    return 字符(da) + mid(a 去掉第一个字符（不够就是空）, 没有)
```

例子：`between(没有, 没有) = "V"`；`between("V", 没有) = "k"`；`between(没有, "V") = "F"`；`between("V", "k") = "c"`；`between("V", "W") = "VV"`；`between("z", 没有) = "zV"`；`between("V", "V5") = "V2"`。

**两个邻居的键相同时**（设计 5.6"相同的键"）：要把 X 放到 P 和 N 之间，而 `P.position == N.position`（完整顺序里 P 在前）。记"这一串" = N 以及完整顺序里紧跟在 N 后面、`position` 和 N 相同的所有事项；U = 这一串后面第一条事项的 `position`（没有就是"没有"）。依次给这一串里的事项新键：第一条 `k1 = between(P.position, U)`，第二条 `k2 = between(k1, U)`，以此类推。最后 `X.position = between(P.position, k1)`。X 和这一串里的事项用同一个时间戳，`position` 都标为未上传。

**`id` 比大小**：比较 36 个字符的大写字符串，按字节。

## 3. 各个文件

下面每节给出一条样例的形状（值只是示意）和每一边要断言的内容。"三边"指服务器和两个客户端。

### 3.1 `times.json`（三边）

```json
{"name": "fraction is dropped", "text": "2026-12-12T12:41:07.750Z", "valid": true,
 "epochSeconds": 1797079267, "canonical": "2026-12-12T12:41:07Z"}
{"name": "no seconds", "text": "2026-12-12T12:41Z", "valid": false}
```

断言：`text` 能否读出来和 `valid` 一致；能读时，读出的时刻向下取整到秒等于 `epochSeconds`，再写出来等于 `canonical`。

### 3.2 `days.json`（三边）

```json
{"name": "padded", "text": "2026-12-09", "valid": true}
{"name": "unpadded", "text": "2026-12-9", "valid": false}
```

### 3.3 `records.json`（三边）

```json
{"name": "lowercase id is accepted and returned uppercase", "kind": "todo",
 "json": { …一条记录… }, "valid": true, "canonical": { …标准写法… }}
{"name": "missing dueAt key", "kind": "todo", "json": { … }, "valid": false}
```

- 服务器：检查 `json` 的结果和 `valid` 一致；有效时，存下再取出的样子等于 `canonical`。
- 客户端：有效时，把 `json` 读进来再写出去，等于 `canonical`（键一个不少，空值写 `null`）；无效时，读取报错。客户端读取的严格程度和服务器的检查相同（设计 5.8"服务器检查什么"）。

### 3.4 `merge.json`（服务器）

```json
{"name": "newer stamp wins per field", "kind": "todo", "serverNow": 1797036000000,
 "stored": { …记录或 null… }, "incoming": { … }, "merged": { … }, "changed": true}
```

断言：按设计 5.5 合并（含时间戳截断到 `serverNow + 60000`）之后等于 `merged`；是否有变化等于 `changed`。

### 3.5 `exchanges.json`（服务器真实执行；客户端核对读写）

```json
{"name": "losing upload is still echoed", "serverNow": 1797036000000,
 "limits": {"maxRequestRecords": 200, "pageSize": 500},
 "before": {"epoch": "e1", "seq": 12,
            "todos": [{"seq": 5, "record": { … }}], "results": [{"seq": 7, "record": { … }}]},
 "request": {"deviceId": "D1", "since": 12, "todos": [ … ], "results": [ … ]},
 "status": 200,
 "response": {"epoch": "e1", "seq": 12, "more": false, "todos": [ … ], "results": [ … ],
              "rejected": [], "clock": 1797036000000},
 "after": { …和 before 同样的形状… }}
```

- `limits` 可以省略（就是 200 和 500）。样例里用很小的值来测分批，所以服务器的合并函数要能接收这两个上限。
- 响应里 `todos` 的顺序：先是这次上传的有效事项（按请求里的顺序，合并后的样子），再是其余序号在 `(since, 这一批的末尾]` 里的事项（按序号从小到大）。同一条记录只出现一次。`results` 同理。"这一批"是事项和结果合在一起按序号排的前 `pageSize` 条（不算上传的那些）。
- `rejected` 的每一项：`{"kind": "todo", "id": "…", "reason": "…"}` 或 `{"kind": "result", "todoId": "…", "day": "…", "reason": "…"}`。`reason` 的文字不参与比较。
- `status` 不是 200 时没有 `response` 和 `after`，服务器的数据不变。
- 服务器：把 `before` 装进一个空数据库，时钟设为 `serverNow`，执行 `request`，断言状态码、响应（除 `reason`）、执行后的数据都相同。
- 客户端：断言自己能把 `request` 原样写出来（给定 `deviceId`、`since` 和这些记录），能把 `response` 读进来。

### 3.6 操作类样例的共同形状（两个客户端）

`edits.json`、`toggle.json`、`placement.json`、`dayclose.json`、`overlay.json` 都是"本机数据 + 一个操作 → 变化"：

```json
{"name": "…", "now": "2026-12-12T16:30:00Z", "zone": "Asia/Shanghai", "clock": 1797036000000,
 "todos": [ …本机全部事项… ], "results": [ …本机全部结果… ],
 "op": { "type": "…", … },
 "expect": {"changedTodos": [ … ], "changedResults": [ … ], "clock": 1797093000000, … }}
```

`expect.clock` 是操作之后的 `clock`。操作没有生成时间戳时它和输入的 `clock` 相同。

### 3.7 `edits.json`

`op` 的种类：

| `type` | 其余的键 | 含义 |
|--------|----------|------|
| `add` | `id`、`title` | 新加事项（`id` 由样例给出），含自动放置。标题去首尾空白后为空时什么都不变 |
| `rename` | `id`、`title` | 改标题。去空白后为空、或和原来相同时什么都不变 |
| `commit` | `id`、`opened`、`left` | 编辑界面提交：`opened` 是界面打开时显示的各字段值，`left` 是用户离开时的值。只提交两者不同的字段（设计 5.5）。不含自动放置 |
| `setDaily` | `id`、`value` | 切换每天必做（设计 5.5 的三步） |
| `delete` | `id` | 删除：`deletedAt = now` |
| `moveBefore` | `id`、`target` | 手动放到 `target` 前面 |
| `moveAfter` | `id`、`target` | 手动放到 `target` 后面 |

`opened`、`left` 里可以出现的键：`title`、`remindAt`、`dueAt`、`urgency`、`importance`。

### 3.8 `toggle.json`

`op`：`{"type": "tick", "id": "…"}` 或 `{"type": "untick", "id": "…"}`。期望里同时有 `changedTodos` 和 `changedResults`（设计 5.3）。

### 3.9 `placement.json`

`op`：`{"type": "place", "id": "…"}`，对这条事项运行一次自动放置（设计 5.6）。期望里多一个 `order`：操作之后完整顺序里的 `id` 数组。事项已经在位置上时 `changedTodos` 为空。

### 3.10 `dayclose.json`

`op`：`{"type": "closeDays", "lastClosedDay": "2026-12-10"}`（第一次运行时为 `null`）。期望里多一个 `lastClosedDay`；补的行列在 `changedResults` 里。

### 3.11 `overlay.json`

应用一次同步响应（设计 5.9"同步一次"的第 2、3 步）：

```json
"op": {"type": "applyResponse",
       "state": {"lastSeq": 12, "epoch": "e1"},
       "since": 12,
       "sent": [{"kind": "todo", "id": "…", "stamps": { …发出去那一刻的时间戳… }}],
       "response": { …/v1/sync 的响应… }},
"expect": {"changedTodos": [ … ], "changedResults": [ … ], "clock": …,
           "state": {"lastSeq": 13, "epoch": "e1"},
           "restart": false, "syncAgain": false}
```

- `sent` 是这次请求上传的记录和它们当时的时间戳；`todos`、`results` 是响应到达时本机的数据（期间可能又被改过）。
- `restart` 为 `true` 表示触发了"重新开始"。这时期望里的记录是重新开始**之后**的样子（所有字段未上传、没有被拒绝标记），`state.lastSeq` 为 0。
- `syncAgain`：应用完之后是否要马上再同步一次（`more` 为真、还有没发出去且没被拒绝的未上传记录、或触发了重新开始）。

### 3.12 `display.json`（两个客户端）

```json
{"name": "…", "now": "…", "zone": "…", "todos": [ … ],
 "expect": {"undone": ["id1", "id2"], "done": ["id3"],
            "status": {"id1": "normal", "id2": "overdue", "id3": "done"}}}
```

`undone`、`done` 是显示顺序。`status` 取 `normal`、`reminding`、`overdue`、`done`，只列显示出来的事项。

### 3.13 `alerts.json`（两个客户端）

```json
{"name": "…", "lastCheck": "2026-12-12T15:00:00Z", "now": "2026-12-12T16:30:00Z", "zone": "…",
 "todos": [ … ],
 "expect": {"alerts": ["id1"], "nextAlarm": "2026-12-12T16:45:00Z"}}
```

`alerts` 是提醒时间或最晚完成时间落在 `(lastCheck, now]` 里的事项（按显示顺序）。`nextAlarm` 是安卓定下一个闹钟用的时刻（今天晚于 `now` 的最早一个到点时刻，没有就是下一个零点）；Mac 没有这个概念，只断言 `alerts`。

### 3.14 `export.json`（两个客户端）

```json
{"name": "…", "now": "…", "zone": "…", "todos": [ … ], "results": [ … ],
 "csv": "﻿日期,事项,类型,紧急程度,重要程度,最晚完成,完成时间\n2026-12-12,运动,每天,中,高,21:00,2026-12-12 20:41\n"}
```

断言：导出的全文（含开头的 BOM）等于 `csv`。

### 3.15 `positions.json`（两个客户端）

```json
{"name": "…", "kind": "between", "a": "V", "b": null, "key": "k"}
{"name": "…", "kind": "compareIds", "a": "7F…", "b": "80…", "less": true}
```

`a`、`b` 为 `null` 表示"没有"。两个邻居键相同的情况放在 `edits.json`（`moveBefore`、`moveAfter`）和 `placement.json` 里测。

## 4. 每个文件至少要覆盖的情况

写样例的人按这张表写；审样例的人按这张表查。

| 文件 | 必须有的情况 |
|------|--------------|
| `times.json` | `Z`；`.000Z`、`.750Z`、`.123456Z`；`+08:00`、`-05:00`；没有秒；没有时区；只有日期 |
| `days.json` | 正常；不补零；`2026-02-30`；`2026-13-01`；`2026-00-10`；非数字 |
| `records.json` | 事项和结果各一条标准写法；小写 `id`；带小数秒的时间；少一个键；`stamps` 里少一个键；`urgency` 为 4；`isDaily` 是字符串；`title` 为空串或 `null`；`position` 含非法字符、为空、以 `0` 结尾；`day` 不补零；时间戳为负或带小数 |
| `merge.json` | 新记录；逐字段新的赢；时间戳相等时保留已存的；时间戳 0 的行输给已有的行；真实的完成盖过时间戳 0 的空行；`createdAt` 只取第一次的；未来的时间戳被截断；删除之后别的字段再改仍是删除 |
| `exchanges.json` | 空请求取全量；普通上传；上传输了仍然返回；一条无效记录进 `rejected`、其余照常；分批上传（`maxRequestRecords`）；分页取回（`pageSize`、`more`）；超过条数上限返回 400；`since` 大于服务器序号（客户端由此发现倒退）；`epoch` 原样返回 |
| `edits.json` | 新加到空列表、到有序列表、到手动拖过的列表；空标题；改成相同的标题；编辑界面只动了一个字段；编辑界面没动、但字段已被另一台改过；每天必做改成一次性：昨天完成过、今天完成过、从没完成过；一次性改成每天必做；删除；上移、下移；往两条键相同的事项之间放 |
| `toggle.json` | 勾选一次性；勾选每天必做；当天取消；取消后再勾；跨零点（UTC 日期和本地日期不同的时刻）；取消时本机没有当天的结果行 |
| `placement.json` | 设计 5.14 表里列的：手动拖过的列表（低档位在最上面、高档位在最下面）、有已完成事项、没有未完成事项、空列表、已经在位置上；排名的每一级各有一条能分出先后的样例；两个邻居键相同 |
| `dayclose.json` | 第一次运行；同一天不动；跨一天；补多天；时间被往回调；已有的行不重复补；在那一天之后才创建的不补；那一天结束前已删除的不补；那一天之后才改成每天必做的不补；补救行（事项的完成时间正好在那一天） |
| `overlay.json` | 普通应用；等待期间字段又被改了；上传输了、拿回赢的值；`rejected`；`more` 为真；`epoch` 变了；`seq` 小于 `since`；还有带拒绝标记的未上传记录时不再同步 |
| `display.json` | 每天必做昨天完成今天未完成；一次性昨天完成今天不显示；已删除不显示；键相同按 `id` 打平（`id` 以 7 和 8 开头各一条）；四种状态；本地日期和 UTC 日期不同的时刻 |
| `alerts.json` | 窗口左开右闭；已完成的不提醒；不显示的不提醒；每天必做用今天的钟点；补多天没检查的情况；下一个闹钟是零点、是最早的到点时刻 |
| `export.json` | 设计 5.12 的例子；排序的每一级；含逗号、引号、换行的标题；已删除事项在删除日之后的空行不导出；今天的空行不导出；勾了又取消的一次性行不导出；本机没有对应事项的结果行照常导出 |
| `positions.json` | 第 2 节的全部例子；连续在末尾加 10 次；连续在开头加 10 次；在同一处反复插入 10 次；`id` 比较：以 7 和 8 开头、只差最后一位 |
