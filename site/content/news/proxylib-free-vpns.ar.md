---
title: "تطبيقات VPN مجانية على Google Play حوّلت الهواتف سرًّا إلى خوادم وكيلة"
date: 2024-03-26
categories: ["vpns", "malware"]
params:
  head: "تطبيقات VPN مجانية حوّلت الهواتف سرًّا إلى خوادم وكيلة"
  source: "BleepingComputer (on HUMAN's research)"
  link: "https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/"
  source2: "Malwarebytes"
  link2: "https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies"
  what: "أدرج باحثو HUMAN ٢٨ تطبيقًا على Google Play، منها ١٧ تطبيقًا مجانيًا لشبكات VPN، حوّلت أجهزة Android إلى عُقد خوادم وكيلة عبر مكتبة شيفرة مخفية، هي PROXYLIB، يمكن لحزمة SDK تسمى LumiApps أن تحمّلها أيضًا. وأُزيلت التطبيقات من Google Play، وتقول Malwarebytes إن Play Protect يحمي المستخدمين الآن من PROXYLIB."
  why: "يمكن لتطبيق VPN مجاني أن يستخدم اتصالك لحركة بيانات أشخاص آخرين، وقد لا تتعدى العلامات بطء الإنترنت أو حظر مواقع."
  disputed: "الصلة ببائع الخوادم الوكيلة Asocks هي تقييم HUMAN نفسها، وليس واضحًا مقدار ما كان يعرفه مطوّرو التطبيقات."
---

## الخلفية

تبيع شبكة الخوادم الوكيلة السكنية استخدام اتصالات الإنترنت لدى أناس عاديين، كي تبدو حركة بيانات عملائها كأنها آتية من عناوين منزلية. وتشير Malwarebytes إلى أن المجرمين يستخدمون هذه الشبكات للاحتيال الإعلاني ورشّ كلمات المرور وحشو بيانات الاعتماد. وتضيف The Hacker News أن بعض هذه الشبكات يُبنى بخداع الناس ليثبّتوا تطبيقات تجعل أجهزتهم جزءًا من الشبكة.

## ما الذي حدث

وجد فريق Satori في شركة HUMAN الأمنية ٢٨ تطبيقًا على Google Play تحمل مكتبة شيفرة مخفية، سمّاها PROXYLIB، حوّلت الهواتف التي تعمل عليها إلى عقد وكيلة. وتذكر Malwarebytes أن ١٧ من التطبيقات الثمانية والعشرين كانت تطبيقات VPN مجانية.

وكانت التطبيقات تتصل بخادم بعيد، وتضم الهاتف إلى شبكة الخوادم الوكيلة، وتعالج الطلبات الواردة منها، دون علم المستخدم، بحسب The Hacker News.

ووجدت HUMAN أيضًا حزمة SDK تسمى LumiApps يمكن استخدامها لتحميل PROXYLIB. وكان بإمكان صانعي التطبيقات دمجها في تطبيقاتهم، وتذكر The Hacker News أن LumiApps أتاحت أيضًا لأي شخص رفع ملف تثبيت تطبيق ما، حتى لو كان تطبيقًا سليمًا، لتُضاف إليه الحزمة. ووجدت HUMAN مئات التطبيقات في مستودعات تطبيقات تابعة لجهات خارجية بدا أنها تستخدم LumiApps، بحسب Malwarebytes. وربطت HUMAN أيضًا PROXYLIB بـ Asocks، وهي شركة تبيع الوصول إلى عُقد الخوادم الوكيلة، بحسب Malwarebytes.

وبعد بحث HUMAN، أُزيلت التطبيقات الثمانية والعشرون من Google Play. وتقول Malwarebytes إن Google Play Protect، المفعّل افتراضيًا على أجهزة Android التي تعمل بخدمات Google Play، يحمي المستخدمين الآن تلقائيًا من PROXYLIB.

## من يتأثر

مستخدمو Android الذين ثبّتوا أحد التطبيقات الثمانية والعشرين من Google Play، ومعظمها تطبيقات VPN مجانية، أو أحد التطبيقات المعدّلة التي تحمل حزمة LumiApps من مواقع جهات خارجية.

## ما الذي يستطيع الشخص فعله

تنصح Malwarebytes بإلغاء تثبيت أي من التطبيقات المدرجة المثبّتة قبل إزالتها من Google Play، وبعدم تثبيت التطبيقات من مواقع جهات خارجية، وبعدم تثبيت تطبيقات VPN المجانية. وتشير إلى أن المتأثرين قد يلاحظون بطء الإنترنت، لأن آخرين يستخدمون عرض النطاق لديهم، وأن المواقع قد تحظر عنوان IP الخاص بهم في وقت ما.

## ما موضع الخلاف أو غير المعروف

الصلة بـ Asocks تقدير من HUMAN، التي قالت لـ Help Net Security إنها تثق به بدرجة عالية. وأشارت أيضًا إلى أن موقع Asocks لا يقدم أي معلومات عن كيفية الحصول على خوادمه الوكيلة السكنية. ولا يتضح مقدار ما كان يعرفه مطوّر كل تطبيق: إذ تقول HUMAN إن المطوّر كان يمكن أن يستخدم LumiApps دون أن يعلم ما تفعله في الخلفية. ولا تذكر المصادر عدد الهواتف التي ضُمّت، وتحصي The Hacker News ٢٩ تطبيقًا، لا ٢٨.

## المصادر

- Help Net Security، [Apps secretly turning devices into proxy network nodes removed from Google Play](https://www.helpnetsecurity.com/2024/03/26/smartphone-apps-proxy-network/)، ٢٦ مارس ٢٠٢٤.
- Malwarebytes، [Free VPN apps turn Android phones into criminal proxies](https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies)، ١ أبريل ٢٠٢٤.
- The Hacker News، [Malicious Apps Caught Secretly Turning Android Phones into Proxies for Cybercriminals](https://thehackernews.com/2024/04/malicious-apps-caught-secretly-turning.html)، ١ أبريل ٢٠٢٤.
