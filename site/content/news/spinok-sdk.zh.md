---
title: "在下载量达 4.21 亿次的应用中发现带有间谍软件功能的 SpinOk SDK"
date: 2023-05-29
categories: ["data", "malware"]
params:
  source: "Doctor Web"
  link: "https://news.drweb.com/show/?i=14705"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/android-apps-with-spyware-installed-421-million-times-from-google-play/"
  what: "Doctor Web 在 101 款 Google Play 应用中发现了一个营销 SDK，它可以列出并上传文件，还可以读取或替换剪贴板内容。Doctor Web 称后来的版本去掉了这些功能。BleepingComputer 报道称，名单中下载量最高的 10 款应用除一款外都已被移除。"
  why: "开发者为广告加入的代码可能接触到您的文件和剪贴板，而应用本身不会显示任何迹象。"
  disputed: "目前尚不清楚应用发布者是否知道该 SDK 的行为。4.21 亿这一数字是所有应用的合计，其中一些应用只有特定版本才含有该模块。"
---

## 背景

应用开发者经常为了功能或收入，在自己的应用中加入其他公司的软件开发工具包（SDK）。这类代码以所在应用的相同权限运行，用户通常看不到它。SpinOk 是作为营销 SDK 提供的，旨在通过小游戏、任务以及承诺的奖品和抽奖来保持用户对应用的兴趣。

## 事件经过

2023 年 5 月 29 日，杀毒软件公司 Doctor Web 报告说，它在这个 SDK 中发现了间谍软件功能，并将其命名为 Android.Spy.SpinOk。该模块启动时会联系其服务器，并发送大量设备技术信息，包括可帮助它识别模拟器、从而改变行为以避开研究人员的传感器数据；出于同样的原因，它会忽略设备的代理设置。服务器返回网址，模块打开这些网址来显示广告横幅。

该模块还赋予这些广告页面中的 JavaScript 代码额外的能力：列出选定文件夹中的文件，检查某个文件或文件夹是否存在，从设备上获取文件，以及复制或替换剪贴板中的内容。Doctor Web 解释说，这使模块的运营者只要在广告页面中加入相应代码，就能获取机密信息和文件，例如宿主应用可以访问的文件。

Doctor Web 在 Google Play 上的 101 款应用中发现了该模块及其若干变种，这些应用的总下载量至少为 421,290,300 次，并通知了 Google。下载量最大的包括 Noizz 和 Zapya，各自至少有 1 亿次安装，以及 VFly、MVBit 和 Biugo，各自至少有 5000 万次安装。在 Zapya 中，该模块只存在于 6.3.3 至 6.4 版本，当前的 6.4.1 版中没有。SecurityWeek 报道，Google 已下架其中部分应用。

2023 年 9 月 15 日，Doctor Web 补充说，SpinOk 曾与其联系，以审查导致被检出的那些功能，随后 SpinOk 发布了不含间谍软件功能的 2.4.2 版模块。

## 受影响的人群

从 Google Play 安装了带有该模块的应用的 Android 用户。Doctor Web 表示，在其报告发布时，有些应用仍带有该模块，有些只在特定版本中带有，还有些已从 Google Play 下架。其报告中附有全部 101 款应用的完整列表链接。

## 个人可以做什么

来源没有给出具体步骤。Doctor Web 的完整列表显示了哪些应用带有该模块，有些还注明了具体版本，例如 Zapya 的 6.3.3 至 6.4 版。

## 存在争议或尚不清楚之处

来源没有说明应用开发者是否知道该 SDK 能做什么。Doctor Web 描述的是该模块能够做什么，而不是其运营者使用这些功能的频率或拿走了什么。4.21 亿这一数字是这些应用的总下载量，而且有些应用只在部分版本中带有该模块，因此它并不是受影响手机的数量。Doctor Web 表示，SpinOk 的 2.4.2 版已不含这些功能。

## 来源

- Doctor Web，[Android apps containing SpinOk module with spyware features installed over 421,000,000 times](https://news.drweb.com/show/?i=14705)，2023 年 5 月 29 日，2023 年 9 月 15 日更新。
- BleepingComputer，[关于 Google Play 上 SpinOk 应用的报道](https://www.bleepingcomputer.com/news/security/android-apps-with-spyware-installed-421-million-times-from-google-play/)，2023 年 5 月。
- SecurityWeek，[Spyware Found in Google Play Apps With Over 420 Million Downloads](https://www.securityweek.com/spyware-found-in-google-play-apps-with-over-420-million-downloads/)，2023 年 5 月 31 日。
