---
title: "دراسة تربط تطبيقات VPN تتجاوز تنزيلاتها ٧٠٠ مليون في ثلاث عائلات"
date: 2025-08-14
categories: ["vpns", "flaws"]
params:
  head: "تطبيقات VPN بأكثر من ٧٠٠ مليون تنزيل: ثلاث عائلات"
  source: "Mixon-Baca, Knockel and Crandall (FOCI 2025)"
  link: "https://petsymposium.org/foci/2025/foci-2025-0008.php"
  source2: "Help Net Security"
  link2: "https://www.helpnetsecurity.com/2025/08/19/android-vpn-apps-used-by-millions-are-covertly-connected-and-insecure/"
  what: "ربط باحثون تطبيقات VPN لنظام Android يتجاوز مجموع تنزيلاتها من Google Play ٧٠٠ مليون في ثلاث عائلات تبدو كأنها شركات منفصلة. ويشترك بعضها في كلمات مرور مضمّنة في الرمز البرمجي تقول الورقة البحثية إنها قد تتيح لمهاجم فك تشفير حركة البيانات."
  why: "يرى تطبيق VPN كل حركة بياناتك، وقد لا تبيّن صفحته في المتجر من يديره أو مدى جودة حمايته لك."
  disputed: "أوضح Help Net Security لاحقًا أن المزوّدين الذين شملتهم الدراسة لا يخفون جميعًا ملكيتهم عمدًا. وفي سياق منفصل، قال مطوّر Snap VPN لـ Tech Transparency Project عام ٢٠٢٥ إنه يعمل باستقلال ولا صلة له بـ Qihoo 360."
---

## الخلفية

يحمل تطبيق VPN كل حركة الإنترنت في الهاتف، لذا يجب على مستخدميه أن يثقوا بمن يديره. وكانت تقارير سابقة، من VPN Pro ثم من Tech Transparency Project (TTP)، قد ربطت عدة مزوّدين لخدمات VPN يبدون منفصلين، منهم Innovative Connecting وAutumn Breeze وLemon Clove، بمالك واحد وبـ Qihoo 360، وهي شركة أمن صينية فرضت عليها الولايات المتحدة عقوبات في يونيو ٢٠٢٠. ويشير الباحثون إلى أن Shadowsocks، وهو بروتوكول يستخدمه كثير من هذه التطبيقات، صُمّم للالتفاف على الرقابة، لا للحفاظ على خصوصية حركة البيانات.

## ما الذي حدث

في ورقة قُدّمت في ورشة FOCI 2025، درس Benjamin Mixon-Baca من جامعة ولاية أريزونا، وJeffrey Knockel من Citizen Lab وكلية Bowdoin، وJedidiah Crandall من جامعة ولاية أريزونا، تطبيقات VPN الشائعة لنظام Android. وباستخدام سجلات الشركات وشيفرة التطبيقات وحركة بياناتها على الشبكة، جمعوا مزوّدين يبدون متمايزين في ثلاث عائلات، يتجاوز مجموع تنزيلات تطبيقاتها ٧٠٠ مليون تنزيل على Google Play.

- **العائلة A:** Innovative Connecting وAutumn Breeze وLemon Clove، مع ثمانية تطبيقات منها Turbo VPN وVPN Proxy Master وSnap VPN وVPN Monster. وكانت شيفرة التطبيقات شبه متطابقة وخوادمها مشتركة. وكانت تحمل كلمة مرور Shadowsocks مكتوبة في الشيفرة، مشفّرة بإعدادات ضعيفة وقديمة. وبيّن الباحثون أن من يعرف كلمة المرور هذه ويستطيع مراقبة حركة البيانات بين التطبيق وخادمه يستطيع فك تشفيرها. وحتى دون إذن الموقع، كانت التطبيقات تبحث عن الرمز البريدي لعنوان IP العام الخاص بالمستخدم وترسله إلى خادم Firebase، مع أن سياسات خصوصيتها تقول إنها لا تجمع أي عناوين.
- **العائلة B:** خمسة مزوّدين مع ثمانية تطبيقات، منها Global VPN وXY VPN وSuper Z VPN. ولا تدعم إلا Shadowsocks، وتختار واحدة من ١٤ كلمة مرور مكتوبة في الشيفرة، وكل خوادمها لدى شركة استضافة واحدة. وتذكر سياستا خصوصية تطبيقين منها Innovative Connecting صراحة.
- **العائلة C:** مزوّدان، وراء X-VPN وFast Potato VPN، يشتركان في بروتوكول أنفاق مخصص، وفي المفتاح نفسه المشترك مسبقًا، وفي وسائل حماية الشيفرة نفسها.

وكانت تطبيقات العائلات الثلاث كلها معرّضة أيضًا لهجوم يستطيع فيه شخص على الشبكة أن يستنتج مع من يتواصل الهاتف. وتناولت Help Net Security الورقة في ١٩ أغسطس ٢٠٢٥.

## من يتأثر

مستخدمو تطبيقات Android المذكورة من Google Play، في أي بلد. ويشير الباحثون إلى أن اتصالات المستخدمين، مع كلمة مرور مكتوبة في الشيفرة، قد تكون أكثر عرضة للتنصت منها دون أي VPN. ووجدوا أيضًا ثلاثة من التطبيقات التي حللوها بلا صلات ظاهرة بتطبيقات VPN أخرى.

## ما الذي يستطيع الشخص فعله

ينصح الباحثون المستخدمين بتجنب Shadowsocks لدى هؤلاء المزوّدين في الوقت الحالي إلى أن يصلحوا المشكلات، وينصحون المستخدمين الذين يهتمون بالخصوصية بتجنب Shadowsocks بوجه أعم، بما في ذلك في هذه التطبيقات، لأنه لم يُصمَّم للخصوصية. ويضيفون أن على مزوّدي VPN الذين يستخدمون Shadowsocks أن يصارحوا المستخدمين بمخاطره.

## ما موضع الخلاف أو غير المعروف

في ٢٩ أغسطس ٢٠٢٥ عدّلت Help Net Security مقالها لتوضح أن ليس كل المزوّدين الذين تناولتهم يخفون ملكيتهم عمدًا، وأن الباحثين لم يجدوا روابط خفية بين كل التطبيقات المدروسة. وفي يونيو ٢٠٢٥ قالت Autumn Breeze، المدرجة مطوّرًا لـ Snap VPN على Google Play، لـ TTP إنها مسجلة في سنغافورة، و«تعمل باستقلالية» و«ليست لها أي صلة بـ Qihoo 360». وتكتب TTP أن Qihoo 360 استحوذت في وقت ما على Autumn Breeze وبدا أنها باعتها في عام ٢٠٢٠، بعد العقوبات بقليل، لكن سجلات Autumn Breeze ظلت تذكر مديرًا يطابق اسمه اسم شخص كان يدير وحدة أمن الهواتف المحمولة في Qihoo 360. ولا تذكر الورقة هل أصلح المزوّدون المشكلات بعد النشر.

## المصادر

- Benjamin Mixon-Baca وJeffrey Knockel وJedidiah R. Crandall، [Hidden Links: Analyzing Secret Families of VPN Apps](https://petsymposium.org/foci/2025/foci-2025-0008.php)، Free and Open Communications on the Internet (FOCI) 2025، العدد ٢، الصفحات ١٨–٢٧.
- Help Net Security، [Android VPN apps used by millions are covertly connected AND insecure](https://www.helpnetsecurity.com/2025/08/19/android-vpn-apps-used-by-millions-are-covertly-connected-and-insecure/)، ١٩ أغسطس ٢٠٢٥، حُدِّث في ٢٩ أغسطس ٢٠٢٥.
- Tech Transparency Project، [Spot Check: Apple and Google Still Have a Chinese VPN Problem](https://www.techtransparencyproject.org/articles/spot-check-apple-and-google-still-have-a-chinese-vpn-problem)، ١٢ يونيو ٢٠٢٥.
