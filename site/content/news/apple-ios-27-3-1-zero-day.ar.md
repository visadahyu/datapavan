---
title: "iOS 27.3.1 يصلح ثغرة في النسخ الاحتياطي ربما استُخدمت في هجمات موجّهة على هواتف iPhone"
date: 2026-12-21
categories: ["flaws"]
params:
  head: "iOS 27.3.1 يصلح ثغرة في iPhone ربما استُغلت في هجمات"
  source: "Apple"
  link: "https://support.apple.com/en-us/150281"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/apple-patches-iphone-zero-day.html"
  what: "أصدرت Apple في ٢١ ديسمبر iOS 27.3.1 وiPadOS 27.3.1، وهما يصلحان ثغرة في مكوّن النسخ الاحتياطي في أجهزة iPhone وiPad ربما استُخدمت بالفعل، بحسب Apple، لمهاجمة أشخاص بعينهم. فقد كان يمكن لملف قاعدة بيانات مُعدّ خصيصًا أن يجعل الجهاز يشغّل شيفرة المهاجم (CVE-2026-145459). ويصلح التحديث نفسه خللًا في فحص الشهادات كان يمكن أن يتيح لمن يتحكم بالشبكة اعتراض حركة البيانات (CVE-2026-114015)، وتسريبًا كان يمكن أن يكشف للمواقع عنوان IP الخاص بالشخص رغم تفعيل ميزة «إخفاء العنوان باستخدام iCloud» (CVE-2026-145443)."
  why: "فحص الشهادة هو الطريقة التي يتأكد بها الهاتف من أنه يخاطب الموقع أو الخدمة الحقيقية، ولذلك كان يمكن للخلل أن يتيح لمن يتحكم بالشبكة أن يقف بين الطرفين. وأصلحته Apple للأجهزة الأقدم أيضًا، في iOS وiPadOS 18.7.13، وiPadOS 26.7.5، وiPadOS 17.7.12. ولا تذكر صفحات هذه الإصدارات سوى هذا الإصلاح، دون الإصلاحين الآخرين."
  disputed: "لا تذكر Apple من الذي هوجم، ولا من هاجمه، ولا عدد المرات. وتستنتج The Hacker News من دور Citizen Lab في الإبلاغ عن ثغرة النسخ الاحتياطي أن برنامج تجسس من صنع شركات مرتزقة قد يكون وراءها؛ ولا تقول Apple ذلك. أما أن خلل الشهادات موجود في الأجهزة منذ ٢٠١٨ فهو تقدير باحث خارجي واحد. ويقول Tommy Mysk، أحد الباحثَين اللذين يُنسب إليهما اكتشاف تسريب عنوان IP، إن 27.3.1 يصلحه، لكن إعدادات DNS في الهاتف ما زال يمكن أن تتسرب."
---

## الخلفية

ثغرة اليوم الصفري هي ثغرة استخدمها مهاجمون قبل وجود إصلاح لها. وتقول Apple القليل عن هذه الحالات: فالقاعدة لديها ألا تناقش مشكلة أمنية قبل التحقيق فيها وتوفر إصلاح لها.

وTLS هو التشفير الذي يحمي حركة بيانات الويب والتطبيقات في طريقها. ولا يعمل إلا إذا فحص الهاتف الشهادة، وهي الدليل على أن الطرف الآخر هو من يدّعي أنه هو.

وميزة «إخفاء العنوان باستخدام iCloud» (Private Relay) جزء من اشتراك iCloud+ المدفوع. وهي ترسل حركة بيانات سفاري عبر محطتَي ترحيل، كي لا ترى المواقع عنوان IP الخاص بالشخص.

## ما الذي حدث

في ٢١ ديسمبر ٢٠٢٦ نشرت Apple ثلاثة إصلاحات في iOS 27.3.1 وiPadOS 27.3.1:

- **ثغرة النسخ الاحتياطي** (CVE-2026-145459)، في مكوّن اسمه MobileBackup. فقد كان يمكن لمعالجة قاعدة بيانات SQLite مُعدّة خصيصًا، وهي صيغة ملفات شائعة لبيانات التطبيقات، أن تشغّل شيفرة المهاجم. وتقول Apple إنها على علم بتقرير يفيد بأن الثغرة ربما استُخدمت في «هجوم بالغ التطور على أفراد محددين مستهدفين» على إصدارات سابقة لـ iOS 27.3. وتنسب اكتشافها إلى Maddie Stone من OpenAI وBill Marczak من Citizen Lab.
- **خلل الشهادات** (CVE-2026-114015)، في المكوّن boringssl. وتقول Apple إن مهاجمًا في موقع متميّز على الشبكة قد يستطيع اعتراض حركة البيانات. ودرس Alex Radocea، مؤسس Supernetworks، الإصلاح: فعندما كانت تتعذر قراءة الشهادة الأولى، وهي التي تعرّف بالموقع، كانت الشيفرة تتابع عملها وتقبلها رغم ذلك.
- **تسريب عنوان IP** (CVE-2026-145443)، في WebKit، محرك سفاري. فقد كان يمكن لموقع أن يعرف عنوان IP الخاص بالشخص رغم تفعيل «إخفاء العنوان باستخدام iCloud». وكان الباحثان Talal Haj Bakry وTommy Mysk قد أبلغا عن التسريب نفسه، الذي أصلحته Apple في iOS 26.6.1؛ وكتبت The Hacker News في ١٥ ديسمبر أنه عاد مع iOS 27.3.

وفي ٢٢ ديسمبر أضافت وكالة الأمن السيبراني الأمريكية CISA ثغرة النسخ الاحتياطي إلى قائمتها للثغرات المعروف استغلالها. وتقول The Hacker News إن أمام الوكالات المدنية الاتحادية الأمريكية حتى ٢٥ ديسمبر لتثبيت الإصلاح.

## من يتأثر

- الإصلاحات الثلاثة كلها، في 27.3.1: iPhone 11 والأحدث؛ وiPad Pro مقاس ١٢٫٩ بوصة من الجيل ٤ فما بعده، وiPad Pro مقاس ١١ بوصة من الجيل ٢ فما بعده، وiPad Air من الجيل ٤ فما بعده، وiPad من الجيل ٩ فما بعده، وiPad mini من الجيل ٦ فما بعده.
- إصلاح الشهادات وحده، في iOS وiPadOS 18.7.13: iPhone XS وXS Max وXR، وiPad من الجيل ٧.
- إصلاح الشهادات وحده، في iPadOS 26.7.5: iPad Pro مقاس ١٢٫٩ بوصة من الجيل ٣، وiPad Pro مقاس ١١ بوصة من الجيل ١، وiPad Air من الجيل ٣، وiPad من الجيل ٨، وiPad mini من الجيل ٥.
- إصلاح الشهادات وحده، في iPadOS 17.7.12: iPad Pro مقاس ١٢٫٩ بوصة من الجيل ٢، وiPad Pro مقاس ١٠٫٥ بوصة، وiPad من الجيل ٦.

وتورد The Hacker News إصلاحات لخلل الشهادات في أنظمة Apple لأجهزة Mac والساعة والتلفاز وغيرها أيضًا.

## ما الذي يستطيع الشخص فعله

تثبيت التحديث المعروض على الجهاز: 27.3.1، أو الإصدار المذكور أعلاه الذي يناسب طرازًا أقدم. وتنصح BleepingComputer بفعل ذلك في أقرب وقت ممكن، وإن كانت الهجمات المعروفة قد استهدفت قلة من الناس. ولا تضم قائمة Apple لتحديثات ذلك اليوم إصدارًا من iOS 26 لهواتف iPhone، بل إصدارًا لأجهزة iPad فقط.

## ما موضع الخلاف أو غير المعروف

لا تعطي Apple أي تفاصيل عن الهجوم أو أهدافه. والقول إنه برنامج تجسس من صنع شركات مرتزقة موجّه إلى أفراد من المجتمع المدني استنتاج من The Hacker News، لا كلام Apple. ولا تبيّن صفحات Apple الخاصة بالإصدارات الأقدم هل توجد فيها ثغرة النسخ الاحتياطي أو تسريب عنوان IP.

ويقارن Radocea خلل الشهادات بـ «goto fail»، وهي ثغرة خطيرة لدى Apple في عام ٢٠١٤، ويقدّر أنه موجود في الأجهزة منذ ٢٠١٨. ولا تذكر Apple تاريخًا كهذا ولا تقول إن هذا الخلل استُغل. وقال Mysk لـ The Hacker News إن الطلبات التي تستعلم مسبقًا عن أسماء المواقع ما زالت تكشف إعدادات DNS في iPhone بعد التحديث.

## المصادر

- Apple، [About the security content of iOS 27.3.1 and iPadOS 27.3.1](https://support.apple.com/en-us/150281)، ٢١ ديسمبر ٢٠٢٦.
- The Hacker News، [Apple Patches iPhone Zero-Day Vulnerability Suspected of Exploitation in Targeted Attacks](https://thehackernews.com/2026/12/apple-patches-iphone-zero-day.html)، ٢٢ ديسمبر ٢٠٢٦.
- Apple، [About the security content of iPadOS 26.7.5](https://support.apple.com/en-us/150282)، ٢١ ديسمبر ٢٠٢٦.
- Apple، [About the security content of iOS 18.7.13 and iPadOS 18.7.13](https://support.apple.com/en-us/150283)، ٢١ ديسمبر ٢٠٢٦.
- Apple، [About the security content of iPadOS 17.7.12](https://support.apple.com/en-us/150284)، ٢١ ديسمبر ٢٠٢٦.
- Apple، [Apple security releases](https://support.apple.com/en-us/100100)، قُرئت في ٢٣ ديسمبر ٢٠٢٦.
- BleepingComputer، [Apple patches MobileBackup zero-day flaw exploited in attacks](https://www.bleepingcomputer.com/news/security/apple-patches-mobilebackup-zero-day-flaw-exploited-in-attacks/)، ٢٢ ديسمبر ٢٠٢٦.
- Supernetworks، [Apple TLS is bugged, yet again](https://www.supernetworks.org/pages/blog/never-a-boring-ssl)، بقلم Alex Radocea، ٢١ ديسمبر ٢٠٢٦.
- The Hacker News، [Apple iOS 27.3 Brings Back iCloud Private Relay Bug Exposing Real IP Addresses](https://thehackernews.com/2026/12/apple-ios-273-brings-back-icloud.html)، ١٥ ديسمبر ٢٠٢٦.
- CISA، [CISA Adds Two Known Exploited Vulnerabilities to Catalog](https://www.cisa.gov/news-events/alerts/2026/12/22/cisa-adds-two-known-exploited-vulnerabilities-catalog)، ٢٢ ديسمبر ٢٠٢٦.
