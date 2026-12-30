---
title: "Signal, WhatsApp: a group may not all see the same chat"
date: 2026-12-27
categories: ["flaws"]
params:
  source: "40C3 talk (media.ccc.de)"
  link: "https://media.ccc.de/v/40c3-2718-end-to-end-encryption-is-not-the-end-of-the-story-security-and-privacy-issues-in-signal-whatsapp-co"
  source2: "Gegenhuber et al. (USENIX Security 2026)"
  link2: "https://arxiv.org/abs/2607.27510"
  what: "In group chats on Signal, WhatsApp, iMessage and Threema, a member who uses a modified app can show other members different messages or poll results, and the apps do not clearly warn of it. Researchers from Austria described this in a paper in July and showed it again at the 40C3 congress in Hamburg on 27 December. The encryption is not broken, and no outsider can read along this way. All four makers have confirmed that they received the findings. According to the talk, WhatsApp and Threema have fixed some points in their own apps, but nobody has changed the design behind the problem."
  why: "End-to-end encryption protects what a message says from outsiders. It does not promise that everyone in a group receives the same message. People agree on meetings, votes and decisions in such groups and take what they see for what all the others see. The danger is not only a dishonest member: someone who has taken over a member's device can do the same."
  disputed: "Whether this is a flaw to be fixed is where the makers and the researchers differ. According to the talk, Apple says that it works as intended, and Signal says that it will not fix it yet, though changes are possible when it reworks its groups. None of the sources reports a group deceived in this way outside the researchers' own tests and demonstrations."
---

## Background

Signal, WhatsApp, iMessage and Threema all encrypt group chats end to end. Experts have known since 2009 that such encryption does not by itself make sure that all members see the same conversation, the researchers say. Since then groups have grown, and polls have been added: iMessage and Signal, the last of the four, got them in 2025.

## What happened

**The paper.** The researchers, from IT:U, the University of Vienna and SBA Research, reported their findings to the four makers on 6 February 2026 and published them in July. In groups made up of their own accounts, a member with a modified app sent some people one message and others another, or left someone out. The others used the official apps, which showed no clear warning.

**Polls.** Whoever starts a poll can put a different question to some members, or on some of the apps swap the order of the answers. Votes then count for something the voter did not mean. On Threema the creator can also send out a false result when closing the poll.

**The talk.** At 40C3 more than 200 people from the audience joined a test group on Signal. Different participants saw different content in the same message, heise online reports.

**The makers' answers in July,** as the paper gives them: Meta, WhatsApp's owner, paid a reward of 1,000 US dollars and planned to fix points in its own app. Threema planned the same, but no change to the design in the near future. Apple planned no changes for now. Signal said that a consistent view is not an explicit goal of its security today, but that its redesign of group chats may bring it closer.

**In December,** the talk says, WhatsApp and Threema had fixed some points in their own apps and will not change the design. Apple calls the behaviour intended. Signal's answer is "won't fix, yet"; the researchers are still in contact with it.

**Earlier work.** The same team had shown that anyone who knows a phone number can silently ping a user of Signal or WhatsApp. This reveals when a phone is online and how many devices the person uses. It still works, according to the talk and heise online. The team had also counted 3.5 billion WhatsApp accounts by trying out phone numbers; WhatsApp has since limited such queries.

## Who is affected

People in group chats on any of the four messengers. The attacker has to be a member of the group or control a member's device. The researchers say that this matters most in large groups, which people often join through a link and where not every member can be trusted.

## What a person can do

Not much: the sources name no setting that prevents this. What remains is care.

- For a vote or a decision that matters, ask the others by another route, in person or in a call, what they see: the question, the answers and the result.
- Do not treat a poll in a group chat as proof of what the group decided.
- Approval from others under a link says little. In the paper's example they were reacting to a different, harmless link.

The researchers do not advise against encrypted messengers. The talk's description calls the encryption a good thing, only not the end of the story.

## What is disputed or not known

heise online tells the makers' answers a little differently: in its report WhatsApp and Signal fixed individual errors, while Apple and Threema only took note of the findings. The account above follows the researchers' own words.

The paper proposes changes with which Signal and WhatsApp could at least warn their users. According to the talk, none has been adopted. The sources do not say whether anyone has used the method against a real group. The researchers say that log files may hold traces, but few people check them.

## Sources

- Aljosha Judmayer and Gabriel Gegenhuber, [End-to-End Encryption is not the End of the Story: Security and Privacy Issues in Signal, WhatsApp & Co.](https://media.ccc.de/v/40c3-2718-end-to-end-encryption-is-not-the-end-of-the-story-security-and-privacy-issues-in-signal-whatsapp-co), talk at 40C3, 27 December 2026.
- Gabriel K. Gegenhuber and others, [Send and Pretend: Exploiting Transcript Consistency Issues in End-to-End Encrypted Group Chats](https://arxiv.org/abs/2607.27510), 29 July 2026, with [the full text](https://arxiv.org/html/2607.27510).
- USENIX Security 2026, [the paper's page](https://www.usenix.org/conference/usenixsecurity26/presentation/gegenhuber), August 2026.
- heise online, [40C3: Why encrypted group chats offer a false sense of security](https://www.heise.de/en/news/40C3-Why-encrypted-group-chats-offer-a-false-sense-of-security-11572190.html), 28 December 2026.
