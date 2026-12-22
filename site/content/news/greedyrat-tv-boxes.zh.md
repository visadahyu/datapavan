---
title: "GreedyRat 把廉价 Android 电视盒子变成代理和出租的虚拟手机"
date: 2026-11-30
categories: ["malware"]
params:
  source: "XLab, Qianxin"
  link: "https://blog.xlab.qianxin.com/greedyrat-turns-android-tv-boxes-into-a-money-printing-cloud-phone-farm-proxyjacking-empire/"
  source2: "Security Affairs"
  link2: "https://securityaffairs.com/204483/malware/greedyrat-malware-uses-android-tv-boxes-for-proxy-fraud-and-cloud-phone-farms.html"
  what: "奇安信 XLab 报告了一个僵尸网络：它在每台受感染的 Android 电视盒子上通过平均 6 到 8 个带宽共享服务出售带宽，并在其上运行供出租的虚拟手机。运营者的一个账户在 9 月 28 日显示有超过 45 万台活跃设备，几乎都使用家庭网络；其 DNS 请求中巴西占比最高。已发现受感染的型号包括 T95MAX、T95N、MXQ PRO、A95X F3 和 HK1 RBOX 盒子以及 hy320 投影仪。"
  why: "感染可能随设备一起到来：一款盒子在固件更新中下载了这一恶意软件，该团伙还出售自己的盒子。"
  disputed: "XLab 尚未复现经固件更新的感染过程，无法确定是厂商服务器被入侵还是厂商参与其中；它表示所列的 MAC 地址前缀并不说明其持有者牵涉在内。设备数量是它的估计。合作机构于 11 月 9 日接管了一个核心域名，但 XLab 警告运营者可通过更新渠道重新取得控制。"
---

## 背景

有些服务会因为人们分享自己的网络连接而付给他们一点“被动收入”；奇安信旗下的威胁研究实验室 XLab 指出，这类服务的业务实际上就是一个住宅代理网络，通过普通家庭网络连接出售访问权限。代理劫持（proxyjacking）是指在未经机主许可的情况下在设备上使用这类服务。连接电视使用的低价 Android 电视盒子，是僵尸网络的常见目标。

## 事件经过

2026 年 7 月 14 日，XLab 捕获了一个名为“daemon12138”的可疑程序。它被证实是一种针对 Android 电视盒子的新型僵尸网络，XLab 将其命名为 GreedyRat，因为它会在每台受感染设备中塞进六到八个带宽共享工具包，这些工具包来自 XLab 发现的 15 种不同工具包，其中包括 Pawns 和 Repocket。XLab 于 2026 年 11 月 30 日发布了报告。

GreedyRat 通过多种方式牟利：在机主不知情的情况下，通过上述服务出售盒子的带宽；直接向客户出售住宅代理和“云手机”；以及点击广告。云手机是它在受感染盒子内用 QEMU 或 Docker 运行的虚拟 Android 手机，用于虚假互动、批量养号和金融诈骗等活动。XLab 表示，这是首次发现建立在大量真实受入侵设备之上的云手机农场。其样本还支持 DDoS 攻击。该团伙经营着自己的 Android 盒子销售平台，宣传语是“我们的盒子帮你赚钱”，这让它能够预装恶意软件。

XLab 发现的最早样本来自 2023 年 8 月；有一个命令域名自 2022 年 11 月起就有解析记录。通过这些服务的账户统计，它在 2026 年 9 月 28 日仅从一个账户就统计到超过 450,000 台活跃的受感染设备，其中 97.9% 使用住宅网络连接，并收集到超过 660,000 个设备网络（MAC）地址。据 XLab 称，2026 年 11 月 9 日，合作机构接管了核心域名 aibigdatausa，运营者暂时失去了控制。

## 受影响的人群

Android 电视盒子的用户。XLab 确认 T95MAX、T95N、MXQ PRO、A95X F3 和 HK1 RBOX 盒子以及搭载 TXCZ 固件的 hy320 投影仪存在感染。2025 年，XDA 论坛上的一位用户发现，一台 A95X F3 Air 盒子自动下载了一个固件更新 A95X_F3_AIR_M-9.0.0-202502281521，其中含有该恶意软件。按 DNS 请求统计，感染最多的国家依次是巴西（19.4%）、南非、哥伦比亚、委内瑞拉、阿根廷、西班牙、美国、厄瓜多尔、乌兹别克斯坦和智利；按所用带宽计算，美国排名第一。

## 个人可以做什么

XLab 建议 Android 盒子的用户检查自己设备的 MAC 地址是否以它在 83.4% 受感染设备中发现的四个前缀之一开头：c4:2a:fe、cc:f3:05、00:1a:79 或 68:1d:ef。如果是，而且盒子经常无明显原因地卡顿，它建议提高警惕，并利用其报告中的技术细节作进一步检查。Security Affairs 指出，设备在购买前就可能已被感染。

## 存在争议或尚不清楚之处

XLab 没有复现通过固件更新进行的感染，因此无法说明是厂商的更新服务器遭到入侵，还是厂商本身在运营 GreedyRat。它强调，这些 MAC 地址前缀并不意味着注册它们的公司牵涉其中，因为代工生产和贴牌销售在盒子行业很常见。450,000 这个数字只来自一个账户；XLab 保守地称该僵尸网络每天有超过 100,000 台活跃设备。它警告说，尽管核心域名已被接管，运营者仍可通过盒子的更新渠道推送新样本并重新取得控制，而且主流安全产品对 GreedyRat 样本的检出能力很差。

## 来源

- XLab, Qianxin，[Greedyrat Turns Android TV Boxes Into a Money-Printing Cloud Phone Farm & Proxyjacking Empire](https://blog.xlab.qianxin.com/greedyrat-turns-android-tv-boxes-into-a-money-printing-cloud-phone-farm-proxyjacking-empire/)，2026 年 11 月 30 日。
- Security Affairs，[GreedyRat Malware Uses Android TV Boxes for Proxy Fraud and Cloud Phone Farms](https://securityaffairs.com/204483/malware/greedyrat-malware-uses-android-tv-boxes-for-proxy-fraud-and-cloud-phone-farms.html)，2026 年 12 月 2 日。
