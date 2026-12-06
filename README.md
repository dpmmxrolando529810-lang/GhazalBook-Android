# ဂဇလ်စာအုပ် (GhazalBook Native Android Hybrid App)

PC မလိုဘဲ **GitHub Actions** ကနေ 100% Free APK Build ထုတ်နိုင်တဲ့ Native Android Book App ဖြစ်ပါတယ်။

## ပါဝင်သော Features များ
- **Instant Burmese Fuzzy Search Bar**: မာတိကာအမည်၊ ဂဇလ်နံပါတ် (`၁၅၀` သို့မဟုတ် `150`)၊ အသံအမည်တို့ကို ရိုက်ရှာပြီး သက်ဆိုင်ရာ PDF စာမျက်နှာသို့ တန်းခုန်နိုင်ခြင်း (`ဗ/ဘ`, `ဋ/တ`, `ဏ/န` စာလုံးပေါင်းကွဲလွဲမှုများကိုပါ အလိုအလျောက် ရှာဖွေပေးခြင်း)။
- **စာအုပ် (၂) အုပ်လုံး ပါဝင်ခြင်း**: `ဗာရဝင်ဂဇလ်များ` (၂၀၁ ပုဒ်) နှင့် `ဂျာရဝင်ဂဇလ်` (၂၄၀ ပုဒ် + နောက်ဆက်တွဲ ၂၁ ပုဒ် + လက်ရေးမူ ၄ မျက်နှာ)။
- **Native `PdfRenderer` Viewer**: 100% Offline, Pinch-to-Zoom (4x), Double-tap Zoom, Night Paper Invert Mode, Direct Page Jump, Bookmarks။

## ဖုန်းနဲ့ APK ထုတ်နည်း (PC မလိုပါ)
1. GitHub မှာ Repository အသစ်တစ်ခု (ဥပမာ `GhazalBook-Android`) ဖွင့်ပြီး ဒီ Zip ထဲက ဖိုင်အားလုံးကို တင်ပါ။
2. `app/src/main/assets/books/` ဖိုဒါထဲမှာ မင်းရဲ့ PDF ၂ ဖိုင်ကို အောက်ပါအမည်အတိုင်း ပြောင်းပြီး Upload တင်ပါ:
   - `ဗာရဝင်ဂဇလ်များ(24-07-2022).pdf` → **`barawin.pdf`**
   - `ဂျာရဝင်ဂဇလ်25-10-2022.pdf` → **`gyarwin.pdf`**
3. GitHub Repo ရဲ့ **Actions** tab → **Build GhazalBook APK** → **Run workflow** ကို နှိပ်ပါ။
4. ၂ မိနစ်ခန့်အကြာ **Artifacts** ထဲမှာ `GhazalBook-APK` (`GhazalBook-v1.0.0.apk`) ကို Download ဆွဲပြီး ဖုန်းထဲ တိုက်ရိုက်သွင်းသုံးနိုင်ပါပြီ။

## နောက်ပိုင်း တကယ့်စာအုပ်ကြီးအတွက် ပြန်သုံးနည်း
- `app/src/main/assets/books/` ထဲမှာ စာအုပ်အသစ် PDF ထည့်ပြီး `app/src/main/assets/toc.json` ထဲက မာတိကာစာရင်းကို အစားထိုးလိုက်ရုံဖြင့် App အသစ် တန်းထွက်လာပါမည်။
