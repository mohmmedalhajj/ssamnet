# تعليمات تشغيل ونشر شبكة سام نت (Sam Net)

## المتطلبات التي ينبغي إكمالها من المالك قبل الانتقال للإنتاج
1. **Supabase**: إنشاء مشروع Staging ومشروع Production مستقلين، ثم تشغيل:
   - `supabase/migrations/202612080001_initial_schema.sql`
   - `supabase/migrations/202612080002_rls_and_storage.sql`
   - نشر الدوال في `supabase/functions/` وتعيين أسرار الخادم (`SUPABASE_SERVICE_ROLE_KEY`, `KURAIMI_MODE`, `KURAIMI_MERCHANT_CODE`, `KURAIMI_SECRET_KEY`, `KURAIMI_WEBHOOK_SECRET`) داخل Supabase Vault/Secrets فقط.
2. **إعداد تطبيق الهاتف (بدون أسرار)**:
   - إدخال `SUPABASE_URL` و`SUPABASE_ANON_KEY` فقط في لوحة الأسرار في AI Studio (أو `.env` غير المتعقب محليًا).
   - عند تركها فارغة، يعمل التطبيق تلقائيًا في **وضع المحاكاة الاختباري المعلّم بوضوح**.
3. **بوابة الكريمي**: تزويد وثائق التاجر الرسمية واعتمادات API في بيئة الخادم.
4. **Google Play والإشعارات**: إعداد FCM وإضافة `google-services.json` عند تفعيل إشعارات الدفع، وتوقيع نسخة الإنتاج بمفتاح Upload Keystore الخاص بالمالك، وتزويد رابط المتجر الرسمي ونصوص السياسات المعتمدة.
