# sKanner — ১০০% ফ্রি ক্লাউড স্টোরেজ ও প্রাইভেট অ্যাপ হোস্টিং গাইড (Free Hosting & Cloud Guide)

## ১. Google Play Store বনাম ১০০% ফ্রি হোস্টিং (গুরুত্বপূর্ণ তথ্য)

- **অফিশিয়াল Google Play Store-এ নিজের অ্যাকাউন্ট থেকে আপলোড করতে \$25 (ওয়ান-টাইম ফি) বাধ্যতামূলক।** কোনো ফ্রি ওয়েভার নেই।
- **একমাত্র \$25 ছাড়াই Play Store-এ আনার উপায়:** আপনার কোনো পরিচিত বন্ধু বা প্রতিষ্ঠানের আগে থেকেই Google Play Console অ্যাকাউন্ট থাকলে, আমাদের তৈরি **`app-release.aab`** ফাইলটি তার কনসোলের **Internal Testing Track**-এ আপলোড করে আপনার ও ফ্রেন্ড সার্কেলের (সর্বোচ্চ ১০০ জন) Gmail অ্যাড করলেই সবাই সরাসরি **Google Play Store** থেকে ইনস্টল ও আপডেট পাবে—এতে ১২-টেস্টার/১৪-দিনের নিয়মও লাগে না।

---

## ২. \$25 ছাড়াই ১০০% ফ্রি ৩টি সেরা ডিস্ট্রিবিউশন উপায় (Play Store-এর মতো অভিজ্ঞতা!)

### অপশন A: Google Firebase App Distribution (সবচেয়ে সহজ & Google-এর নিজস্ব ১০০% ফ্রি সার্ভিস)
1. [Firebase Console](https://console.firebase.google.com/)-এ গিয়ে বিনামূল্যে একটি প্রজেক্ট খুলুন (**Spark / Free Plan** — কোনো কার্ড লাগে না)।
2. বাম মেনু থেকে **Release & Monitor → App Distribution → Get Started**।
3. `me.kamrulislam.skanner` প্যাকেজ নামে একটি Android অ্যাপ অ্যাড করুন।
4. **Releases** ট্যাবে `app/build/outputs/apk/release/app-release.apk` ড্র্যাগ-এন্ড-ড্রপ করুন।
5. **Testers & Groups** ট্যাবে আপনার ও বন্ধুদের Gmail অ্যাড করে দিন।
6. বন্ধুরা ইমেইলে অফিশিয়াল Google লিংক পাবে → একবার **App Tester** ইনস্টল করলে প্রতিবার নতুন ভার্সন আপলোড করলেই Play Store-এর মতো অটো-আপডেট নোটিফিকেশন পাবে!

### অপশন B: GitHub Releases + `sKanner` In-App Auto-Updater (অথবা Obtainium)
এই প্রজেক্টে আগে থেকেই **`.github/workflows/release.yml`** এবং অ্যাপের ভেতরে **`AppUpdateChecker`** যুক্ত করা আছে:
1. প্রজেক্টটি একটি GitHub রিপোজিটরিতে পুশ করুন (যেমন `yourname/sKanner`)।
2. Settings → Secrets and variables → Actions-এ চাইলে আপনার কী-স্টোর সিক্রেট (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) দিন যাতে প্রতিবার একই সাইনিং কী-তে রিলিজ হয়।
3. নতুন ভার্সন দিতে গিট ট্যাগ পুশ করুন:
   ```bash
   git tag v1.0.1
   git push origin v1.0.1
   ```
4. GitHub Actions অটোমেটিক `app-release.apk` ও `app-release.aab` বিল্ড করে **16 KB alignment** চেক করে Release পেজে আপলোড করে দেবে।
5. আপনার ও বন্ধুদের ফোনে **`sKanner` → Settings → Free App Updates → GitHub Repo** বসিয়ে **"Check for Updates"** চাপলেই ১ ক্লিকে নতুন APK ডাউনলোড হয়ে যাবে। *(অথবা ফ্রি ওপেন-সোর্স **Obtainium** অ্যাপে GitHub লিংক বসিয়ে রাখলে ব্যাকগ্রাউন্ডে অটো-আপডেট চেক করবে!)*

### অপশন C: IzzyOnDroid / F-Droid (বিনামূল্যে পাবলিক অ্যাপ স্টোর)
আপনি যদি `sKanner`-কে ওপেন-সোর্স করতে চান, তবে **IzzyOnDroid** বা **F-Droid**-এ বিনামূল্যে সাবমিট করলে যেকোনো অ্যান্ড্রয়েড ইউজার ফ্রি স্টোর থেকে ইনস্টল ও আপডেট করতে পারবে (কোনো \$25 ফি নেই)।

---

## ৩. ১০০% ফ্রি ক্লাউড স্টোরেজ ব্যাকআপ (নিজের ফ্রি 15 GB Google Drive / OneDrive)

কোনো সার্ভার বিল বা মাসিক খরচ ছাড়াই দুইভাবে ক্লাউডে PDF ব্যাকআপ নিতে পারবেন:

### পদ্ধতি ১ (সবচেয়ে সহজ — কোনো OAuth সেটআপ লাগে না):
1. ফোনে **Google Drive** (বা OneDrive / Nextcloud) অ্যাপ ইনস্টল ও লগইন করা রাখুন।
2. **`sKanner` → Settings → Free Cloud Storage Auto-Backup**-এ গিয়ে **"Select Cloud Backup Folder"** চাপুন।
3. Android ফাইল পিকারে **Google Drive** বেছে নিন (বা আপনার Google Drive-সিঙ্কড ফোল্ডার, যেমন `sKanner Backups`)।
4. **"Auto-backup every exported PDF"** অন রাখুন। এরপর প্রতিটি PDF এক্সপোর্ট/শেয়ারের সময় তা স্বয়ংক্রিয়ভাবে আপনার নির্বাচিত ক্লাউড ফোল্ডারে সেভ হয়ে থাকবে।

### পদ্ধতি ২ (অ্যাডভান্সড — Direct Google Drive REST API v3):
1. `sKanner` আগে থেকেই সরাসরি Google Drive API v3 (`drive.file` স্কোপ, ফোল্ডার `/sKanner Backups/`) সাপোর্ট করে (`GoogleDriveRestBackupClient.kt`)।
2. আপনি Settings-এর Advanced সেকশনে নিজের OAuth Access Token বসিয়ে দিলেই এক্সপোর্ট করা প্রতিটি PDF সরাসরি আপনার ফ্রি ১৫ জিবি Google Drive-এ আপলোড হবে।
