# Morpheus Deals

Personal Android app (Pixel 10 Pro) that watches the products you buy at Costco, Walmart,
Meijer, Chief and Target, checks their websites once a day, compares price per unit
(per can, per diaper) across stores, and notifies you when something is on sale.

No server, no AI, no accounts besides your own store logins. Everything runs on the phone.

## How it works

- **Add a product:** in a store's app or website, open the product → Share → Morpheus Deals.
  (Or My Items → Add by link.) The app reads the page and names the item for you.
- **Find it elsewhere:** open the item → "Find at my other stores" → tap a store. The app
  searches that store's website and you tap ✓ on the matching product. Different pack sizes
  are fine — comparison is per unit.
- **Daily check:** WorkManager runs once a day (Settings → time). Each page is loaded in a
  hidden WebView (real Chrome engine), so store scripts run and your sign-in/store choice apply.
- **What counts as a deal:** the store marks it (Costco "$X OFF", Walmart Rollback / "Was",
  Target/Meijer sale price), the price drops 5%+ below its usual price (after a few checks),
  or the price per unit hits the target you set on the item.
- **Alerts:** one notification per new deal; no repeats for the same sale.
- **Stores tab:** "Open site" to sign in (Costco may need it for prices) and pick your store
  on each website. Locations listed there are labels for you; the price checked is for the
  store selected on the website.
- **Test tab:** paste any link and see exactly what the app can read. Use this first for
  Costco, Meijer and Chief.

## Project layout

```
app/src/main/java/com/morpheus/deals/
  data/     Models, JSON save file (Repo, JsonCodec)
  scrape/   PageLoader (hidden WebView), Extractor (price/sale/count), StoreSearch (cross-store)
  work/     Checker (refresh + alerts), DailyCheckWorker, Notifier
  update/   Updater + InstallReceiver (self-update from your PC)
  ui/       Compose screens: Deals, My Items, item compare, Stores, Test, Settings
scripts/    build / install / publish / serve (PowerShell)
```

Kotlin + Jetpack Compose, minSdk 29, targetSdk 35. Signed with `app/morpheus-deals.keystore`
(password `morpheus`) for every build, so builds from any machine update each other.
Keep that keystore file — a different key means uninstall/reinstall.

## Building on the PC (Windows)

1. Install Android Studio (it brings the Android SDK and Java 17). Open this folder once so it
   creates `local.properties`, or set `ANDROID_HOME`.
2. Build: `.\scripts\build.ps1` → `app\build\outputs\apk\debug\app-debug.apk`
3. Install directly: phone on USB with USB debugging, or Wireless debugging on the same Wi-Fi:
   `.\scripts\install.ps1` (or `-Phone <ip:port>`).

## Auto-updates over Tailscale

1. On the PC: `.\scripts\publish.ps1` after each change (versionCode goes up automatically).
2. On the PC: `.\scripts\serve.ps1` (needs Python). Leave it running when you want the phone to update.
3. On the phone (once): Settings → Update address →
   `http://<PC Tailscale name or 100.x IP>:8787/version.json` → Check for update →
   allow "Install unknown apps" for Morpheus Deals when Android asks.
4. After that, the daily check also looks for updates and installs them itself — usually with
   no tap on Android 12+, since the app installed the previous version.

If the PC is off, nothing breaks; the phone just tries again the next day.

## Known gaps (v0.1)

- Costco prices may only show when signed in, and multi-size listings (Sizes 3–7) need the
  right size; if the count is wrong, tap **Count** on that store's card.
- Chief: online ordering is on a separate platform; search isn't wired yet. Share product links
  from Chief's site instead.
- Only one store location per chain is checked at a time (whichever is selected on the website).
- Amazon is intentionally left out.
- Not compiled in the chat where it was written (Android tools were blocked there).
  If the first build shows compile errors, have Claude Code fix them.
