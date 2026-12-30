---
title: "WhatsApp с января перестанет работать на iPhone с уязвимой версией iOS"
date: 2026-12-16
categories: ["flaws", "malware"]
params:
  head: "WhatsApp с января не будет работать на iPhone с уязвимой iOS"
  source: "WhatsApp Help Center"
  link: "https://faq.whatsapp.com/239772381906374/?cms_platform=iphone&lang=en"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/whatsapp-blocks-logins-on-iphones-running-older-ios-versions/"
  what: "На странице Справочного центра WhatsApp, обновлённой в декабре 2026 года, говорится, что с января приложение перестанет работать на iPhone с уязвимой версией iOS, пока iOS не обновят. Специалисты WhatsApp по безопасности обнаружили вредоносную программу, которая заражает iPhone со старыми версиями iOS, и для этого достаточно зайти на заражённый сайт. WhatsApp уже выполняет выход из аккаунтов с признаками взлома и предупреждает других пользователей в приложении. Обновление самого WhatsApp проблему не решает, потому что уязвимость находится в iOS."
  why: "По словам WhatsApp, на заражённом телефоне злоумышленники могут завладеть любым приложением, так что опасность не ограничивается WhatsApp. Помогает обновление от Apple, которое есть даже для таких старых моделей, как iPhone 6s. Сначала стоит сделать резервную копию и не удалять WhatsApp ради свободного места: можно потерять историю чатов."
  disputed: "На странице WhatsApp не сказано, какие версии iOS считаются уязвимыми, сколько людей атаковали и кто за этим стоит. День в январе не назван, есть только пометка «Updated December 2026» (обновлено в декабре 2026 года); самый ранний найденный текст, где приведена фраза о январе, — руководство от 16 декабря. WABetaInfo, сайт, который следит за WhatsApp, перечисляет версии; на странице WhatsApp такого списка нет."
---

## Предыстория

Два готовых набора для атак, Coruna и DarkSword, атакуют iPhone через веб-страницы. Coruna работает на iOS с 13.0 по 17.2.1, а DarkSword — на iOS с 18.4 по 18.7. Страница WhatsApp не называет ни одного набора, но The Hacker News сообщает, что представитель WhatsApp назвал главной заботой именно эти два.

Основатель Telegram Павел Дуров выступил с похожим предупреждением 27 ноября: чтобы вас взломали, может хватить открытия сайта. Он сказал, что Telegram рассылает его своим пользователям со старыми версиями iOS.

## Что произошло

30 ноября 2026 года глава WhatsApp Kunal Shah попросил владельцев iPhone обновить iOS. В Справочном центре тогда говорилось, что всем, у кого уязвимая версия, придётся обновиться «over the coming weeks» (в ближайшие недели). Теперь на странице написано «From January» (с января): на уязвимой версии WhatsApp перестанет работать, пока обновление не установлено. Из аккаунтов, которым угрожает непосредственная опасность, выход могут выполнить раньше, а для новых аккаунтов тоже понадобится безопасная версия iOS.

WABetaInfo сообщает, что предупреждение появляется вверху вкладки «Чаты».

## Кого это касается

Тех iPhone, на которых iOS не обновлена. WABetaInfo называет уязвимыми такие версии: iOS с 15 по 15.8.6, с 16.0 по 16.7.14, с 17 по 17.4.4 и с 18.4 по 18.7.6.

Самые новые версии в списке Apple по состоянию на 25 декабря 2026 года:

- iOS 27.3.1 для iPhone 11 и новее;
- iOS 18.7.13 для iPhone XS, XS Max и XR;
- iOS 16.7.16 для iPhone 8, 8 Plus и X;
- iOS 15.8.8 для iPhone 6s, iPhone 7 и первого iPhone SE.

На iPhone 6 и более старых WhatsApp уже не работает, говорится в руководстве Digital Boom: приложению нужна iOS 15.5 или новее.

## Что можно сделать

- Сначала сделать резервную копию. Apple советует перед обновлением сохранить копию данных устройства в iCloud или на компьютере. WhatsApp может и сам сохранить чаты: «Настройки», «Чаты», «Резервная копия чатов», «Создать резервную копию». Однако для копии чатов в iCloud страница WhatsApp называет среди условий последнюю версию iOS.
- На iPhone открыть «Настройки», «Основные», «Обновление ПО» и установить предложенное обновление. Digital Boom предостерегает от перехода по ссылке на «обновление iOS» в чате, SMS или электронном письме.
- Если не хватает места, заглянуть в «Настройки», «Основные», «Хранилище iPhone» и удалить приложения, фото или видео, которые больше не нужны. WhatsApp просит не удалять ни WhatsApp, ни его данные, потому что можно потерять историю чатов. Обновить iPhone можно и с помощью компьютера.
- Если пока установить обновление нельзя, Apple предлагает «Режим блокировки», если он есть на этом iPhone. На странице Apple от апреля 2026 года сказано, что он защищает от веб-атак, о которых сообщалось тогда, даже при старой версии системы, но iOS всё равно нужно обновить как можно скорее. О том, что с ним приложение продолжит работать, на странице WhatsApp не сказано.
- В WhatsApp проверить связанные устройства и включить двухшаговую проверку.

## Что оспаривается или неизвестно

WhatsApp не называет уязвимость и говорит лишь, что она находится в iOS, а не в WhatsApp. На странице написано «January» без года; январь 2027 года следует из пометки «Updated December 2026».

Диапазоны WABetaInfo — это его собственный список, и они не совпадают с теми, которые исследователи приводят для двух наборов. Если установлена самая новая iOS, а предупреждение осталось, то, по словам WABetaInfo, Apple, возможно, больше не выпускает обновления безопасности для этого iPhone.

## Источники

- WhatsApp Help Center, [How to protect your account from malware](https://faq.whatsapp.com/239772381906374/?cms_platform=iphone&lang=en), обновлено в декабре 2026 г., по состоянию на 25 декабря 2026 г.
- BleepingComputer, [WhatsApp blocks logins on iPhones running older iOS versions](https://www.bleepingcomputer.com/news/security/whatsapp-blocks-logins-on-iphones-running-older-ios-versions/), 2 декабря 2026 г.
- WhatsApp Help Center, [About prompts to update iOS version on WhatsApp](https://faq.whatsapp.com/2360246068136496/?cms_platform=iphone&lang=en), обновлено в декабре 2026 г., по состоянию на 25 декабря 2026 г.
- The Hacker News, [WhatsApp to Force iPhone Users to Update iOS as Website-Based Malware Attacks Spread](https://thehackernews.com/2026/12/whatsapp-to-force-iphone-users-to.html), 1 декабря 2026 г.
- WABetaInfo, [WhatsApp sends a security alert for users on older iOS versions](https://wabetainfo.com/whatsapp-sends-a-security-alert-for-users-on-older-ios-versions/), 3 декабря 2026 г.
- Apple, [Apple security releases](https://support.apple.com/en-us/100100), по состоянию на 25 декабря 2026 г.
- Apple, [Update iOS to protect your iPhone from web attacks](https://support.apple.com/en-us/126776), 14 апреля 2026 г.
- Apple, [Update your iPhone or iPad](https://support.apple.com/en-us/118575), по состоянию на 25 декабря 2026 г.
- WhatsApp Help Center, [How to back up your chat history](https://faq.whatsapp.com/481135090640375/?cms_platform=iphone&lang=en), по состоянию на 25 декабря 2026 г.
- Digital Boom, [WhatsApp Says iOS Update Required: Fix It Before January](https://adigitalboom.com/guides/whatsapp-ios-update-required/), 16 декабря 2026 г.
- Павел Дуров, [запись в Telegram](https://t.me/durov/575), 27 ноября 2026 г.
