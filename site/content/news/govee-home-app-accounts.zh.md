---
title: "Govee Home 应用：一把密钥可打开任何账户"
date: 2026-12-17
categories: ["data", "flaws"]
params:
  source: "Sammy Azdoufal"
  link: "https://github.com/xn0tsa/make-yourself-at-home"
  source2: "The Verge"
  link2: "https://www.theverge.com/tech/1057665/govee-hack-fix-15-million-accounts-remote-control-shenzhen-intellirocks"
  what: "研究员 Sammy Azdoufal 于 12 月 17 日报告称，Govee Home（用于 Govee 智能灯具和家电的 Android 应用）的每一份副本都带有同一把秘密密钥，陌生人凭它就能以任何用户的身份行事。他统计出 1480 万个账户和 3760 万台设备，其中包括取暖器和电水壶，还有 399,025 个账户所存储的住宅坐标。此外，用于重置密码的四位数验证码可以无限次猜测。根据 CVE 记录，Govee 分别于 11 月 5 日和 16 日在其服务器上堵住了这两个漏洞，并称没有发现遭到滥用的证据。"
  why: "应用在每个人手里，因此每份副本都相同的秘密算不上秘密。它背后不只是灯：Azdoufal 说，一个在日落时开灯的定时功能存储了住宅的位置，精度约为一米。修复这两个漏洞的并不是更新应用，因为修复是在服务器上完成的。它也无法消除陌生人此前可能在账户中留下的东西，例如对某台设备的共享访问权限。"
  disputed: "这些数字出自研究员本人。他写道，Govee 的跟踪表在 12 月 14 日将所有发现都列为已解决，其中两项修复由他亲自测试过。Govee 则告诉 The Verge，其余发现的处理仍在进行，修复预计到 2027 年第一季度末全部到位。"
---

## 背景

Govee 是中国公司 Shenzhen Intellirocks 旗下的品牌。它销售智能灯具，并以 GoveeLife 之名销售取暖器、电水壶和加湿器等电器。所有这些都由同一款应用通过同一项云服务控制。

用户登录时，服务器会给应用一张签过名的通行证，称为令牌，此后应用每次发出请求都会出示它。只有当生成签名的密钥留在服务器上时，签名才能证明什么。

## 事件经过

**密钥。** Azdoufal 在应用内部找到了签名密钥，所有用户都是同一把。他写道，凭借它，任何人都可以为任意账户制作有效的通行证，读取其设备名称、Wi-Fi 网络和房间布局，并控制设备。

**重置验证码。** 要重置密码，应用会要求输入通过电子邮件发送的四位数验证码。Azdoufal 在自己的账户上输入了 9,801 个错误的验证码，从未被锁定。只要知道某人的电子邮件地址，就可以尝试。

**测试。** The Verge 的两位记者同意让他在他们的设备上尝试。他从西班牙在其中一家的灯上写出文字，打开了一只空的电水壶，并通过装在花园水龙头上的定时器放水。The Verge 说，他们的设备被共享给他的账户时，两人没有收到任何消息。

他于 10 月 3 日首次致信 Govee，并于 11 月 2 日发送了完整报告。伪造的通行证从 11 月 5 日起失效。Govee 向他支付了 26,900 美元的奖金。

## 受影响的人群

拥有 Govee Home 账户的人。CVE 记录列出的是 7.6.21 及之前版本的 Android 应用，但称可以为任何账户伪造会话。

据 Azdoufal 统计，这些设备包括 797 万只智能灯泡、155 万个智能插座、282,680 台取暖器和 82,550 只电水壶。

## 个人可以做什么

上述两项修复无需安装任何东西。Azdoufal 建议设备的主人检查可能遗留下来的内容：

- 打开每台设备的共享设置，移除任何不认识的账户。共享意味着可以控制设备。
- 删除并非自己创建的自动化和场景。
- 如果不使用 Alexa、Google 和 IFTTT，解除与它们的关联。
- 为 Govee 账户使用一个不在别处使用的电子邮件地址。
- 如果有 Govee 浇水定时器，检查它的时间表以及共享对象。
- 无人在场时，不要让 GoveeLife 电水壶处于空壶、插电并联网的状态。出门前拔掉插头。

Malwarebytes 还建议为该账户使用单独的密码，并在定时功能无需精确位置也能运作的情况下，为智能家居应用关闭精确位置。

## 存在争议或尚不清楚之处

为了衡量规模，Azdoufal 扫描了整个账户目录。他说自己放慢了速度，而且不是为了使用这些数据。Govee 称，没有发现漏洞遭到利用或客户数据被未经授权访问的证据。它把应用中的密钥称为其开发流程中的疏忽。

电水壶的问题尚无定论。在 Azdoufal 的测试中，一只空壶在 18 次中有 8 次通电超过 90 秒，直到他将其关闭。Govee 未能复现这一结果，并有另一种解释，他也没有排除这种可能。他写道，自 11 月 19 日起，Govee 限制了反复远程开启，并把电水壶干烧后的锁定时间从 30 秒延长到一小时。

## 来源

- Sammy Azdoufal，[Make Yourself At Home](https://github.com/xn0tsa/make-yourself-at-home)，2026 年 12 月 17 日，附[发现清单](https://github.com/xn0tsa/make-yourself-at-home/blob/main/FINDINGS.md)。
- The Verge，[Your Govee smart Christmas lights could have given a hacker your home address](https://www.theverge.com/tech/1057665/govee-hack-fix-15-million-accounts-remote-control-shenzhen-intellirocks)，2026 年 12 月 17 日。
- NVD，[CVE-2026-127225](https://nvd.nist.gov/vuln/detail/CVE-2026-127225)，2026 年 12 月 17 日。
- NVD，[CVE-2026-127226](https://nvd.nist.gov/vuln/detail/CVE-2026-127226)，2026 年 12 月 17 日。
- Malwarebytes，[A not-so-secret key exposed every Govee smart device on the planet](https://www.malwarebytes.com/blog/bugs/2026/12/a-not-so-secret-key-exposed-every-govee-smart-device-on-the-planet)，2026 年 12 月 18 日。
