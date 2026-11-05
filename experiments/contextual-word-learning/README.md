# 应用／时段词频：离线实验原型

分支 `exp/contextual-word-learning`，以 `14d290a` / Beta10 为基线。

这里是供审阅方案的独立Python原型和SQLite表结构，没有接入Android应用、键盘、真实许可、Keystore、真实AI或真实应用列表。它不读取设备、用户词库或输入记录；仅支持固定合成资料。生产包与原生输入路径没有修改。

完整方案见 [设计文档](../../docs/experiments/contextual-word-learning.md)。

| 文件 | 验证范围 |
| --- | --- |
| `model.py` | 六时段、真实日期与深夜周期、接收校验、去重、每日有效证据预算、分层平滑、软场景边、同组重排 |
| `schema.sql` | 稀疏日聚合、应用／词引用、场景多标签与有向迁移、默认拒绝写入及级联删除 |
| `policy-example.json` | **人工编写的合成AI响应形状**，不是实际AI判断或真实微信／QQ分类结果 |
| `test_model.py` | 合成条件反例、授权失效、交集、稀疏迁移、反向学习与身份保护 |
| `benchmark.py` | 桌面Python50k词／150k聚合行的快照和热查询量级检查 |

运行（仅Python标准库，无新增依赖）：

```powershell
python -m unittest discover -s experiments/contextual-word-learning -p 'test_*.py' -v
python experiments/contextual-word-learning/benchmark.py experiments/contextual-word-learning/results/host-benchmark.json
python tools/audit_project.py
```

原型的`Candidate.base`是测试传入的假设对数先验，不是目前Rime暴露的质量分数。Android适配必须先校准现有排序，不可把这些参数直接叠加到`CandidateWeights`数值上。这里没有实施真实用户采集、逐键日志、用户画像上传、生产加密适配、持久接收凭据、星期特征、迁移效果校准或Android性能验收；SQLite表中的加密payload只在测试中用明确占位字节验证约束，没有伪装成已加密的真实数据。
