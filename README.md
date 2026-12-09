# txgent

আপনার ফোনের জন্য একটি **hybrid AI agent**: HTML/CSS/JS দিয়ে বানানো UI + একটি ছোট **native Kotlin bridge** যা Android Accessibility Service, overlay ("display over other apps") gesture injection, alarm এবং local storage-এর কাজ করে।

> **গুরুত্বপূর্ণ:** শুধু HTML/CSS/JS (PWA/ব্রাউজার) দিয়ে Android-এ accessibility, overlay বা যেকোনো স্ক্রিনে টাচ ইনজেকশন পাওয়া **সম্ভব নয়**। তাই APK-র ভেতরে WebView আকারে HTML/CSS/JS UI দেওয়া হয়েছে এবং সেটি `window.TxAgent` bridge-এর মাধ্যমে native ক্ষমতা ব্যবহার করে।

## কী কী করে

- **Gemini failover:** ৫টি পর্যন্ত Google AI Studio key সেট করুন। কোনো key-এ quota শেষ/Invalid হলে পরের key-এ automatic চলে যায় — task ফেল হয় না।
- **Natural-language tasks:** "Google-এ সার্চ করো", "browser খুলুন", "এই টেক্সটটি টাইপ করো", "এলার্ম সেট করো", "নোট রাখো" — Gemini কাজের plan (JSON actions) বানায়, bridge সেটা চালায়।
- **Floating panel:** যেকোনো অ্যাপের উপরে ভাসমান ছোট বাটন; টেনে wherever সরানো যায়, ট্যাপ করলে expanded chat panel খুলে যায়।
- **Accessibility actions:** `click`, `long_click`, `swipe`, `type`, `home`, `back`, `recents`, `notifications`, `quick_settings`, `open_app`, `open_url`।
- **Alarms:** যতগুলো চান (১০টাও হয়) সেট করা যায়; রিবুটের পর Automatic reschedule।
- **Daily task:** নির্দিষ্ট সময়ে (ডিফল্ট ০৫:০০) Gemini-কে prompt পাঠায়, উত্তর notes-এ save করে notification দেখায় — সব Gemini দিয়েই, আলাদা Claude key লাগবে না।
- **Notes:** ইন-অ্যাপ note store; daily task ও agent-এর `note` action এখানে লেখে।
- **Encrypted local storage:** key/generic ডেটা Android Keystore-ভিত্তিক `EncryptedSharedPreferences`-এ থাকে (fallback: private prefs)।

## APK কীভাবে পাবেন

1. এই রেপো clone/pull করুন।
2. GitHub Actions-এ **Build APK** ওয়ার্কফ্লো চলে (push-এ automatic)।
3. Actions run → **Artifacts** → `txgent-debug-apk` ডাউনলোড করে APK install করুন।
4. বা ট্যাগ push করুন (`v1.0`) — APK Release-এর সাথে যুক্ত হবে।

লোকাল বিল্ড (JDK 17 + Android SDK থাকলে):

```bash
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

## প্রথম সেটআপ

1. অ্যাপ খুলুন → **Accessibility অনুমতি** → Settings-এ `txgent` চালু করুন (gesture করার জন্য এটা আবশ্যক)।
2. **Overlay অনুমতি** → "Display over other apps" দিন → **Floating panel চালু**।
3. **Gemini keys**-এ ১–৫টি key দিয়ে **Save keys** চাপুন। **Test keys** দিয়ে যাচাই করুন।
4. মডেল নাম চাইলে বদলান (ডিফল্ট `gemini-2.5-flash`)।
5. chat-এ কাজ লিখুন বা নিচের quick button ব্যবহার করুন।

## সীমাবদ্ধতা ও নিরাপত্তা

- কিছু স্ক্রিন (`FLAG_SECURE`, ব্যাংকিং অ্যাপ, password field) accessibility দিয়েই পড়া/নিয়ন্ত্রণ করা যায় না — Android-এর সীমাবদ্ধতা।
- তৃতীয় পক্ষের অ্যাপ (Facebook, Messenger, WhatsApp ইত্যাদি)-এ স্বয়ংক্রিয় পোস্ট/মেসেজ তাদের Terms of Service লঙ্ঘন করতে পারে। ব্যবহারকারীর হিসেবে দায়িত্বশীলভাবে ব্যবহার করুন।
- কোনো API key এই রেপোতে বা চ্যাটে কমিট করা হয় না; কীগুলো শুধু ডিভাইজে থাকে।
- এটা একটা শক্তিশালী টুল: শুধু নিজের ফোনে ইনস্টল করুন এবং যা বুঝে করছেন তাই অনুমতি দিন।

## Structure

```
app/src/main/java/com/txgent/app/
  TxApp.kt, MainActivity.kt, TxBridge.kt
  TxAgentAccessibilityService.kt, ActionExecutor.kt
  OverlayService.kt, AgentEngine.kt
  Prefs.kt, NotesStore.kt, AlarmStore.kt, AlarmScheduler.kt,
  AlarmReceiver.kt, BootReceiver.kt, Notifier.kt, UiBus.kt, WebViewSetup.kt
app/src/main/assets/web/
  index.html, css/style.css, js/app.js
.github/workflows/build-apk.yml
```

MIT license-এ প্রকাশিত; নিজের মতো করে বদলে নিন।
