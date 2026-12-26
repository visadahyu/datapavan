---
title: "WhatsApp 将从 1 月起在 iOS 版本存在漏洞的 iPhone 上停止运行"
date: 2026-12-16
categories: ["flaws", "malware"]
params:
  source: "WhatsApp Help Center"
  link: "https://faq.whatsapp.com/239772381906374/?cms_platform=iphone&lang=en"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/whatsapp-blocks-logins-on-iphones-running-older-ios-versions/"
  what: "WhatsApp 帮助中心一个于 2026 年 12 月更新的页面称，从 1 月起，WhatsApp 将在运行易受攻击的 iOS 版本的 iPhone 上停止运行，直到更新 iOS 为止。WhatsApp 的安全团队发现有恶意软件感染使用旧版 iOS 的 iPhone，而且只要访问受感染的网站就会中招。对于账户有被入侵迹象的人，WhatsApp 已经在将其退出登录，并在应用内向其他人发出警告。更新 WhatsApp 解决不了这个问题，因为漏洞在 iOS 中。"
  why: "WhatsApp 称，攻击者可以控制受感染手机上的任何应用，因此危险不限于 WhatsApp。解决办法是安装苹果的更新，就连 iPhone 6s 这样的旧机型也有更新可用。请先备份，也不要为了腾出空间而删除 WhatsApp：聊天记录可能会丢失。"
  disputed: "WhatsApp 的页面没有说明它认为哪些 iOS 版本易受攻击、有多少人遭到攻击，以及幕后是谁。页面没有给出 1 月的具体日期，只标有“Updated December 2026”（更新于 2026 年 12 月）；目前找到的最早引用 1 月这句话的文字，是一篇 12 月 16 日的指南。关注 WhatsApp 的网站 WABetaInfo 列出了版本；WhatsApp 的页面没有这样的清单。"
---

## 背景

Coruna 和 DarkSword 这两款现成的攻击工具包通过网页攻击 iPhone。Coruna 适用于 iOS 13.0 至 17.2.1，DarkSword 适用于 iOS 18.4 至 18.7。WhatsApp 的页面没有点名任何工具包，但 The Hacker News 报道称，WhatsApp 的一位发言人表示这两款是主要的担忧所在。

Telegram 创始人帕维尔·杜罗夫曾在 11 月 27 日发出类似警告：只要打开一个网站就可能被黑。他说，Telegram 正在向使用旧版 iOS 的用户发送这一警告。

## 事件经过

2026 年 11 月 30 日，WhatsApp 负责人 Kunal Shah 请 iPhone 用户更新 iOS。帮助中心当时写道，所有使用易受攻击版本的人都必须“over the coming weeks”（在未来几周内）更新。现在页面写的是“From January”（从 1 月起）：在易受攻击的版本上，WhatsApp 将停止运行，直到完成更新。面临直接风险的账户可能会更早被退出登录，新账户也需要安全的 iOS 版本。

据 WABetaInfo 报道，应用内的警告显示在“聊天”标签页的顶部。

## 受影响的人群

未更新 iOS 的 iPhone。WABetaInfo 列出的易受攻击版本为：iOS 15 至 15.8.6、16.0 至 16.7.14、17 至 17.4.4，以及 18.4 至 18.7.6。

2026 年 12 月 25 日查阅时，苹果清单上的最新版本为：

- iOS 27.3.1，适用于 iPhone 11 及后续机型；
- iOS 18.7.13，适用于 iPhone XS、XS Max 和 XR；
- iOS 16.7.16，适用于 iPhone 8、8 Plus 和 X；
- iOS 15.8.8，适用于 iPhone 6s、iPhone 7 和第一代 iPhone SE。

据 Digital Boom 的一篇指南称，iPhone 6 或更早的机型已无法运行 WhatsApp，因为该应用需要 iOS 15.5 或更高版本。

## 个人可以做什么

- 先备份。苹果建议在更新前将设备备份到 iCloud 或电脑。WhatsApp 自己也能备份聊天：“设置”>“聊天”>“聊天备份”>“立即备份”。不过，如果要把聊天备份到 iCloud，WhatsApp 的页面把最新版 iOS 列为条件之一。
- 在 iPhone 上打开“设置”>“通用”>“软件更新”，安装所提供的更新。Digital Boom 提醒，不要点按聊天、短信或电子邮件中的“iOS 更新”链接。
- 如果空间不足，请在“设置”>“通用”>“iPhone 存储空间”中查看，并移除不再需要的应用、照片或视频。WhatsApp 说，不要删除 WhatsApp 或其数据，因为聊天记录可能会丢失。也可以用电脑更新 iPhone。
- 如果暂时无法安装更新，苹果建议使用“锁定模式”（如果该 iPhone 支持）。苹果 2026 年 4 月的页面称，即使软件较旧，它也能防范当时所报告的网页攻击，但仍应尽快更新 iOS。WhatsApp 的页面没有说开启它就能让应用继续运行。
- 在 WhatsApp 中，检查已关联的设备，并开启两步验证。

## 存在争议或尚不清楚之处

WhatsApp 没有指明是哪个漏洞，只说它在 iOS 中，而不在 WhatsApp 中。页面只写了“January”，没有写年份；2027 年 1 月是根据页面上的“Updated December 2026”推断出来的。

WABetaInfo 给出的版本范围是它自己的清单，与研究人员为这两款工具包给出的范围并不相同。WABetaInfo 说，如果已安装最新的 iOS 而警告仍在，苹果可能已不再为该 iPhone 提供安全更新。

## 来源

- WhatsApp Help Center，[How to protect your account from malware](https://faq.whatsapp.com/239772381906374/?cms_platform=iphone&lang=en)，2026 年 12 月更新，2026 年 12 月 25 日查阅。
- BleepingComputer，[WhatsApp blocks logins on iPhones running older iOS versions](https://www.bleepingcomputer.com/news/security/whatsapp-blocks-logins-on-iphones-running-older-ios-versions/)，2026 年 12 月 2 日。
- WhatsApp Help Center，[About prompts to update iOS version on WhatsApp](https://faq.whatsapp.com/2360246068136496/?cms_platform=iphone&lang=en)，2026 年 12 月更新，2026 年 12 月 25 日查阅。
- The Hacker News，[WhatsApp to Force iPhone Users to Update iOS as Website-Based Malware Attacks Spread](https://thehackernews.com/2026/12/whatsapp-to-force-iphone-users-to.html)，2026 年 12 月 1 日。
- WABetaInfo，[WhatsApp sends a security alert for users on older iOS versions](https://wabetainfo.com/whatsapp-sends-a-security-alert-for-users-on-older-ios-versions/)，2026 年 12 月 3 日。
- Apple，[Apple security releases](https://support.apple.com/en-us/100100)，2026 年 12 月 25 日查阅。
- Apple，[Update iOS to protect your iPhone from web attacks](https://support.apple.com/en-us/126776)，2026 年 4 月 14 日。
- Apple，[Update your iPhone or iPad](https://support.apple.com/en-us/118575)，2026 年 12 月 25 日查阅。
- WhatsApp Help Center，[How to back up your chat history](https://faq.whatsapp.com/481135090640375/?cms_platform=iphone&lang=en)，2026 年 12 月 25 日查阅。
- Digital Boom，[WhatsApp Says iOS Update Required: Fix It Before January](https://adigitalboom.com/guides/whatsapp-ios-update-required/)，2026 年 12 月 16 日。
- 帕维尔·杜罗夫，[Telegram 帖子](https://t.me/durov/575)，2026 年 11 月 27 日。
