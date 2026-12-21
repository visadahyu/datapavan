---
title: "تطبيقات VPN مجانية على Google Play حوّلت الهواتف سرًّا إلى خوادم وكيلة"
date: 2024-03-26
categories: ["vpns", "malware"]
params:
  source: "BleepingComputer (on HUMAN's research)"
  link: "https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/"
  source2: "Malwarebytes"
  link2: "https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies"
  what: "أدرج باحثو HUMAN ٢٨ تطبيقًا على Google Play، منها ١٧ تطبيقًا مجانيًا لشبكات VPN، حوّلت أجهزة Android إلى عُقد خوادم وكيلة عبر مكتبة شيفرة مخفية، هي PROXYLIB، عرضتها LumiApps لاحقًا أيضًا على صانعي التطبيقات بوصفها حزمة SDK لتحقيق الدخل. وأزالت Google التطبيقات الـ ٢٨ كلها وقالت إن Play Protect يعطّلها."
  why: "يمكن لتطبيق VPN مجاني أن يستخدم اتصالك لحركة بيانات أشخاص آخرين، وقد لا تتعدى العلامات بطء الإنترنت أو حظر مواقع."
  disputed: "الصلة ببائع الخوادم الوكيلة Asocks هي تقييم HUMAN نفسها، وليس واضحًا مقدار ما كان يعرفه مطوّرو التطبيقات."
---

## الخلفية

تبيع شبكة الخوادم الوكيلة السكنية استخدام اتصالات الإنترنت لدى أناس عاديين، كي تبدو حركة بيانات عملائها كأنها آتية من عناوين منزلية. وتشير HUMAN، وهي شركة أمنية، إلى أن المجرمين يستخدمون هذه الشبكات لإخفاء هجمات رشّ كلمات المرور والاحتيال الإعلاني وحشو بيانات الاعتماد، وأن بعض هذه الشبكات يُبنى بوضع شيفرة مخفية في تطبيقات يثبّتها الناس دون أن يعلموا.

## ما الذي حدث

في مايو ٢٠٢٣ وجد باحثون في شركة قياس، هي IAS، أن تطبيق VPN مجانيًا، هو Oko VPN، حوّل الهواتف التي يعمل عليها إلى عقد وكيلة؛ وأزالته Google من Google Play. وبناءً على ذلك، وجد فريق Satori في HUMAN ٢٨ تطبيقًا آخر على Google Play فيها مكتبة الشيفرة المخفية نفسها، التي سمّاها PROXYLIB، ونشر نتائجه في ٢٦ مارس ٢٠٢٤. وتذكر Malwarebytes أن ١٧ من التطبيقات الثمانية والعشرين كانت تطبيقات VPN مجانية.

وحين كان أحد هذه التطبيقات يبدأ العمل، كان يسجّل الهاتف لدى خادم تحكم ويفتح اتصالًا دائمًا تُمرَّر عبره حركة الويب الخاصة بأشخاص آخرين، دون علم المستخدم. وكانت الشيفرة تعود إلى العمل عند إعادة تشغيل الهاتف وتعمل بوصفها خدمة في المقدمة كي تبقى حية.

ومنذ أواخر مايو ٢٠٢٣ رأت HUMAN إصدارًا لاحقًا يُعرض بوصفه حزمة SDK «لتحقيق الدخل» من LumiApps، التي استخدمت البنية التحتية نفسها للخوادم. وكان بإمكان صانعي التطبيقات دمجه في تطبيقاتهم، وكان بإمكان أي شخص رفع ملف تثبيت تطبيق ما لتُضاف إليه الحزمة، دون الشيفرة المصدرية. ووجدت HUMAN مئات التطبيقات التي تحتويها في مستودعات تطبيقات تابعة لجهات خارجية، معظمها نسخ معدّلة من تطبيقات معروفة، وعدة مطوّرين وضعوها في تطبيقات على Google Play. ووجدت HUMAN أيضًا أدلة تربط PROXYLIB بـ Asocks، وهي شركة تبيع خوادم وكيلة سكنية: إذ رأت طلبات إلى Asocks تخرج عبر هاتف الاختبار المصاب الخاص بها.

وبعد بحث HUMAN، أزالت Google التطبيقات الثمانية والعشرين من Google Play. وتقول HUMAN إن Google Play Protect، المفعّل افتراضيًا على أجهزة Android التي تعمل بخدمات Google Play، يحمي المستخدمين الآن من PROXYLIB ويمكنه التحذير من هذه التطبيقات أو حظرها حتى حين تأتي من خارج Google Play.

## من يتأثر

مستخدمو Android الذين ثبّتوا أحد التطبيقات الثمانية والعشرين من Google Play، ومعظمها تطبيقات VPN مجانية، أو أحد التطبيقات المعدّلة التي تحمل حزمة LumiApps من مواقع جهات خارجية. وتضم قائمة HUMAN لأسماء الحزم تطبيقات مثل com.okovpn.app وcom.yellowflashvpn وcom.fastflyvpn وcom.turbotunnelvpn. ووجدت HUMAN أن إصدار Oko VPN لنظام iOS لم يكن ضارًا.

## ما الذي يستطيع الشخص فعله

تنصح Malwarebytes بإلغاء تثبيت أي من التطبيقات المدرجة المثبّتة قبل إزالتها من Google Play، وبعدم تثبيت التطبيقات من مواقع جهات خارجية، وبعدم تثبيت تطبيقات VPN المجانية. وتشير إلى أن المتأثرين قد يلاحظون بطء الإنترنت، لأن آخرين يستخدمون عرض النطاق لديهم، وأن المواقع قد تحظر عنوان IP الخاص بهم في وقت ما. وتشير HUMAN إلى Google Play Protect، المفعّل افتراضيًا على الأجهزة التي تعمل بخدمات Google Play.

## ما موضع الخلاف أو غير المعروف

الصلة بـ Asocks تقدير من HUMAN: إذ تقول إنها تعتقد أن المشغّلين يبيعون الوصول عبر Asocks. وتشير HUMAN إلى أن موقع Asocks لا يقدم أي معلومات عن كيفية الحصول على خوادمه الوكيلة السكنية. ولا يتضح مقدار ما كان يعرفه مطوّر كل تطبيق: فخدمة LumiApps أتاحت لأي شخص إضافة الحزمة إلى تطبيق موجود. ولا يذكر تقرير HUMAN عدد الهواتف التي ضُمّت.

## المصادر

- BleepingComputer، [تقرير عن تطبيقات VPN المجانية على Google Play التي حوّلت الهواتف إلى خوادم وكيلة](https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/)، مارس ٢٠٢٤.
- Malwarebytes، [Free VPN apps turn Android phones into criminal proxies](https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies)، ١ أبريل ٢٠٢٤.
- HUMAN Satori Threat Intelligence، [PROXYLIB and LumiApps Transform Mobile Devices into Proxy Nodes](https://www.humansecurity.com/learn/blog/satori-threat-intelligence-alert-proxylib-and-lumiapps-transform-mobile-devices-into-proxy-nodes/)، ٢٦ مارس ٢٠٢٤.
