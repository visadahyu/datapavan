---
title: "Signal、WhatsApp：同一个群里，各人看到的可能不同"
date: 2026-12-27
categories: ["flaws"]
params:
  source: "40C3 演讲（media.ccc.de）"
  link: "https://media.ccc.de/v/40c3-2718-end-to-end-encryption-is-not-the-end-of-the-story-security-and-privacy-issues-in-signal-whatsapp-co"
  source2: "Gegenhuber et al. (USENIX Security 2026)"
  link2: "https://arxiv.org/abs/2607.27510"
  what: "在 Signal、WhatsApp、iMessage 和 Threema 的群聊中，使用改装版应用的成员可以让其他成员看到不同的消息或不同的投票结果，而应用不会对此明确示警。奥地利的研究人员在 7 月的一篇论文中描述了这一点，并于 12 月 27 日在汉堡举行的 40C3 大会上再次演示。加密没有被攻破，外人也无法借此读到聊天内容。四家厂商都确认收到了这些发现。据演讲介绍，WhatsApp 和 Threema 修复了各自应用中的一些问题，但没有一家改变问题背后的设计。"
  why: "端到端加密保护消息内容不被外人看到，但并不保证群里每个人收到的是同一条消息。人们在这样的群里约定见面、投票和作决定，并以为自己看到的就是其他所有人看到的。危险不仅来自不诚实的成员：控制了某个成员设备的人也能做同样的事。"
  disputed: "这是不是一个需要修复的缺陷，厂商与研究人员看法不同。据演讲介绍，苹果说这是按设计运行，Signal 说暂时不会修复，不过在重做群组功能时可能会有改动。没有任何来源报告说，在研究人员自己的测试和演示之外，有群组被人以这种方式欺骗。"
---

## 背景

Signal、WhatsApp、iMessage 和 Threema 的群聊都采用端到端加密。研究人员说，专家们自 2009 年起就知道，这种加密本身并不能确保所有成员看到同样的对话。此后，群组越来越大，还增加了投票功能：iMessage 和 Signal 在四者中最晚，到 2025 年才有。

## 事件经过

**论文。** 来自 IT:U、维也纳大学和 SBA Research 的研究人员于 2026 年 2 月 6 日向四家厂商报告了这些发现，并于 7 月公布。在由他们自己的账户组成的群里，一名使用改装版应用的成员给一些人发一条消息，给另一些人发另一条，或者干脆不发给某个人。其他人使用的是官方应用，这些应用没有显示明确的警告。

**投票。** 发起投票的人可以向部分成员提出不同的问题，在其中一些应用里还可以调换选项的顺序。这样，选票就会算到投票者并不想选的内容上。在 Threema 上，发起者还可以在结束投票时发出虚假的结果。

**演讲。** 在 40C3 上，200 多名听众加入了 Signal 上的一个测试群。heise online 报道说，不同的参与者在同一条消息里看到了不同的内容。

**厂商 7 月的答复，** 据论文所述：WhatsApp 的母公司 Meta 支付了 1000 美元的奖金，并计划修复自家应用中的一些问题。Threema 也有同样的计划，但近期不会改变设计。苹果当时没有改动的计划。Signal 说，视图一致目前不是它明确的安全目标，但它对群聊的重新设计可能会使它更接近这一点。

**12 月，** 据演讲介绍，WhatsApp 和 Threema 已修复各自应用中的一些问题，但不会改变设计。苹果称这种行为是有意为之。Signal 的答复是“won't fix, yet”，即暂不修复；研究人员仍在与它联系。

**此前的研究。** 同一团队曾表明，任何知道电话号码的人都可以在 Signal 或 WhatsApp 用户毫无察觉的情况下向其发送静默探测。这会暴露手机何时在线，以及此人使用多少台设备。据演讲和 heise online 称，这种方法至今仍然有效。该团队还曾通过逐个尝试电话号码，统计出 35 亿个 WhatsApp 账户；此后 WhatsApp 限制了这类查询。

## 受影响的人群

在这四款即时通讯应用中任何一款里参加群聊的人。攻击者必须是群成员，或者控制着某个成员的设备。研究人员说，这在大群中尤其重要，人们往往通过链接加入这样的群，而且并非每个成员都值得信任。

## 个人可以做什么

能做的不多：各来源都没有提到可以防止这种情况的设置。剩下的就是谨慎。

- 遇到重要的投票或决定，用别的方式，当面或打电话，问问其他人看到了什么：问题、选项和结果。
- 不要把群聊里的投票当作群体作出了什么决定的证明。
- 别人在链接下面表示赞同，说明不了多少问题。在论文的例子里，他们回应的是另一个无害的链接。

研究人员并没有劝人不要使用加密通讯应用。演讲的介绍称加密是件好事，只是并非故事的全部。

## 存在争议或尚不清楚之处

heise online 对厂商答复的说法略有不同：在它的报道中，WhatsApp 和 Signal 修复了个别错误，而苹果和 Threema 只是记下了这些发现。上文依照的是研究人员自己的说法。

论文提出了一些改动，Signal 和 WhatsApp 可以借此至少向用户示警。据演讲介绍，目前没有一项被采纳。是否有人对真实的群组用过这种方法，各来源没有说明。研究人员说，日志文件里可能留有痕迹，但很少有人去查看。

## 来源

- Aljosha Judmayer 和 Gabriel Gegenhuber，[End-to-End Encryption is not the End of the Story: Security and Privacy Issues in Signal, WhatsApp & Co.](https://media.ccc.de/v/40c3-2718-end-to-end-encryption-is-not-the-end-of-the-story-security-and-privacy-issues-in-signal-whatsapp-co)，40C3 演讲，2026 年 12 月 27 日。
- Gabriel K. Gegenhuber 等，[Send and Pretend: Exploiting Transcript Consistency Issues in End-to-End Encrypted Group Chats](https://arxiv.org/abs/2607.27510)，2026 年 7 月 29 日，附[全文](https://arxiv.org/html/2607.27510)。
- USENIX Security 2026，[论文页面](https://www.usenix.org/conference/usenixsecurity26/presentation/gegenhuber)，2026 年 8 月。
- heise online，[40C3: Why encrypted group chats offer a false sense of security](https://www.heise.de/en/news/40C3-Why-encrypted-group-chats-offer-a-false-sense-of-security-11572190.html)，2026 年 12 月 28 日。
