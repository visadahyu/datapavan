---
title: "Бесплатные VPN-приложения в Google Play тайно превращали телефоны в прокси"
date: 2024-03-26
categories: ["vpns", "malware"]
params:
  head: "Бесплатные VPN тайно превращали телефоны в прокси"
  source: "BleepingComputer (on HUMAN's research)"
  link: "https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/"
  source2: "Malwarebytes"
  link2: "https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies"
  what: "Исследователи HUMAN перечислили 28 приложений из Google Play, 17 из них — бесплатные VPN, которые превращали устройства на Android в прокси-узлы через скрытую библиотеку кода PROXYLIB, которую также может загружать SDK под названием LumiApps. Приложения были удалены из Google Play, и, по словам Malwarebytes, Play Protect теперь защищает пользователей от PROXYLIB."
  why: "Бесплатный VPN может использовать ваше соединение для чужого трафика, а признаками могут быть только медленный интернет или заблокированные сайты."
  disputed: "Связь с продавцом прокси Asocks — это собственная оценка HUMAN, и неясно, насколько разработчики приложений были в курсе."
---

## Предыстория

Сеть резидентных прокси продаёт использование интернет-подключений обычных людей, чтобы трафик её клиентов выглядел так, будто идёт с домашних адресов. Malwarebytes отмечает, что преступники используют такие сети для рекламного мошенничества, подбора паролей методом password spraying и credential stuffing (перебора украденных учётных данных). The Hacker News добавляет, что некоторые из этих сетей строятся так: людей обманом побуждают установить приложения, которые делают их устройства частью сети.

## Что произошло

Команда Satori компании по безопасности HUMAN нашла в Google Play 28 приложений со скрытой библиотекой кода, которую назвала PROXYLIB и которая превращала телефоны, где они работали, в прокси-узлы. Malwarebytes сообщает, что 17 из 28 были бесплатными VPN.

Приложения связывались с удалённым сервером, включали телефон в прокси-сеть и обрабатывали поступавшие из неё запросы без ведома пользователя, сообщает The Hacker News.

HUMAN также нашла SDK LumiApps, с помощью которого можно загрузить PROXYLIB. Разработчики приложений могли встроить его в свои приложения, а The Hacker News сообщает, что LumiApps также позволял любому загрузить установочный файл приложения, даже легитимного, чтобы в него добавили SDK. HUMAN нашла в сторонних хранилищах сотни приложений, которые, по-видимому, использовали LumiApps, сообщает Malwarebytes. HUMAN также связала PROXYLIB с Asocks, компанией, продающей доступ к прокси-узлам, сообщает Malwarebytes.

После исследования HUMAN 28 приложений были удалены из Google Play. Malwarebytes говорит, что Google Play Protect, по умолчанию включённый на устройствах Android с сервисами Google Play, теперь автоматически защищает пользователей от PROXYLIB.

## Кого это касается

Пользователи Android, установившие одно из 28 приложений из Google Play, большинство из которых были бесплатными VPN, или одно из модифицированных приложений с SDK от LumiApps со сторонних сайтов.

## Что можно сделать

Malwarebytes советует удалить любое из перечисленных приложений, установленное до их удаления из Google Play, не устанавливать приложения со сторонних сайтов и не устанавливать бесплатные VPN. Компания отмечает, что пострадавшие могут заметить медленный интернет, потому что их трафиком пользуются другие, и что их IP-адрес может в какой-то момент оказаться заблокирован сайтами.

## Что оспаривается или неизвестно

Связь с Asocks — это оценка HUMAN, в которой компания, по её словам изданию Help Net Security, уверена в высокой степени. Она также отметила, что на сайте Asocks нет сведений о том, как получены её резидентные прокси. Сколько знал разработчик каждого приложения, неясно: по словам HUMAN, разработчик мог использовать LumiApps, не зная, что тот делает в фоновом режиме. В источниках не сказано, сколько телефонов было подключено к сети, а The Hacker News насчитывает 29 приложений, а не 28.

## Источники

- Help Net Security, [Apps secretly turning devices into proxy network nodes removed from Google Play](https://www.helpnetsecurity.com/2024/03/26/smartphone-apps-proxy-network/), 26 марта 2024 г.
- Malwarebytes, [Free VPN apps turn Android phones into criminal proxies](https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies), 1 апреля 2024 г.
- The Hacker News, [Malicious Apps Caught Secretly Turning Android Phones into Proxies for Cybercriminals](https://thehackernews.com/2024/04/malicious-apps-caught-secretly-turning.html), 1 апреля 2024 г.
