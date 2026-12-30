# AttendGate — Google Play Store রিলিজ গাইড (Step-by-Step)

এই গাইডটি অনুসরণ করে ধাপে ধাপে **AttendGate** (`com.tufaful.attendgate`) অ্যাপটি Google Play Store-এ নিরাপদে পাবলিশ করতে পারবেন।

---

## কোডের দিক থেকে যা ইতোমধ্যে সম্পন্ন আছে ✅

- অ্যাপ আইডি ও ভার্সনিং প্রস্তুত (`applicationId = "com.tufaful.attendgate"`, `minSdk = 24`, `targetSdk = 36`)।
- প্রোডাকশন R8/ProGuard মিনিফিকেশন (`isMinifyEnabled = true`) ও প্রয়োজনীয় keep রুলস যুক্ত আছে (`Room`, `Moshi`, `LiteRT`, `ML Kit`, `ZXing`)।
- থিম নাম পরিষ্কার করে `Theme.AttendGate` করা হয়েছে।
- ন্যূনতম পারমিশন (`CAMERA`, `VIBRATE`) — কোনো `INTERNET` বা ব্রড স্টোরেজ পারমিশন নেই।
- `android:allowBackup="false"` এবং `FileProvider` `exported="false"`।
- কাস্টম অ্যাডাপ্টিভ লঞ্চার আইকন, নন-ডেস্ট্রাক্টিভ Room মাইগ্রেশন (`MIGRATION_1_2`), ও `About` সেকশন (Tufaful Ambia + GitHub লিংক) প্রস্তুত।
- প্রাইভেসি পলিসি ড্রাফট তৈরি আছে: `docs/PRIVACY_POLICY.md`।

---

## বাকি কাজগুলো (ধাপে ধাপে)

### ধাপ ১: GitHub-এ ML মডেল ও লাইসেন্স যাচাই করুন
1. আপনার GitHub রিপোজিটরি (`https://github.com/tufaful/AttendGate`) → **Releases** এ যান।
2. নিশ্চিত করুন **`models-v1`** নামের রিলিজে এই দুটি ফাইল আপলোড করা আছে:
   - `facenet_512.tflite`
   - `anti_spoof_minifasnet.tflite`
3. ঐচ্ছিক কিন্তু উত্তম: GitHub → **Settings → Secrets and variables → Actions → Variables**-এ `MODEL_FACENET_SHA256` সেট করুন, যাতে প্রতি বিল্ডে মডেল ফাইলের সঠিকতা যাচাই হয়।
4. প্লে স্টোরে পাবলিক/কমার্শিয়াল রিলিজের আগে দুটি মডেলের ওপেন-সোর্স লাইসেন্স ব্যবহারের উপযোগী কি না নিশ্চিত করুন।

---

### ধাপ ২: Privacy Policy পাবলিশ করুন (বাধ্যতামূলক)
Google Play Console-এ বায়োমেট্রিক ও ক্যামেরা অ্যাপের জন্য একটি **পাবলিক Privacy Policy URL** অবশ্যই দিতে হবে।

**সবচেয়ে সহজ উপায় (GitHub Pages):**
1. এই রিপোজিটরির **`docs/PRIVACY_POLICY.md`** ফাইলটি GitHub-এ push করুন।
2. GitHub → **Settings → Pages**-এ যান।
3. **Source:** `Deploy from a branch` নির্বাচন করুন।
4. **Branch:** `main`, ফোল্ডার: `/docs` → **Save** দিন।
5. ১–২ মিনিট পর আপনার পাবলিক লিংক তৈরি হবে (যেমন: `https://tufaful.github.io/AttendGate/PRIVACY_POLICY`)।
6. এই লিংকটি Play Console-এ Privacy Policy হিসেবে ব্যবহার করুন।

---

### ধাপ ৩: Release Keystore তৈরি ও GitHub Secrets সেট করুন
> ⚠️ **সতর্কতা:** কীস্টোর ফাইল ও পাসওয়ার্ড হারিয়ে গেলে ভবিষ্যতে অ্যাপ আপডেট করা যাবে না। এটি Google Drive / Password Manager-এ নিরাপদে ব্যাকআপ রাখুন।

1. আপনার কম্পিউটারে টার্মিনাল খুলে কীস্টোর তৈরি করুন (alias অবশ্যই `upload` রাখবেন কারণ আপনার `android-release.yml` এটি যাচাই করে):
   ```bash
   keytool -genkeypair -v \
     -keystore my-upload-key.jks \
     -keyalg RSA -keysize 2048 -validity 10000 \
     -alias upload
   ```
2. কীস্টোরটিকে Base64-এ রূপান্তর করুন:
   - **Linux / macOS:**
     ```bash
     base64 -w 0 my-upload-key.jks > keystore.b64
     ```
     (macOS-এ: `base64 -i my-upload-key.jks | tr -d '\n' > keystore.b64`)
   - **Windows PowerShell:**
     ```powershell
     [Convert]::ToBase64String([IO.File]::ReadAllBytes("my-upload-key.jks")) | Out-File keystore.b64 -Encoding ascii
     ```
3. GitHub → **Settings → Secrets and variables → Actions → New repository secret**-এ নিচের ৩টি Secret যোগ করুন:
   - `ANDROID_KEYSTORE_BASE64` → `keystore.b64` ফাইলের পুরো টেক্সট
   - `ANDROID_STORE_PASSWORD` → কীস্টোরের পাসওয়ার্ড
   - `ANDROID_KEY_PASSWORD` → `upload` alias-এর পাসওয়ার্ড

---

### ধাপ ৪: সাইনড Release AAB ও APK বিল্ড করুন
আপনার `android-release.yml` অনুযায়ী **`vMAJOR.MINOR.PATCH`** ট্যাগ push করলেই স্বয়ংক্রিয়ভাবে টেস্ট, লিংক, সাইনড APK (arm64-v8a / armeabi-v7a / universal) ও Play Store-এর জন্য **AAB** তৈরি হয়ে GitHub Release-এ আপলোড হবে।

```bash
git add .
git commit -m "Prepare AttendGate for Play Store release"
git push origin main

git tag v1.0.1
git push origin v1.0.1
```
> নোট: ট্যাগের `versionCode` স্বয়ংক্রিয়ভাবে ১-এর চেয়ে বড় হতে হবে, তাই প্রথম রিলিজের জন্য **`v1.0.1`** বা **`v1.1.0`** ব্যবহার করুন।

GitHub → **Actions** ট্যাবে বিল্ড শেষ হলে **Releases** থেকে `AttendGate-v1.0.1-release.aab` এবং `AttendGate-v1.0.1-arm64-v8a-release.apk` ডাউনলোড করুন।

---

### ধাপ ৫: আসল অ্যান্ড্রয়েড ফোনে QA টেস্টিং চেকলিস্ট
রিলিজ বিল্ডে R8/ProGuard চালু থাকে, তাই **অন্তত ২–৩টি আসল ফোনে** `release.apk` ইনস্টল করে নিচের প্রতিটি বিষয় যাচাই করুন:

- [ ] অ্যাপ ওপেন ও অ্যাডমিন অ্যাকাউন্ট সেটআপ (কোনো ক্র্যাশ নেই)।
- [ ] কর্মী যোগ করা, Photo Picker দিয়ে ছবি নির্বাচন, ও ফেস এনরোলমেন্ট।
- [ ] লাইভ টার্মিনালে পাঞ্চ: অটো-ফোকাস (AF), কম আলোতে ও ব্যাকলাইটে ডিটেকশন।
- [ ] অ্যান্টি-স্পুফিং (আসল মুখ পাস হয়, ফোনের ছবি/স্ক্রিন ব্লক হয়)।
- [ ] স্মার্ট কিউ মোড (পেছনে একাধিক মানুষ থাকলেও সামনের জন স্ক্যান হয়)।
- [ ] ভয়েস ফিডব্যাক (বাংলা/ইংরেজি) ও ফ্ল্যাশ/স্ক্রিন ফিল লাইট।
- [ ] লগ সংরক্ষণ ও ক্লিনআপ (ডিফল্ট ৯০ দিন / ৩০০টি লগ)।
- [ ] এনক্রিপ্টেড মাস্টার ব্যাকআপ তৈরি ও রিস্টোর।
- [ ] কিয়স্ক/লক-টাস্ক মোড ও অ্যাবাউট কার্ডে GitHub লিংক ওপেন/কপি।
- [ ] অ্যাপে থাকা ডেটা ও পারমিশন ডিনাই করলে গ্রেসফুল মেসেজ দেখায়।

---

### ধাপ ৬: Play Console স্টোর অ্যাসেট প্রস্তুত করুন
Google Play Console-এ অ্যাপ তৈরি করার পর নিচের অ্যাসেটগুলো লাগবে:

- **App Icon:** `512 × 512 px` PNG (ট্রান্সপারেন্সি ছাড়া)
- **Feature Graphic:** `1024 × 500 px` PNG/JPG
- **Phone Screenshots:** কমপক্ষে ২–৪টি (৯:১৬ অনুপাতে) — টার্মিনাল স্ক্যান, অ্যাডমিন ড্যাশবোর্ড, রিপোর্ট, সেটিংস
- **Tablet Screenshots (সুপারিশকৃত):** ৭-ইঞ্চি ও ১০-ইঞ্চি ট্যাবলেটে ল্যান্ডস্কেপ স্ক্রিনশট
- **Short Description (সর্বোচ্চ ৮০ অক্ষর):**
  `Offline biometric face attendance terminal with fast liveness and local logs.`
- **Full Description:** স্পষ্টভাবে লিখুন যে এটি **১০০% অফলাইন**, কোনো ক্লাউড সাবস্ক্রিপশন নেই, Keystore AES-GCM এনক্রিপ্টেড, এবং কর্মী/অ্যাডমিনদের জন্য নিরাপদ।

---

### ধাপ ৭: Data Safety Form পূরণ করার নির্দেশিকা (Play Console)
Play Console → **App content → Data safety**-তে নিচের মতো উত্তর দিন:

1. **Does your app collect or share any of the required user data types?** → **No**
   - কারণ: সব ক্যামেরা ফ্রেম, ফেস টেমপ্লেট, কর্মীর ছবি ও হাজিরা লগ **১০০% ডিভাইসের ভেতরেই (on-device)** প্রসেস ও সংরক্ষিত হয়; ডেভেলপার বা কোনো থার্ড-পার্টি সার্ভারে কিছুই পাঠানো হয় না।
2. **Is all data encrypted in transit?** → প্রযোজ্য নয় (ইন্টারনেট পারমিশন নেই)।
3. **Do you provide a way for users to request data deletion?** → অ্যাডমিন কনসোল থেকে কর্মী/বায়োমেট্রিক ডেটা ডিলিট ও অ্যাপ আনইনস্টল করলেই সব ডেটা মুছে যায় (Privacy Policy-তে স্পষ্টভাবে উল্লেখ আছে)।
4. **App Access / Login instructions:** অ্যাডমিন প্যানেল পিন-প্রোটেক্টেড হওয়ায় Play Review টিম যেন টেস্ট করতে পারে, তার জন্য স্পষ্ট করে লিখুন যে প্রথমবার চালু হলেই ব্যবহারকারী নিজের Admin Username/PIN তৈরি করে নিতে পারেন।

---

### ধাপ ৮: AAB আপলোড, 16 KB চেক ও পাবলিশ
1. Play Console → **Testing → Internal testing** (বা **Closed testing**)-এ **`AttendGate-v1.0.1-release.aab`** আপলোড করুন।
2. **Google Play App Signing** চালু রাখতে বললে **Use Google-generated key** অনুমোদন করুন।
3. **Pre-launch report** এবং **App bundle explorer** চেক করুন:
   - বিশেষভাবে দেখুন `targetSdk = 36`-এর সাথে **`16 KB page-size`** সংক্রান্ত কোনো ওয়ার্নিং আসছে কি না (`litert` ও `mlkit-face-detection` `.so` লাইব্রেরির জন্য)।
4. নতুন ব্যক্তিগত Play Developer অ্যাকাউন্ট হলে পাবলিক রিলিজের আগে Play Console-এর নিয়ম অনুযায়ী **Closed Testing (ন্যূনতম ১৪ দিন ও নির্ধারিত টেস্টার)** সম্পন্ন করুন।
5. সব ঠিক থাকলে **Production → Create new release → Rollout to Production**!
6. পাবলিশের পর নিয়মিত **Play Console → Android Vitals** থেকে ক্র্যাশ ও ANR পর্যবেক্ষণ করুন (অ্যাপ অফলাইন হওয়ায় এটিই আপনার প্রধান মনিটরিং টুল)।
