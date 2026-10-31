# FIM 地址自动检测与引导勾选 · 2026-10-31

基线 `71a0ff6`，分支 `codex/fim-endpoint-discovery`。

首次连接去掉独立 FIM 服务地址输入框。保存并验证 Chat 后，在补全接口步骤勾选 FIM，由输入法自动检测常用地址；验证成功后才勾选并保存。百炼前缀续写仍可独立选择，默认接口仍是 Chat。高级设置保留显式地址覆盖。

自动检测只派生当前主机及网关前缀的常用路径，按当前路径、v1、beta、直接补全路径去重尝试；用户显式高级地址可优先验证，最多四项。使用固定合成探测，不读取输入框上下文；不根据模型名把密钥发给其他服务，拒绝重定向。响应须同时满足 FIM 线格式和固定语义，普通 Chat 响应、错误文字不能被采纳。成功地址与协议原子保存；取消、权限和配置变更会作废整个后续链路。

`/beta/completions` 形式依据 [DeepSeek 官方 FIM 文档](https://api-docs.deepseek.com/guides/fim_completion/)；其他地址是兼容路径尝试，不承诺所有模型或账号都支持 FIM，不把百炼 Partial 当 FIM 自动替代。

## 验证

284静态、131 core JVM、132 App JVM（含7项新增发现专项）、66前端检查通过，vue-tsc/Vite和随包资源一致性检查通过。完整Android主包、测试包、双ABI构建任务和lint通过；native源码未改，任务复用当前原生编译结果；lint为0错误/150警告。最终截图等待入场动画结束后，另行重建测试包并复测引导流程。

Android15 x86_64模拟器专项9通过、2个真实服务测试因未开启联网回放而条件跳过、0失败。包括真实Activity偏好监听、发现的地址和模式一起保存、失败保持Chat、配置变更取消、普通手动服务设置，以及真实Vue引导中一次完整的Chat绑定→FIM勾选→常规路径404→Beta路径验证→取消勾选回到Chat。绑定测试使用独立密钥存储和明确的离线HTTP夹具，没有外发用户输入或密钥。

[聚合证据](fim-discovery/evidence.json) · [完整引导回放](fim-discovery/onboarding-runtime.txt) · [绑定与设置专项](fim-discovery/binding-runtime.txt) · [引导结果](fim-discovery/onboarding.json)。

已查看[单一服务地址表单](fim-discovery/screenshots/main-service-address-only.png)、[未勾选](fim-discovery/screenshots/fim-unchecked.png)、[验证成功后勾选](fim-discovery/screenshots/fim-verified-checked.png)三张实际模拟器截图。HTTP响应是测试夹具，截图用于证明布局和联动，不作为当前真实云服务支持FIM的证明。没有新增ARM手机验收。

## 安装包

`dist/lanxin-ime-beta-1.0.0-beta1-fim-discovery-debug.apk`，版本1.0.0-beta1 / code10001，107,748,434字节；SHA-256 `e80324920467214d5b551f79e24ebcc98a5451b4953372346a34fcd212855587`。v2签名、16KB ZIP对齐、native字节链及模拟器实际安装主包摘要一致。

## 用户复测

重新查看引导，进入连接AI：只填主服务地址、模型和密钥。保存并测试成功后，进入补全接口步骤勾选FIM，等待检测结束；支持时自动勾选并保存，下次请求复用已确认路径；不支持时保持原选择并显示结果。取消勾选回到Chat也会验证。检测中可以取消，修改服务地址后旧检测和旧服务隐藏的FIM地址均不应被继续采用。
