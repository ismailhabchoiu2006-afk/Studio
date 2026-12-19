# STUDIO LOIN GR — محوّل HTML / ZIP إلى APK (دون خادم ودون إنترنت)

## الحالة بصدق
| الجزء | الحالة |
|---|---|
| محرك التحويل (مانيفست ثنائي، محاذاة ZIP، شهادة التوقيع، الاستيراد والفحص) | **مُختبر** على JVM: 40 اختباراً + تحقق مستقل بـ `openssl` و`unzip` وبايثون |
| تطبيق Runner (غلاف WebView) | يُترجم ضد واجهات Android تقريبية (stubs). **لم يُبنَ ولم يُشغَّل** |
| واجهة Compose + Gradle + توقيع apksig | **لم تُترجم** (لا يوجد Android SDK ولا إنترنت في بيئة الكتابة) |
| APK ناتج حقيقي مثبّت على هاتف | **لم يحدث بعد**. أول بناء على هاتفك هو الاختبار الحقيقي |

لذلك صُمّم التطبيق بحيث **لا يعرض أي APK** إلا بعد اجتياز بوابات: محاذاة `resources.arsc` ← تحقق توقيع v1+v2 (apksig) ← قراءة أندرويد نفسه للحزمة (`PackageManager`) ومطابقة الاسم والإصدار والتسمية والأيقونة. أي فشل يظهر كنص واضح في الشاشة والسجل.

## البناء من الهاتف فقط (GitHub Actions، مجاني)
1. أنشئ حساباً على github.com ومستودعاً جديداً (فارغاً).
2. ثبّت **Termux** (من F-Droid) ثم:
```
pkg install git unzip
termux-setup-storage
cd ~ && unzip ~/storage/downloads/StudioLoinGR.zip && cd StudioLoinGR
git init && git add -A && git commit -m "init"
git branch -M main
git remote add origin https://github.com/USERNAME/REPO.git
git push -u origin main        # كلمة المرور = Personal Access Token
```
3. في GitHub: تبويب **Actions** ← انتظر "Build STUDIO LOIN GR" (≈5–10 دقائق) ← **Artifacts** ← نزّل `STUDIO-LOIN-GR-debug-apk` ← فك الضغط وثبّت `app-debug.apk`.
4. الخطوة الأولى في الـWorkflow تشغّل اختبار المحرك؛ إن فشلت فالخلل يظهر قبل البناء.

(خيار غير مجرَّب: فتح المجلد في تطبيق AndroidIDE وبناء `:app:assembleDebug` محلياً.)

## الاستخدام
Import HTML أو Import ZIP ← مراجعة نتيجة الفحص ← ضبط الاسم/الحزمة/الإصدار/الأيقونة/الاتجاه/الأشرطة/زر الرجوع ← Build APK ← Install أو Share. تُحفظ نسخة في `Download/STUDIO LOIN GR/`.

## كيف يعمل المحرك
1. `:runner` تطبيق صغير (Java، بلا AndroidX) يعرض `assets/www` في WebView عبر أصل افتراضي `https://appassets.loingr.local/` (يعمل `fetch` وES modules و`localStorage` ومسارات نسبية، مع دعم Range للصوت/الفيديو). يقرأ إعداداته من `assets/loingr_config.json`.
2. يبنيه Gradle تلقائياً ويضعه داخل `:app` كـ `assets/runner/runner.apk`.
3. عند التحويل: `ApkAssembler` يفتح القالب، ويعدّل **مجموعة النصوص** في المانيفست الثنائي (الحزمة، الاسم، versionName) و`versionCode` في مكانه (`Axml.java`)، ويستبدل أيقونات `ic_launcher.png`، ويضيف ملفاتك، ويكتب ZIP جديداً محاذى 4 بايت (`ZipWriter.java`) ويحذف توقيع القالب.
4. توقيع v1+v2 بمفتاح RSA-2048 يُولَّد على الهاتف (`CertificateBuilder.java` يبني شهادة X.509 يدوياً) عبر مكتبة apksig.

## القيود التقنية
- الناتج غلاف WebView: HTML/CSS/JS/صور/خطوط/صوت/فيديو تعمل. PHP وأي كود خادم لا يعمل. WebAssembly والـservice workers غير مضمونة.
- لا كاميرا ولا ميكروفون ولا موقع من داخل الصفحة (غير مفعّلة في Runner).
- الروابط الخارجية تُفتح في متصفح الجهاز. موارد CDN تحتاج إنترنت أثناء تشغيل التطبيق الناتج (لا أثناء التحويل).
- الأيقونة PNG قديمة الصيغة (ليست Adaptive).
- المفتاح خاص بهاتفك: **صدّره من Settings**، وإلا فقدت القدرة على تحديث تطبيقات ثبّتها سابقاً (يُشترط نفس المفتاح).
- حد الاستيراد: 1 غيغابايت و20000 ملف. بلا ZIP64 (APK أقل من 4 غيغابايت).
- الأيقونة أو الاسم أو الحزمة تُكتب بلا إعادة ترجمة الموارد، فاسم الحزمة داخل `resources.arsc` يبقى قيمة القالب (لا يؤثر على التشغيل).
- Android 10+ فقط لتطبيق المحوّل (minSdk 29)؛ التطبيقات الناتجة تعمل من Android 7 (API 24).
- قد يحذّر Play Protect من أي APK مثبّت يدوياً. هذه APK للتوزيع المباشر لا لـ Google Play.

## أين أعدّل؟
- مظهر/نصوص: `app/src/main/java/com/loingr/studio/Screens.kt`, `Theme.kt`, `res/values*/strings.xml`
- سلوك التطبيق الناتج: `runner/src/main/java/com/loingr/runner/MainActivity.java`
- خيارات جديدة: `AppOptions.java` (يكتب JSON) ← يقرؤه Runner
- إن فشلت مكتبة JitPack: بدّل التبعية في `app/build.gradle.kts` إلى `com.android.tools.build:apksig:8.5.2` (نفس الواجهة).
- أخطاء قد تظهر عند أول تشغيل حقيقي: `MANIFEST_PLACEHOLDER` أو `MANIFEST_PARSE` أو `TEMPLATE_ICONS` تعني أن مخرجات aapt2 الحقيقية تختلف عمّا افترضه الاختبار الاصطناعي؛ أرسل نص الخطأ كما هو.

## اختبار المحرك يدوياً
```
python3 tools/selftest/make_template.py /tmp/tpl_utf8.apk utf8
python3 tools/selftest/make_template.py /tmp/tpl_utf16.apk utf16
javac -d /tmp/cls app/src/main/java/com/loingr/studio/engine/*.java tools/selftest/EngineSelfTest.java
LC_ALL=C.UTF-8 java -cp /tmp/cls EngineSelfTest /tmp /tmp/enginetest
```
