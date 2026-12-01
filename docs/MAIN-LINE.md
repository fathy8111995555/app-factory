# Nova — الخطة والوضع الحالي (main line)

المستودع ده هو **النسخة الأساسية** لمشروع Nova: نسخة كاملة من مشروع Fa الموجود (تصدير Drive بتاريخ 2026-11-30، أصله fathyoman/app-factory). كل التطوير الجديد يحصل هنا. مستودع `nova` المنفصل (Kotlin) بقي مكتبة جانبية للأفكار والمحرك.

## الوضع
- المشروع زي ما هو: تطبيق WebView، الذكاء في `ai-agent/index.html`، الغلاف Java في `app/src/main/java/com/builder/htmlapp/`.
- `aura/` + `aura-native/` = نسخة Aura بنفس القالب مع Accessibility + Notif listener.
- `ota/` = شِل التحديث الذاتي.
- الوظائف الأصلية كلها متاحة زي ما هي (نفس الـ workflows الأصلية بدون تغيير).

## البناء والاختبار
- `Build debug + emulator test` (`.github/workflows/build-debug.yml`): يبني APK debug **بدون أي secrets**، ويشغّله على محاكي Android 34 x86_64 (KVM) ويعمل screenshots تتحفظ في `test-shots/`.
- الـ workflows الأصلية تحتاج Secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_PASSWORD`, `KEY_ALIAS`. من غيرهم تفشل خطوة التوقيع.
- سكربت المحاكي: `scripts/emu-nova.sh` (تثبيت، تشغيل، screenshots + UI dump + logcat).

## الخطوة الجاية (دمج المحرك من nova)
1. إضافة Kotlin للـ Gradle (AGP 8.1.4 بيقبل `org.jetbrains.kotlin.android`).
2. نقل `core/*.kt` من مستودع nova إلى `app/src/main/java/com/builder/htmlapp/engine/` (ScreenModel, AgentCore, Router, Safety, MarkLayout, Vision) مع تعديل الـ package.
3. `NovaBridge.kt`: واجهة `@JavascriptInterface` تخلّي `ai-agent/index.html` يقرأ الشاشة، يدوس، يكتب، يعمل scroll/back/home، ويشغّل مهمة كاملة (`runTask`).
4. نقل اختبارات الوحدة (`app/src/test`) + `org.json:json` كـ testImplementation.
5. بناء + اختبار على المحاكي بعد كل خطوة.
