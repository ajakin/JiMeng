# JiMeng 便签

**把便签，带在身边。**

一款干净好用的 Android 便签应用。数据存在手机本地，可备份、可同步，换手机也不丢。

## 功能

- **写便签** —— 标题 + 正文，支持加粗 / 斜体 / 小标题，误删可撤销（前一步 / 后一步）
- **进得来** —— 导入 Word 文档、粘贴链接自动抓取正文和图片、其他应用一键分享进来
- **出得去** —— 导出 Word / PDF / Markdown
- **找得到** —— 全文搜索，点击结果直达对应段落
- **传得走** —— 局域网互传便签，两台手机面对面同步，不用联网
- **丢不了** —— 一键备份全部便签，每天自动备份；换手机或重装后一键恢复

## 下载

下载页（含 APK 安装包）：https://jimeng-notes-download.app.workbuddy.host/?sharecode=SV75ELYW7O

下载 APK 后，在系统提示中允许"安装未知来源应用"即可。

## 从源码构建

```bash
git clone https://github.com/ajakin/JiMeng.git
cd JiMeng
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

需要 JDK 17 和 Android SDK（compileSdk 34）。

## 数据安全

- 便签数据保存在应用私有目录，**覆盖安装（升级）不会丢失**
- 设置页可一键备份全部便签到 `下载/jimeng/`，每天自动备份一份
- 卸载重装前记得备份，装好后从备份一键恢复

---

*JiMeng，取自网名"羁梦"的拼音。个人学习项目，欢迎提 Issue。*
