## 变更摘要

- 修改内容：
- 修改原因：
- 影响模块（客户端 / 核心程序 / KernelSU 模块 / 永久 Root 资产 / PC 脚本 / 文档）：

## 提交前自检

- [ ] 本地执行 `python3 tools/check_repo.py` 无错误或警告
- [ ] 本地执行 `python3 tools/make_release_zip.py --tag v0.0.0-test --out /tmp/dist-test` 打包正常
- [ ] 已完成实机验证（请注明固件版本与测试结果；若仅修改文档或缺少测试设备请说明原因）
- [ ] 未包含临时调试产物或禁止再分发的第三方文件

## 编码与同步约定

- PowerShell 脚本（`*.ps1`）须保持 UTF-8 with BOM 及 CRLF 换行；设备端 Shell 脚本（`*.sh`）与 Markdown 文档须保持 UTF-8（无 BOM）及 LF 换行。
- 如修改 `kit/ksu/noh_softreboot_log.sh`，请同步更新 `kit/9-收集日志.ps1` 中的内嵌副本并重新打包客户端资产。
