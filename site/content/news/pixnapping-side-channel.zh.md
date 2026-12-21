---
title: "Pixnapping：没有任何权限的 Android 应用可能读取其他应用的屏幕内容"
date: 2025-10-13
categories: ["flaws"]
params:
  source: "Pixnapping researchers"
  link: "https://www.pixnapping.com/"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/new-android-pixnapping-attack-steals-mfa-codes-pixel-by-pixel/"
  what: "大学研究人员展示了在 Pixel 6 至 9 和 Galaxy S25 手机上，没有任何权限的恶意应用可以逐像素还原其他应用显示的内容，包括双重验证码。Google 2025 年 9 月的补丁被绕过，进一步的修复已在计划中。"
  why: "它不需要任何权限，所以权限列表不会暴露它。研究人员称，他们不知道实际攻击中是否使用了它。"
  disputed: "据研究人员介绍，Google 对 The Register 表示，将在 2025 年 12 月的 Android 安全公告中发布一个额外补丁。目前尚不清楚真实攻击是否使用了这种技术。"
---

## 背景

在 Android 上，除非用户允许（例如授予屏幕录制权限），一个应用不应看到其他应用在屏幕上显示的内容。侧信道是一种获取秘密的间接方法，例如测量某项操作耗时多久。Pixnapping 背后的研究人员此前发现过 GPU.zip，这是图形硬件中的一个侧信道，会泄露正在绘制的内容的信息。

## 事件经过

来自加州大学伯克利分校、华盛顿大学、加州大学圣迭戈分校和卡内基梅隆大学的研究人员于 2025 年 10 月 13 日公布了 Pixnapping，并为当月举行的 ACM 计算机与通信安全会议（ACM Conference on Computer and Communications Security）提交了论文。这是一类攻击，可以让恶意 Android 应用秘密读取其他应用或网站显示的内容。

恶意应用会打开目标应用（例如 Google Authenticator），使其内容被绘制出来；在选定的像素上叠加半透明窗口，并对其使用 Android 的窗口模糊功能；再通过 GPU.zip 侧信道测量绘制时间，逐个推断每个像素的颜色。随后，对恢复出的像素进行文字识别，就能重建内容，就好像该应用截取了一张它本不应截取的屏幕截图。研究人员的论文给出的泄露速率为每秒 0.6 至 2.1 个像素，足以在 30 秒内窃取 Google Authenticator 的双重验证码，同时对用户隐藏攻击。研究人员从浏览器中的 Gmail 和 Google 账户，以及 Signal、Google Authenticator、Venmo 和 Google 地图中恢复出了数据。

研究人员于 2025 年 2 月 24 日通知了 Google。Google 将该漏洞评为高危，并为其分配了 CVE-2025-48561。其在 2025 年 9 月 Android 安全公告中发布的补丁限制了一个应用可以模糊的 Activity 数量，但研究人员找到了绕过方法，Google 同样将其评为高危。一位 Google 发言人对 The Register 表示，9 月的补丁“部分缓解”了这一问题，另一个补丁将在 2025 年 12 月的公告中推出。另外，研究人员还发现了一种让应用得知手机上装有哪些其他应用的方法，Google 将其评为低危，并以“Won't fix (Infeasible)”关闭。

## 受影响的人群

研究人员在运行 Android 13 至 16 的 Google Pixel 6、7、8 和 9 以及三星 Galaxy S25 上演示了这种攻击。他们尚未确认其他厂商的设备是否受影响，但表示攻击所依赖的机制通常在所有 Android 设备上都可用。任何应用都能实施这种攻击，即使是没有任何权限的应用。目标应用屏幕上可见的任何内容都可能被窃取；已存储但从不显示的秘密则不会被窃取。

## 个人可以做什么

研究人员给用户的建议是，Android 安全补丁一推出就立即安装。他们不知道应用开发者有什么办法可以保护其用户。

## 存在争议或尚不清楚之处

Pixnapping 是否被用于真实攻击尚不清楚；Google 对 The Register 表示，没有看到在野外被利用的证据。截至 2025 年 10 月，还没有任何图形芯片厂商承诺修复 GPU.zip 侧信道。其中一名研究人员对 The Register 表示，Google 仍在开发完整的修复，研究人员不清楚其进展。为撰写本文而查阅的 Google 2025 年 12 月 Android 安全公告中没有提到 CVE-2025-48561，因此所查阅的来源无法表明后续修复以什么编号发布，也无法表明它是否堵住了这种攻击。

## 来源

- Pixnapping 研究人员，[Pixnapping Attack](https://www.pixnapping.com/)，最后更新于 2025 年 10 月 13 日。
- Alan Wang 等，[Pixnapping: Bringing Pixel Stealing out of the Stone Age](https://www.pixnapping.com/pixnapping.pdf)，研究人员为 ACM CCS 2025 撰写的论文。
- BleepingComputer，[关于 Pixnapping 攻击的报道](https://www.bleepingcomputer.com/news/security/new-android-pixnapping-attack-steals-mfa-codes-pixel-by-pixel/)，2025 年 10 月。
- The Register，[Android Pixnapping attack can capture app data like 2FA info](https://www.theregister.com/2025/10/13/android_pixnapping_attack_captures_2fa_codes/)，2025 年 10 月 13 日。
- Android，[Android Security Bulletin, December 2025](https://source.android.com/docs/security/bulletin/2025-12-01)，2025 年 12 月 1 日发布。
