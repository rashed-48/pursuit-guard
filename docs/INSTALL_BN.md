# Pursuit Guard ইনস্টল করার নিয়ম / How to install

ফোন চুরি হলে খুঁজে পেতে সাহায্য করে। ইন্টারনেট ছাড়াই SMS-এ লোকেশন, চোরের সিমের নম্বর, চোরের ছবি, আর পুলিশের জন্য রিপোর্ট।
Helps you get a stolen phone back: location by SMS (no internet needed), the thief's SIM number, the thief's photo, and a report for the police.

**শুধু নিজের ফোনে ইনস্টল করুন। / Install only on your own phone.**
Android 12 বা নতুন ফোন লাগবে। / Needs Android 12 or newer.

---

## ১. ডাউনলোড / Download

এই লিংক থেকে APK ডাউনলোড করুন / Download the APK:
**https://github.com/rashed-48/pursuit-guard/releases/latest/download/PursuitGuard.apk**

Chrome যদি বলে *"This type of file can harm your device"* → **Download anyway** চাপুন।
If Chrome warns *"This type of file can harm your device"* → tap **Download anyway**.

## ২. ইনস্টল / Install

1. ডাউনলোড হওয়া ফাইলটি খুলুন। / Open the downloaded file.
2. *"Install unknown apps"* জিজ্ঞেস করলে → **Settings → Allow from this source** চালু করুন → ফিরে এসে **Install**।
   If asked about *"Install unknown apps"* → **Settings → Allow from this source** → go back → **Install**.
3. **Samsung:** *"Auto Blocker"* ইনস্টল আটকালে → Settings → Security and privacy → **Auto Blocker বন্ধ** করুন, ইনস্টল শেষে আবার চালু করুন।
   If **Auto Blocker** blocks it → turn it off in Settings → Security and privacy, install, then turn it back on.
4. *Play Protect* সতর্ক করলে → **More details → Install anyway**।
   If *Play Protect* warns → **More details → Install anyway**.
   (অ্যাপটি SMS ও লোকেশন ব্যবহার করে বলে এই সতর্কতা দেখায়। পুরো কোড GitHub-এ খোলা আছে।
   It warns because the app uses SMS and location. The full source code is public on GitHub.)

## ৩. সেটআপ (৩-৫ মিনিট) / Setup (3-5 minutes)

অ্যাপ খুললে ধাপে ধাপে গাইড আসবে। প্রতিটি ধাপে একটি বোতাম, শেষ হলে ✓ দেখাবে।
The app opens a step-by-step guide. One button per step; a ✓ appears when it's done.

**গুরুত্বপূর্ণ / Important:** SMS অনুমতি বা "Device admin" দিতে গিয়ে Android যদি বলে **"Restricted setting"**:
If Android says **"Restricted setting"** for SMS or Device admin:

1. গাইডের **"App info খুলুন"** বোতাম চাপুন / Tap **"Open App info"** in the guide
2. উপরে ডানে **⋮** চাপুন / Tap **⋮** (top right)
3. **"Allow restricted settings"** চাপুন (ফোনের PIN চাইবে) / Tap **"Allow restricted settings"** (asks for your PIN)
4. ফিরে এসে আবার **Allow** চাপুন / Go back and tap **Allow** again

> "Allow restricted settings" অপশনটি তখনই দেখা যায় যখন Android একবার অনুমতি আটকে দেয়। তাই আগে Allow চেষ্টা করুন।
> The option only appears after Android has blocked the permission once, so try Allow first.

শেষ ধাপে **"সুরক্ষা চালু করুন"** চাপুন। আপনার **গোপন কোড** লিখে রাখুন আর পরিবারকে জানান।
On the last step tap **"Turn on protection"**. Write down your **secret code** and tell your family.

## ৪. ফোন হারালে / If your phone is lost

যেকোনো ফোন থেকে আপনার নম্বরে SMS পাঠান (ধরুন কোড `Shapla4821`):
Send an SMS to your number from any phone (say your code is `Shapla4821`):

| SMS | কাজ / What it does |
|---|---|
| `Shapla4821 LOST` | হারানো মোড: জোরে বাজবে, স্ক্রিনে আপনার নম্বর, চোরের ছবি SMS-এ / Lost mode: loud alarm, your number on screen, thief's photo by SMS |
| `Shapla4821 LOCATE` | লোকেশন পাঠাবে / Sends the location |
| `Shapla4821 RING` | ১ মিনিট জোরে বাজবে / Rings loudly for 1 minute |
| `Shapla4821 TRACK 10` | প্রতি ১০ মিনিটে লোকেশন / Location every 10 minutes |
| `Shapla4821 FOUND` | সব বন্ধ / Turns everything off |

চোর অন্য সিম ঢোকালে আপনার পরিবারের কাছে **সেই সিম থেকেই** SMS যাবে: পাঠানোর নম্বরটিই চোরের নম্বর।
If the thief inserts another SIM, your family gets an SMS **from that SIM**: the sender's number is the thief's number.

তারপর / Then:
1. থানায় **GD** করুন (IMEI সহ) / File a **GD** at the thana (with the IMEI)
2. আপনার অপারেটরে ফোন করে সিম বন্ধ করুন (GP: 121) / Call your operator to block the SIM
3. **neir.btrc.gov.bd**-এ IMEI রিপোর্ট করুন / Report the IMEI on **neir.btrc.gov.bd**

**ছবি SMS দেখতে / To see a photo SMS:** লম্বা SMS-টি (শুরু `data:image/webp;base64,`) পুরোটা কপি করে Chrome-এর ঠিকানা বারে পেস্ট করুন।
Copy the whole long SMS (it starts with `data:image/webp;base64,`) and paste it into Chrome's address bar.

## ৫. আপডেট / Updates

নতুন ভার্সন এলে অ্যাপের উপরে **"নতুন আপডেট"** বোতাম দেখাবে। একইভাবে ডাউনলোড করে ইনস্টল করুন। সেটিংস থেকে যাবে।
When a new version is out, the app shows an **"Update available"** button. Download and install it the same way; your settings are kept.

## ৬. মুছে ফেলতে / To uninstall

Settings → Security and privacy → More security settings → **Device admin apps** → Pursuit Guard বন্ধ করুন → তারপর সাধারণভাবে Uninstall।
Turn off Pursuit Guard under **Device admin apps** first, then uninstall normally.

---

সমস্যা হলে / Problems: https://github.com/rashed-48/pursuit-guard/issues
