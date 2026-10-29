# 蓝心设置工作区

按提供的 `lanxin-input` Vue Demo 复刻首页、外观与设置三导航、首页双页、六个外观分区、设置搜索和四步引导。原品牌插画、布局与动效保留；所有原生状态读取 Android snapshot，键盘仍为 Android View。

锁定 Vue 3.5.44、Vite 8.3.5、TypeScript 5.9.3、vue-tsc 3.1.5、Lucide Vue 1.63.0 与 Phosphor Vue 2.2.1。插画随脚本内联，没有远程字体、CDN、遥测或页面网络客户端。

在仓库根目录运行：

```powershell
npm.cmd --prefix frontend ci
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
npm.cmd --prefix frontend run check:assets
npm.cmd --prefix frontend run build:demo
node frontend/scripts/check-demo.mjs
```

Node 22.12+。`build` 输出 Android 仅允许的 `index.html`、`app.js`、`app.css` 三个文件；Android/native 编译和设备测试由主控统一运行。

## 原生连接

`state.ts` 保留 `window.Jiayu.postMessage`、`onNativeState`、`onNativeNotice`、`onNativeBack` 的固定本地来源连接。`workspace.ts` 仅管理界面导航并读取原生偏好，不存浏览器设置。MainActivity 二次校验键、范围、枚举、主题八色和个人词条。

外观页进入时由 MainActivity 底部原生 AppCompatEditText 呼出实际蓝心 IME，离开或暂停释放。没有 HTML 键盘。质感、配色、背景、尺寸、布局与反馈调整实时更新；尺寸按钮经包内广播打开原生拖动或底栏调节。

手动/万象配色使用独立编辑页。临时八色只写 `settingsThemePreview`，命名保存后写有界 `customThemes`；保存动作收到原生 `lastOperation` 成功确认后才关闭编辑器。照片由原生裁剪页按当前键盘真实宽高取景；背景 AI 只发送意象与两种平均色，不上传照片。

资源页展示真实摘要校验与下载进度、Wi-Fi 等待和 SDK 不定进度。词库就绪即可结束引导，其他引擎继续后台准备；相关动作在模型未就绪时禁用。资源下载许可与云端 AI 授权独立。

个人词语使用 `PersonalLexicon` 的单一原生数据源，支持搜索、中英筛选、编辑、删除和 SAF TSV 转移。Rime 原生用户词库仍通过 `.bset` 分组备份。密钥不回传页面，不进入备份。

## 浏览器预览

`build:demo` 生成 `dist-demo/package/index.html`，可双击离线打开，同时包含完整前端源码。预览使用同一工作区，不注入 Jiayu 模拟连接；原生键盘、权限、下载、密钥保存、AI 和原生持久化均明确不可用，不模拟成功。设置和搜索页面可浏览，未连接能力保持禁用。

历史模拟控制器只保留在 `tests/fixtures/` 用于状态单元测试，不进入公开预览或 Android 资源。`check-demo.mjs` 核对单 HTML、准确 CSP 哈希、无网络客户端及无模拟成功代码。

会议映射、桥接合同与本轮实际检查见 `docs/verification/meeting-vue-app.md`。
