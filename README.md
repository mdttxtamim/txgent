# txgent

আপনার ফোনের জন্য একটি **hybrid AI agent**: HTML/CSS/JS দিয়ে বানানো UI + একটি ছোট **native Kotlin bridge** যা Android Accessibility Service, overlay ("display over other apps") gesture injection, alarm এবং local storage-এর কাজ করে।

> **গুরুত্বপূর্ণ:** শুধু HTML/CSS/JS (PWA/ব্রাউজার) দিয়ে Android-এ accessibility, overlay বা যেকোনো স্ক্রিনে টাচ ইনজেকশন পাওয়া **সম্ভব নয়**। তাই APK-র ভেতরে WebView আকারে HTML/CSS/JS UI দেওয়া হয়েছে এবং সেটি `window.TxAgent` bridge-এর মাধ্যমে native ক্ষমতা ব্যবহার করে।

## কী কী করে

- **দুই রকম API সেটআপ:**
  - **Gemini:** শুধু ৬টি পর্যন্ত API key দিন; model স্বয়ংক্রিয়ভাবে বাছা/rotate হয় (404 হলে available model discover করে)।
  - **Custom:** Base URL + Name + API key + Model name — OpenAI-compatible endpoint, ৬টি profile পর্যন্ত।
- **Loop failover:** কোনো key-তে quota শেষ / 401 / 403 / 404 হলে পরের key/profile-এ automatic চলে যায়; task মাঝপথে থামে না। key তখনই বদলায় যখন সত্যিই fail করে।
- **ChatGPT-ধাঁচের মনোক্রোম UI:** হালকা/গাঢ় থিম (SVG icon), বাম দিকে drawer-ভিত্তিক multi-page dashboard, আলাদা **Dashboard** পেজ (API, permission, alarm, notes-এর live count), মেইন কাজ messaging/chat — কোনো account নেই।
- **Message actions:** পাঠানো prompt-এ copy/edit, উত্তরে শুধু retry; chat-এ ছবি/PDF/টেক্সট ফাইল attach করা যায়।
- **Compact floating bubble:** ছোট গোল বাটন (52dp), টেনে সরানো যায়; ট্যাপে শুধু chat প্যানেল খোলে (পুরো dashboard নয়), X চাপলে আবার bubble-এ ছোট হয়ে যায় — close সবসময় main thread-এ চলে, তাই আটকে যায় না।
- **Natural-language tasks:** "Google-এ সার্চ করো", "browser খুলুন", "এই টেক্সটটি টাইপ করো", "এলার্ম সেট করো", "নোট রাখো" — Gemini কাজের plan (JSON actions) বানায়, bridge সেটা চালায়। বর্তমান স্ক্রিনের টেক্সটও model-কে দেওয়া হয়, তাই click/type বেশি নির্ভুল।
- **Floating panel:** যেকোনো অ্যাপের উপরে ভাসমান ছোট বাটন; টেনে wherever সরানো যায়, ট্যাপ করলে expanded chat panel খুলে যায়।
- **Accessibility actions:** `click`, `long_click`, `swipe`, `type`, `home`, `back`, `recents`, `notifications`, `quick_settings`, `open_app`, `open_url`।
- **Alarms:** যতগুলো চান (১০টাও হয়) সেট করা যায়; প্রতিদিন repeat হয় এবং রিবুটের পর Automatic reschedule। Alarm-এর জন্য আলাদা শব্দসহ notification channel।
- **Daily task:** নির্দিষ্ট সময়ে (ডিফল্ট ০৫:০০) API-কে prompt পাঠায়, উত্তর notes-এ save করে notification দেখায়।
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
3. **API** কার্ডে **Gemini** ট্যাবে ১–৬টি key দিয়ে **Save keys** চাপুন। **Test** দিয়ে যাচাই করুন। (একটি key দিলেও চলবে।)
   - অথবা **Custom** ট্যাবে Base URL, name, key, model দিয়ে profile যোগ করুন।
4. মডেল নাম চাইলে বদলান (ডিফল্ট `gemini-2.5-flash`)।
5. chat-এ কাজ লিখুন — **Enter = নতুন লাইন**, পাঠাতে শুধু Send বাটন।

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
