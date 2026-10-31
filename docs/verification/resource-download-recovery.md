# 模型下载断点恢复与顶部进度 · 2026-10-31

基线 `6d0fc50`，分支 `codex/resource-download-recovery`。本记录区分代码测试、真实网络传输和界面状态夹具，不将镜像某一节点可达解释为所有手机网络可用。

## 原因

用户报告 GH-Proxy 返回无效断点范围，Ghfast 连接超时，GitHub 原站无法连接。主机真实复测发现：固定词库 `8105.dict.yaml` 清单长度为99,367字节，GH-Proxy .com 和 .org 对 `Range: bytes=1234-` 却返回 `bytes 1234-46643/46644`；base/ext/others 的总长也分别被报为3,732,568 / 2,798,641 / 8,498，与固定文件长度不符。无 Range 请求又能返回正常内容。不能据此认定整个服务崩溃，也不猜测代理内部实现。

旧下载器正确拒绝错误范围，但立即放弃此源；另两个源在用户网络不可达，最终整个任务失败。切换到不可达备用源之前，还会提前删除原断点；合法但较短的206分片也被当成大小错误。引导页顶部进度原本被显隐条件直接排除，因此离开资源小节后没有全局入口。

## 修改

- 206严格验证起点、终点、总长和响应体长度；合法短分片接着取下一字节。
- 416、范围/表示长度不兼容，每个源最多一次完整重试，不带Range，并增加临时公共缓存键与no-cache。响应仍须匹配原清单，不能降低SHA要求。
- 传输已收到字节后断线，最多再续传两次；单纯连接失败继续切源。暂停、取消、网络约束每次请求前重查。
- 新源连接或响应头失败时保留原部分文件及来源；新响应有效才重新写入，不混拼不同镜像字节。失败不覆盖已安装文件。
- 四份固定提交词库增加jsDelivr；词库/语法增加GH-Proxy公开文档列出的.org节点；原.com、Ghfast、原站及语音HF镜像保留。所有摘要、长度、版本和许可均未改变。
- 已接受的下载在引导/主界面均保留顶部入口，暂停、失败和重开后仍可访问；点按可查看并继续/重试。引导给顶部让出34px，全部真实就绪后隐藏。

来源格式依据：[GH-Proxy官方节点说明](https://gh-proxy.com/docs/github-accelerator)、[jsDelivr文档](https://www.jsdelivr.com/documentation)。这不是对第三方长期可用性或国内全部运营商吞吐的承诺。

## 实际验证

283静态断言、131 core JVM、125 App JVM全部通过；其中下载器18项覆盖错误范围/416恢复、分段、断线续传、坏SHA、备用源失败保留断点、暂停和重查网络策略。前端66项通过，vue-tsc/Vite/随包资源一致性通过。完整Android主包/测试包、双ABI构建任务及lint通过；原生源码未改，构建复用本轮既有原生结果。测试新增UI回放后另行构建测试包成功。

Android15 x86_64模拟器显式执行生产下载器的六项完整真实传输，全部固定长度和SHA通过，总计675,083,556字节。真实传输记录如下；耗时属于本机当前网络，不能作为用户手机的下载速度承诺。

| 固定资源 | 字节 | 最终来源 | 耗时 | 校验 |
| --- | ---: | --- | ---: | --- |
| 8105词库 | 99,367 | jsDelivr | 1.90秒 | 通过 |
| 基础词库 | 9,937,947 | jsDelivr | 22.37秒 | 通过 |
| 扩展词库 | 7,711,375 | GH-Proxy .org，CDN返回403后自动切换 | 34.31秒 | 通过 |
| 补充词库 | 22,262 | jsDelivr | 1.28秒 | 通过 |
| 万象语法 | 418,078,764 | GH-Proxy .org | 927.42秒 | 通过 |
| SenseVoice权重 | 239,233,841 | HF-Mirror | 216.24秒 | 通过 |

单独给旧GH-Proxy .com预置1,234字节的合法断点：真实坏范围响应后，自动完整重试1次、共2次请求，恢复99,367字节并通过原SHA；不依赖其他镜像。网络专项2项、真实JNI资源部署6项、顶部进度UI专项1项通过，9项独立覆盖；UI重复回放不累计为新覆盖。

UI回放只在真实Vue界面注入下载状态元数据，不伪造模型安装或识别结果；下载中、暂停和失败时，进度条底部与引导顶部均为34px，点按实际弹窗可查看同一百分比。首轮即时布局采样断言失败一次；增加等待实际布局满足原有不遮挡条件后，最终连续两轮通过。首轮记录与最终记录均保留，不把重跑数量当独立测试数。

[聚合证据](resource-download-recovery/evidence.json) · [实际HTTP测试](resource-download-recovery/network-runtime.txt) · [部署检查](resource-download-recovery/resource-deployment.txt) · [界面布局](resource-download-recovery/ui-state-replay.json) · [首轮UI采样](resource-download-recovery/ui-first-attempt.txt) · [最终UI](resource-download-recovery/ui-final.txt) · [重复UI](resource-download-recovery/ui-repeat.txt)。

[下载中界面](resource-download-recovery/screenshots/setup-download-banner-state-fixture.png)与[失败界面](resource-download-recovery/screenshots/setup-error-banner-state-fixture.png)为明确标注的37%状态夹具截图，已经逐张查看；六份资源的真实下载/摘要证据独立保存，不把这两张图当真实传输进度。

没有连接用户手机，不宣称用户当前运营商环境已经验收；Google ML Kit手写来源仍由官方SDK管理，无可验证的兼容镜像。

## 安装包

`dist/lanxin-ime-beta-1.0.0-beta1-resource-recovery-debug.apk`，版本1.0.0-beta1 / code10001，107,748,434字节，SHA-256 `39d3c34c415f51644506d58c73ea5f2b02f1351e27560e21b8ece06cb376822e`。v2签名、16KB ZIP对齐、双ABI native字节链及模拟器实际安装包摘要一致。当前阶段不改输入解码、AI接口或语音识别模型。

## 用户复测

覆盖安装修复版后点击“继续 / 重试全部下载”，无须清空应用数据。重点确认旧断点不再反复报无效范围；离开下载小节后顶部仍有入口；暂停、重开App和继续后能恢复；全部文件完成校验前不显示全部就绪。若只有手写服务尚未完成，界面应显示真实准备状态，不能用固定文件的字节100%冒充手写完成。
