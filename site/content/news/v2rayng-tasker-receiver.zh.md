---
title: "v2rayNG 的代码仍让手机上的任何应用都能停止或启动它的 VPN，其开发者此前拒绝了一项修复提议"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  head: "v2rayNG 的代码让手机上任何应用都能停止其 VPN"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md"
  source2: "GitHub 上的 v2rayNG"
  link2: "https://github.com/2dust/v2rayNG/pull/6206"
  what: "v2rayNG 为自动化应用 Tasker 准备的接收器对手机上的所有应用开放，且不要求任何权限，因此按其代码，任何已安装的应用都能关闭或开启 v2rayNG 的 VPN。Datapavan 于 12 月 19 日阅读了开发者公开的源代码：最新代码，即 12 月 18 日的 2.4.7 预发布版，以及最新正式版 2.3.15，都仍然保留着它。一个本可让用户选择哪些应用能控制它的拉取请求于 9 月提出，并于 11 月 28 日未经合并即被关闭。"
  why: "如果其他应用关闭了 VPN，您的应用就会在没有 VPN 的情况下联网，除非开启了 Android 的“屏蔽未使用 VPN 的所有连接”。用户能做的是为 v2rayNG 开启“始终开启的 VPN”和这一设置，并且只从可信来源安装应用。这一影响是从代码中读出的，并未在手机上测试。"
  disputed: "开发者 2dust 在 9 月回复说，这一改动会增加不必要的限制，使用自动化的用户很少，而不了解它的用户将无法使用。拉取请求的作者援引一份未披露来源的保密报告称，俄罗斯有两款与政府相关的应用已经在使用停止命令；Datapavan 没有看到相关证据。"
---

## 背景

v2rayNG 由开发者 2dust 开发，是一款支持 Xray 和 v2fly 内核的开源 Android 版 V2Ray 客户端，发布在 GitHub 上。与许多应用一样，它可以通过 Tasker 等自动化应用、借助一个“接收器”来控制：接收器是应用中接收其他应用所发消息（称为广播，broadcast）的部分。Android 允许应用把这种接收器声明为对所有应用开放，或要求一项权限，以便只有选定的应用才能使用它。

## 事件经过

2026 年 9 月 7 日，一名贡献者在 v2rayNG 的代码库中提交了第 6206 号拉取请求。其中称，导出的 Locale/Tasker 接收器会在未经授权的情况下接受其他已安装应用发来的启动和停止命令，因此一个无关的应用就能停止用户的 VPN；该请求提议增加一项默认关闭的设置，用来选择哪些自动化应用可以控制 v2rayNG。9 月 11 日，2dust 用中文作了回复；按本项目的理解，其大意是：感谢，但虽然这一改动是出于安全考虑，它增加了一项并不需要的人为限制；使用自动化功能的用户很少，而这一改动会让不理解它的用户无法使用自动化功能。2026 年 11 月 28 日，2dust 未经合并关闭了该拉取请求。

由于这一缺陷连同开发者的回复已经公开，根据本项目的规则（ADR 0064），无需私下报告。2026 年 12 月 19 日，Datapavan 通过 GitHub 的 API 阅读了开发者公开的源代码：最新代码，即 12 月 18 日的 c149b06 提交、2.4.7 预发布版，以及最新正式版，即 2026 年 11 月 1 日的 2.3.15。发现如下：

- 应用清单把接收器 com.v2ray.ang.receiver.TaskerReceiver 声明为已导出，供 Locale/Tasker 插件操作使用，且不需要任何权限。
- 该接收器会从广播中读取一个开关和一个配置。开关关闭时，它会停止 v2rayNG 的服务；开关打开时，它会启动选定的配置，或启动以其标识符指定的另一个已保存配置。它不检查广播是谁发送的。
- 2.3.15 版以同样方式声明它；本项目在 11 月也读过 2.3.14 版随附的清单，结果相同。

因此，按代码来看，手机上安装的任何应用，即使自身没有任何权限，也可以发送这条广播，从而关闭或开启 v2rayNG 的 VPN。这是在源代码中读到的，并未在手机上实际尝试。

## 受影响的人群

在所阅读版本中使用 v2rayNG 的 Android 用户，可能还包括带有同一接收器、但未经检查的衍生版本。如果其他应用关闭了 VPN，用户的应用随后就会直接联网，不经过 VPN，除非 Android 的“屏蔽未使用 VPN 的所有连接”设置阻止了它们。其他应用也可能启动 VPN，或者在知道另一个已保存配置的标识符时，把 VPN 切换到该配置。

## 个人可以做什么

本项目的发现页面建议：在 Android 的 VPN 设置中（在许多手机上依次为网络、VPN、v2rayNG 旁边的齿轮图标；位置因厂商而异），开启“始终开启的 VPN”和“屏蔽未使用 VPN 的所有连接”，Android 设计这两项设置，就是为了让应用在没有 VPN 时无法联网；留意 VPN 的钥匙图标和 v2rayNG 的通知，因为它们消失就意味着 VPN 已关闭；只从您信任的来源安装应用。v2rayNG 以这种方式被停止时，屏蔽设置是否仍然有效，尚未测试。

## 存在争议或尚不清楚之处

如上所述，开发者认为这一限制并不需要。拉取请求的作者写道，一份来源未披露的保密报告称，俄罗斯有两款与政府相关的应用已经在检测 v2rayNG 并向其发送停止命令；拉取请求本身则表示，其复现展示的是机制，而不是谁在使用它。Datapavan 没有看到这种使用的证据。未经核查的方面：在手机上的实际效果；在 Android 12 及更高版本上从后台“启动”是否有效；以及 v2rayNG 的衍生版本。另一份关于另一个已导出组件的报告，即第 6231 号问题，已于 2026 年 12 月 7 日以“不予计划”关闭。

## 来源

- Datapavan，[v2rayNG: in its source, any app on the phone can stop or start its VPN through its Tasker receiver](https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md)，2026 年 12 月 19 日。
- GitHub 上的 v2rayNG，[拉取请求 #6206：Add per-app access control for remote automation](https://github.com/2dust/v2rayNG/pull/6206)，2026 年 9 月 7 日提出，2026 年 11 月 28 日关闭。
- GitHub 上的 v2rayNG，[c149b06 提交中的接收器代码](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/receiver/TaskerReceiver.kt#L21-L41)和[其在清单中的声明](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/AndroidManifest.xml#L393-L401)。
- Datapavan，[ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md)，2026 年 12 月 19 日。
